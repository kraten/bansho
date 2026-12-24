import BanshoModel
import BanshoPencil
import PencilKit
import SwiftUI
import UIKit

/// The writing surface in SwiftUI: the notebook's pages from edge to edge,
/// under the floating bars and over the tray.
struct EditorCanvas: UIViewRepresentable {
    let editor: EditorModel
    let session: EditorSession
    var topInset: CGFloat
    var bottomReserve: CGFloat

    func makeUIView(context: Context) -> EditorCanvasView {
        let view = EditorCanvasView(editor: editor, session: session)
        editor.canvas = view
        return view
    }

    func updateUIView(_ view: EditorCanvasView, context: Context) {
        view.topReserve = topInset
        view.bottomReserve = bottomReserve
        view.toolsChanged()
        view.chromeChanged()
    }
}

/// A stroke as PencilKit draws it, kept with what it was made from, so the
/// drawing is only built again for what changed.
struct InkedStroke {
    var element: StrokeElement
    var origin: CGPoint
    var stroke: PKStroke
}

/// The canvas as UIKit draws it, Android's `InkCanvasView`: the PencilKit
/// surface with each page's paper and what lies beneath the ink under it, and
/// what lies over the ink above it; then, over the whole surface, the
/// selection with its handles, the lasso, the shape being drawn, the guides a
/// resize settles on and the eraser's ring; and the box being typed in.
///
/// PencilKit draws all ink in one layer. Things that are not ink are drawn
/// beneath it, except that something put on a page over ink already written
/// there is drawn over the ink, as long as no ink was written over it since:
/// so the newest thing is on top in the cases that are common, as on Android.
final class EditorCanvasView: UIView, PKCanvasViewDelegate, UIGestureRecognizerDelegate, SurfaceGate {
    let editor: EditorModel
    let session: EditorSession
    let surface = NotebookSurface()
    let chrome = CanvasChromeView()
    let pictures: CanvasPictures
    let painter: ElementPainter

    var pageViews: [String: PageView] = [:]
    /// The PDF pages lying under the pages that stand on one.
    var pdfViews: [String: PdfPageView] = [:]
    var coverViews: [String: PageCoverView] = [:]
    var shadows: [String: PageShadow] = [:]
    /// Pictures of pages for the pages sheet, by page and version.
    let thumbnails = NSCache<NSString, CGImage>()
    /// The PDF pages those pictures stand on.
    lazy var pdfThumbnails = PdfThumbnails(width: Self.thumbnailWidth) { [weak self] in self?.editor.picturesMade += 1 }
    /// As wide as Android's.
    static let thumbnailWidth = 240

    // MARK: Ink

    /// Each stroke on screen as PencilKit has it, by the stroke's id.
    var inked: [String: InkedStroke] = [:]
    /// The saved stroke behind each stroke on screen, by the seed PencilKit carries through.
    var bySeed: [UInt32: (page: String, element: StrokeElement)] = [:]
    /// Set while the canvas itself changes the drawing, so that change is not taken for the pen's.
    var applying = false
    var lastInput: InputTool = .unknown

    // MARK: What is drawn where

    /// What lies over the ink on each page, by page id.
    var covers: [String: Set<String>] = [:]
    /// Things the pen has touched while writing: they go beneath the ink at once, as they will when it lifts.
    var penDemoted: Set<String> = []
    /// Things drawn by the canvas's own chrome rather than on their page: a
    /// selection being carried, the words being typed over, a table being typed in.
    private(set) var hiddenIds: Set<String> = []
    /// The page whose things are hidden.
    private(set) var hiddenPage: String?
    /// True while the canvas itself edits the page, so the change is not taken for an undo under the selection.
    var ownEdit = false

    // MARK: Insets

    /// How far the bars at the top reach down, and the tray up, from the edges of the safe area.
    var topReserve: CGFloat = 68 { didSet { if topReserve != oldValue { updateReserves() } } }
    var bottomReserve: CGFloat = 0 { didSet { if bottomReserve != oldValue { updateReserves() } } }

    /// The canvas runs under the window's safe area; the bars and the tray stand inside it.
    func updateReserves() {
        surface.topInset = topReserve + safeAreaInsets.top
        surface.bottomReserve = bottomReserve + safeAreaInsets.bottom
    }

    override func safeAreaInsetsDidChange() {
        super.safeAreaInsetsDidChange()
        updateReserves()
    }

    // MARK: Gestures (see CanvasInput.swift)

    let touches = CanvasTouches()
    let undoTap = UITapGestureRecognizer()
    let redoTap = UITapGestureRecognizer()
    let hover = UIHoverGestureRecognizer()
    var mode: CanvasMode = .none
    var gestureIsFinger = false
    var gestureStart: TimeInterval = 0
    var gestureMoved = false
    var down: CGPoint = .zero
    var last: CGPoint = .zero
    var gesturePage = -1
    var tapOnPage = false
    var tapPage = -1
    var tapPageX: Float = 0
    var tapPageY: Float = 0
    var dismissedSelection = false
    var activateTarget: PageElement?
    var holdTarget: PageElement?
    var holdTimer: Timer?
    /// True while the touch in progress is the canvas's own, so PencilKit and the scroll view keep off it.
    var owning = false { didSet { if owning != oldValue { updateDrawing() } } }

    // MARK: Selection (see CanvasSelection.swift)

    var selection: Selection?
    var selectionDelta: Affine = .identity
    var turnStart: Float = 0
    var pointIndex = -1
    var pointOriginal: VectorElement?
    var widthOriginal: TextElement?
    var widthSide = 0
    var liftedInk: (image: UIImage, area: CGRect)?
    var snap = SnapState()
    var reportedBox: CGRect?

    // MARK: Tools (see CanvasTools.swift)

    var lasso: [(Float, Float)] = []
    var shapeStart: (Float, Float) = (0, 0)
    var shapeEnd: (Float, Float) = (0, 0)
    var shapeSeed: Int32 = 1
    var erasePage = -1
    var eraseLast: (Float, Float) = (0, 0)
    var queuedSweeps: [Eraser.Sweep] = []
    var queuedPage = -1
    var sweepLink: CADisplayLink?
    var cursor: (point: CGPoint, radius: CGFloat, eraser: Bool)?

    // MARK: Typing (see CanvasTyping.swift)

    var typing: Typing?
    var textTap: (Float, Float) = (0, 0)
    var keyboardTop: CGFloat = .greatestFiniteMagnitude

    // MARK: Pages turned across (see CanvasPaging.swift)

    var turnedPage = 0
    /// Where the pen or pointer moving the page has been, for how fast it was going when it lifted.
    var panTrail: [(at: CGPoint, time: TimeInterval)] = []
    var glide: Glide?

    /// A short note at the foot of the canvas, as Android's toast.
    let note = UILabel()
    /// True once a snapshot scene has put the canvas in its state.
    private var sceneSet = false

    init(editor: EditorModel, session: EditorSession) {
        self.editor = editor
        self.session = session
        pictures = CanvasPictures(read: { [weak session] hash in session?.storage.file(hash) })
        painter = ElementPainter(pictures: pictures)
        super.init(frame: .zero)
        backgroundColor = .clear
        surface.delegate = self
        surface.gate = self
        surface.onViewport = { [weak self] in self?.viewportChanged() }
        addSubview(surface)
        chrome.canvas = self
        addSubview(chrome)
        setUpNote()
        setUpGestures()
        session.onPagesChanged = { [weak self] in self?.pagesChanged() }
        session.onInkChanged = { [weak self] page in self?.inkChanged(page) }
        session.onBackgroundChanged = { [weak self] page in self?.backgroundChanged(page) }
        session.onUndoChanged = { [weak self] in self?.syncUndo() }
        NotificationCenter.default.addObserver(self, selector: #selector(keyboardMoved(_:)), name: UIResponder.keyboardWillChangeFrameNotification, object: nil)
        NotificationCenter.default.addObserver(self, selector: #selector(keyboardMoved(_:)), name: UIResponder.keyboardWillHideNotification, object: nil)
        NotificationCenter.default.addObserver(self, selector: #selector(memoryWarned), name: UIApplication.didReceiveMemoryWarningNotification, object: nil)
        thumbnails.totalCostLimit = 40 * 1024 * 1024
        editor.pagePicture = { [weak self] page in self?.thumbnail(page) }
        pagesChanged()
        syncUndo()
        toolsChanged()
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError() }

    override func layoutSubviews() {
        super.layoutSubviews()
        surface.frame = bounds
        chrome.frame = bounds
        layoutPages()
        placeTyping()
        layoutNote()
        #if DEBUG
        if !sceneSet, bounds.width > 0, let scene = Snapshot.scene {
            sceneSet = true
            DispatchQueue.main.async { CanvasScenes.run(self, scene: scene) }
        }
        #endif
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        if window == nil {
            commitText()
            memoryWarned()
        }
    }

    /// Lets go of the PDFs held open, which the next page drawn opens again.
    @objc private func memoryWarned() {
        Task { await PdfRenderer.shared.close() }
    }

    // MARK: Pages

    func pagesChanged() {
        clearSelection()
        surface.layout = NotebookLayout(sizes: session.pages.map(\.size), horizontal: editor.pageFlow == .horizontal)
        turnedPage = min(max(turnedPage, 0), max(session.pages.count - 1, 0))
        let ids = Set(session.pages.map(\.id))
        for (id, view) in pageViews where !ids.contains(id) {
            view.removeFromSuperview()
            pageViews[id] = nil
        }
        for (id, view) in pdfViews where !ids.contains(id) {
            view.removeFromSuperview()
            pdfViews[id] = nil
        }
        for (id, view) in coverViews where !ids.contains(id) {
            view.removeFromSuperview()
            coverViews[id] = nil
        }
        for (id, view) in shadows where !ids.contains(id) {
            view.removeFromSuperview()
            shadows[id] = nil
        }
        for page in session.pages {
            covers[page.id] = computeCovers(page.id)
        }
        refreshPageViews()
        rebuildInk()
        layoutPages()
        publishPages()
    }

    func publishPages() {
        editor.pages = session.pages.enumerated().map { index, page in
            PageInfo(id: page.id, number: index + 1, paper: page.paper, size: page.size, version: page.version)
        }
    }

    func syncUndo() {
        editor.canUndo = session.canUndo
        editor.canRedo = session.canRedo
    }

    /// The pages near what is in view have views; the rest let theirs go, so a
    /// long notebook keeps only a few pages' pictures in memory.
    func refreshPageViews() {
        let near = nearPages()
        for (index, page) in session.pages.enumerated() {
            if near.contains(index) {
                if pageViews[page.id] == nil {
                    let shadow = PageShadow()
                    shadows[page.id] = shadow
                    surface.underlay.insertSubview(shadow, at: 0)
                    let view = PageView()
                    view.drawContent = { [weak self] context, scale in self?.drawUnder(page.id, context: context, scale: scale) }
                    pageViews[page.id] = view
                    surface.underlay.addSubview(view)
                    if let pdf = page.pdf {
                        view.overPdf = true
                        let sheet = PdfPageView(pdf, url: session.storage.fileURL(pdf.blobHash), size: page.size)
                        pdfViews[page.id] = sheet
                        surface.underlay.insertSubview(sheet, belowSubview: view)
                    }
                    let cover = PageCoverView()
                    cover.drawContent = { [weak self] context, scale in self?.drawOver(page.id, context: context, scale: scale) }
                    coverViews[page.id] = cover
                    surface.overlay.addSubview(cover)
                }
                pageViews[page.id]?.size = page.size
                pageViews[page.id]?.paper = page.paper
                pdfViews[page.id]?.paper = page.paper
                coverViews[page.id]?.size = page.size
            } else {
                pageViews.removeValue(forKey: page.id)?.removeFromSuperview()
                pdfViews.removeValue(forKey: page.id)?.removeFromSuperview()
                coverViews.removeValue(forKey: page.id)?.removeFromSuperview()
                shadows.removeValue(forKey: page.id)?.removeFromSuperview()
            }
        }
    }

    /// The pages in view and two on either side.
    private func nearPages() -> ClosedRange<Int> {
        guard !session.pages.isEmpty, surface.layout.sizes.count == session.pages.count, surface.zoomScale > 0 else { return 0...0 }
        let zoom = surface.zoomScale
        let visible = CGRect(origin: surface.contentOffset, size: surface.bounds.size)
        let first = surface.layout.nearestPage(to: CGPoint(x: visible.minX / zoom, y: visible.minY / zoom)) ?? 0
        let last = surface.layout.nearestPage(to: CGPoint(x: visible.maxX / zoom, y: visible.maxY / zoom)) ?? 0
        let low = max(min(first, last) - 2, 0)
        let high = min(max(first, last) + 2, session.pages.count - 1)
        return low...max(low, high)
    }

    /// Places the pages' views for the zoom and scroll in force. `settled`
    /// draws again what no longer covers the screen, which a pinch in flight does not.
    func layoutPages(settled force: Bool = false) {
        let zoom = surface.zoomScale
        guard zoom > 0 else { return }
        let visible = CGRect(x: surface.contentOffset.x / zoom, y: surface.contentOffset.y / zoom, width: surface.bounds.width / zoom, height: surface.bounds.height / zoom)
        let settled = force || (!surface.isZooming && !surface.isZoomBouncing)
        for (index, page) in session.pages.enumerated() where surface.layout.sizes.indices.contains(index) {
            let frame = surface.layout.frame(index)
            pdfViews[page.id]?.place(origin: frame.origin, zoom: zoom, visible: visible, settled: settled)
            pageViews[page.id]?.place(origin: frame.origin, zoom: zoom, visible: visible, settled: settled)
            coverViews[page.id]?.place(origin: frame.origin, zoom: zoom, visible: visible, settled: settled)
            let whole = CGRect(x: frame.minX * zoom, y: frame.minY * zoom, width: frame.width * zoom, height: frame.height * zoom)
            if let shadow = shadows[page.id], shadow.frame != whole { shadow.frame = whole }
        }
    }

    /// Draws every page's views again, at the zoom in force: once a pinch settles.
    func redrawPages() {
        layoutPages(settled: true)
        for view in pageViews.values { view.redraw() }
        for view in coverViews.values { view.redraw() }
    }

    func redrawPage(_ pageId: String) {
        pageViews[pageId]?.setNeedsDisplay()
        coverViews[pageId]?.setNeedsDisplay()
    }

    func viewportChanged() {
        layoutPages()
        let before = Set(pageViews.keys)
        refreshPageViews()
        if Set(pageViews.keys) != before { layoutPages() }
        let page = editor.pageFlow == .horizontal && !surface.isDragging && !surface.isDecelerating ? turnedPage : surface.pageInView
        if editor.currentPage != page { editor.currentPage = page }
        let zoom = surface.zoomPercent
        if editor.zoomPercent != zoom { editor.zoomPercent = zoom }
        placeTyping()
        chromeChanged()
    }

    // MARK: Files from another device

    /// Shows pictures and PDFs that came while the notebook is open, where
    /// their pages were drawn without them. Nothing moves, and what is being
    /// written is not touched. What was never drawn finds its file by itself.
    func filesArrived(_ hashes: Set<String>) {
        for sheet in pdfViews.values where hashes.contains(sheet.ref.blobHash) {
            sheet.fileArrived(session.storage.fileURL(sheet.ref.blobHash))
        }
        // The sheet of pages asks again for the PDFs it lacked.
        if session.pages.contains(where: { $0.pdf.map { hashes.contains($0.blobHash) } ?? false }) { editor.picturesMade += 1 }

        let lacking = hashes.filter(pictures.isMissing).compactMap { hash in session.storage.fileURL(hash).map { (hash: hash, url: $0) } }
        if lacking.isEmpty { return }
        Task { [weak self] in
            for file in lacking {
                // A photograph takes a while to decode, and the pen may be down.
                let image = await Task.detached(priority: .userInitiated) { (try? Data(contentsOf: file.url)).flatMap { CanvasPictures.decode($0) } }.value
                guard let self else { return }
                if let image { pictureCame(image, as: file.hash) }
            }
        }
    }

    private func pictureCame(_ image: CGImage, as hash: String) {
        pictures.keep(image, as: hash)
        for page in session.pages where session.elements(page.id).contains(where: { $0.image?.blob == hash || $0.web?.image == hash }) {
            thumbnails.removeObject(forKey: Self.thumbnailKey(page.id, page.version))
            redrawPage(page.id)
        }
        // A selected picture is drawn by the chrome.
        chromeChanged()
        editor.picturesMade += 1
    }

    // MARK: What is drawn under the ink, and over it

    private func darkPaper(_ pageId: String) -> Bool {
        session.pages.first { $0.id == pageId }?.paper.tone.dark ?? false
    }

    private func drawUnder(_ pageId: String, context: CGContext, scale: CGFloat) {
        let over = covers[pageId] ?? []
        let shown = session.elements(pageId).filter { !$0.isStroke && !hiddenIds.contains($0.id) && !over.contains($0.id) }
        painter.draw(shown, darkPaper: darkPaper(pageId), in: context)
    }

    private func drawOver(_ pageId: String, context: CGContext, scale: CGFloat) {
        guard let over = covers[pageId], !over.isEmpty else { return }
        let shown = session.elements(pageId).filter { over.contains($0.id) && !hiddenIds.contains($0.id) }
        painter.draw(shown, darkPaper: darkPaper(pageId), in: context)
    }

    /// Which things on a page are drawn over the ink (see `InkLayers`).
    func computeCovers(_ pageId: String) -> Set<String> {
        InkLayers.over(session.elements(pageId), hidden: hiddenIds, demoted: penDemoted)
    }

    // MARK: Ink

    /// Draws every page's strokes again from what is in memory, reusing the
    /// PencilKit stroke of whatever has not changed.
    func rebuildInk() {
        var strokes: [PKStroke] = []
        var seeds: [UInt32: (page: String, element: StrokeElement)] = [:]
        var kept: [String: InkedStroke] = [:]
        for (index, page) in session.pages.enumerated() where surface.layout.sizes.indices.contains(index) {
            let origin = surface.layout.frame(index).origin
            for element in session.strokes(page.id) where !hiddenIds.contains(element.id) {
                var made: InkedStroke
                if let known = inked[element.id], known.origin == origin, known.element == element, seeds[known.stroke.randomSeed] == nil {
                    made = known
                } else {
                    let seed = freshSeed(avoiding: seeds)
                    var stroke = PencilStrokes.stroke(from: element, randomSeed: seed)
                    stroke.transform = stroke.transform.concatenating(CGAffineTransform(translationX: origin.x, y: origin.y))
                    made = InkedStroke(element: element, origin: origin, stroke: stroke)
                }
                kept[element.id] = made
                seeds[made.stroke.randomSeed] = (page.id, element)
                strokes.append(made.stroke)
            }
        }
        inked = kept
        bySeed = seeds
        applying = true
        surface.drawing = PKDrawing(strokes: strokes)
        applying = false
    }

    /// What is on one page changed: its ink, what lies over it, and the selection if someone else changed it.
    func inkChanged(_ pageId: String) {
        if !ownEdit, let selected = selection, selected.pageId == pageId {
            // Undo or another edit changed the page under the selection.
            dropSelection()
        }
        covers[pageId] = computeCovers(pageId)
        rebuildInk()
        redrawPage(pageId)
        if let index = session.indexOf(pageId), index < editor.pages.count {
            editor.pages[index].version = session.pages[index].version
        }
    }

    func backgroundChanged(_ pageId: String) {
        if let index = session.indexOf(pageId) {
            pageViews[pageId]?.paper = session.pages[index].paper
            pdfViews[pageId]?.paper = session.pages[index].paper
        }
        redrawPage(pageId)
        publishPages()
        chromeChanged()
    }

    /// Hides things on a page from it, to be drawn by the canvas's chrome
    /// instead, or shows them again: their pages, and the ink if any of them
    /// is ink, are drawn again.
    func setHidden(_ ids: Set<String>, on pageId: String?) {
        let before = hiddenIds
        let oldPage = hiddenPage
        if before == ids, oldPage == pageId { return }
        hiddenIds = ids
        hiddenPage = ids.isEmpty ? nil : pageId
        for page in Set([oldPage, pageId].compactMap { $0 }) {
            covers[page] = computeCovers(page)
            redrawPage(page)
        }
        let changed = before.symmetricDifference(ids)
        let pages = Set([oldPage, pageId].compactMap { $0 })
        if pages.contains(where: { page in session.strokes(page).contains { changed.contains($0.id) } }) {
            rebuildInk()
        }
    }

    func canvasViewDrawingDidChange(_ canvasView: PKCanvasView) {
        guard !applying else { return }
        // A stroke the pen just finished: saved on the page under it, and drawn again from what was saved.
        var added: [String: [PageElement]] = [:]
        for stroke in canvasView.drawing.strokes where bySeed[stroke.randomSeed] == nil {
            let bounds = stroke.renderBounds
            let middle = CGPoint(x: bounds.midX, y: bounds.midY)
            guard let index = surface.layout.page(at: middle) ?? surface.layout.nearestPage(to: middle) else { continue }
            let origin = surface.layout.frame(index).origin
            let local = stroke.shifted(by: CGPoint(x: -origin.x, y: -origin.y))
            let brush = editor.tools.brush()
            guard var element = try? PencilStrokes.element(from: local, tool: lastInput, size: brush?.size, id: Ids.next(), z: session.nextZ()) else { continue }
            element.pageId = session.pages[index].id
            if let brush, brush.kind == element.brush.kind { element.brush = BrushSpec(kind: brush.kind, colorArgb: brush.colorArgb, size: element.brush.size) }
            added[element.pageId, default: []].append(.stroke(element))
        }
        penDemoted = []
        if added.isEmpty {
            // Something PencilKit did on its own (an undo of its own, say): put back what is saved.
            rebuildInk()
            return
        }
        // What one touch drew is one undo step on each page.
        for (page, strokes) in added { session.add(strokes, to: page) }
    }

    func scrollViewDidZoom(_ scrollView: UIScrollView) {
        surface.fitContent()
    }

    func scrollViewDidEndZooming(_ scrollView: UIScrollView, with view: UIView?, atScale scale: CGFloat) {
        redrawPages()
        chromeChanged()
    }

    func scrollViewDidScroll(_ scrollView: UIScrollView) {
        viewportChanged()
    }

    func scrollViewWillEndDragging(_ scrollView: UIScrollView, withVelocity velocity: CGPoint, targetContentOffset: UnsafeMutablePointer<CGPoint>) {
        settleAcross(velocity: velocity, target: targetContentOffset)
    }

    func canvasViewDidBeginUsingTool(_ canvasView: PKCanvasView) {
        // A pen writing over something put over the ink takes it beneath the ink at once, as lifting the pen would.
        cancelHoldIfMoved()
    }

    func noteInput(_ input: InputTool) {
        lastInput = input
        if input == .stylus, !editor.tools.stylusSeen {
            editor.tools.stylusSeen = true
        }
    }

    private func freshSeed(avoiding taken: [UInt32: (page: String, element: StrokeElement)]) -> UInt32 {
        while true {
            let seed = UInt32.random(in: 0...UInt32.max)
            if taken[seed] == nil { return seed }
        }
    }

    // MARK: Tools

    /// PencilKit draws only the pens; every other tool is the canvas's own.
    func toolsChanged() {
        let tools = editor.tools
        // While the controls are away a finger only moves the page, so its tap can always bring them back.
        // So it does with nothing in hand, or in a locked notebook.
        let fingers = !editor.focused && !editor.locked && tools.tool != .hand && tools.fingerDraws
        surface.drawingPolicy = fingers ? .anyInput : .pencilOnly
        surface.fingersToScroll = fingers ? 2 : 1
        if let brush = tools.brush(), !editor.locked {
            let width = PencilStrokes.pointWidth(kind: brush.kind, size: brush.size, pressure: nil)
            let ink = PKInkingTool(ink: PencilStrokes.ink(for: brush), width: width)
            if (surface.tool as? PKInkingTool) != ink { surface.tool = ink }
        }
        updateDrawing()
    }

    /// PencilKit's own pen works while a pen is in hand, the notebook is open
    /// for writing, and the canvas is not using the touch for something else.
    func updateDrawing() {
        let draws = editor.tools.brush() != nil && !editor.locked && !owning && typing == nil
        if surface.drawingGestureRecognizer.isEnabled != draws { surface.drawingGestureRecognizer.isEnabled = draws }
    }

    // MARK: Coordinates

    /// A point of this view as a point of the notebook, in page points from its top left.
    func notebookPoint(_ point: CGPoint) -> CGPoint {
        let content = surface.convert(point, from: self)
        let zoom = max(surface.zoomScale, 0.0001)
        return CGPoint(x: content.x / zoom, y: content.y / zoom)
    }

    /// The page under a point of this view, or nil beside the pages.
    func pageIndex(at point: CGPoint) -> Int? {
        surface.layout.page(at: notebookPoint(point))
    }

    func pageOrigin(_ index: Int) -> CGPoint {
        surface.layout.sizes.indices.contains(index) ? surface.layout.frame(index).origin : .zero
    }

    /// A point of this view in page points of a page.
    func pagePoint(_ point: CGPoint, page index: Int) -> (Float, Float) {
        let notebook = notebookPoint(point)
        let origin = pageOrigin(index)
        return (Float(notebook.x - origin.x), Float(notebook.y - origin.y))
    }

    /// A point of a page as a point of this view.
    func viewPoint(page index: Int, _ x: Float, _ y: Float) -> CGPoint {
        let origin = pageOrigin(index)
        let zoom = surface.zoomScale
        let content = CGPoint(x: (origin.x + CGFloat(x)) * zoom, y: (origin.y + CGFloat(y)) * zoom)
        return convert(content, from: surface)
    }

    /// The transform from a page's points to this view's.
    func pageToView(_ index: Int) -> CGAffineTransform {
        let origin = viewPoint(page: index, 0, 0)
        let zoom = surface.zoomScale
        return CGAffineTransform(a: zoom, b: 0, c: 0, d: zoom, tx: origin.x, ty: origin.y)
    }

    /// Page points per view point at the zoom in force.
    var pagePerView: Float { Float(1 / max(surface.zoomScale, 0.0001)) }

    // MARK: Pictures of pages

    /// A page as it looks, kept until the page changes; nil until the PDF it stands on is there.
    func thumbnail(_ info: PageInfo) -> CGImage? {
        // Read so the sheet asks again when a picture it waits for has been made.
        _ = editor.picturesMade
        let key = Self.thumbnailKey(info.id, info.version)
        if let known = thumbnails.object(forKey: key) { return known }
        guard let page = session.pages.first(where: { $0.id == info.id }), page.size.width > 0 else { return nil }
        var ground: PdfGround?
        if let pdf = page.pdf {
            switch pdfThumbnails.picture(pdf, url: session.storage.fileURL(pdf.blobHash)) {
            case let .made(picture): ground = .picture(picture)
            case .waiting: return nil
            case .none: break
            }
        }
        let width = CGFloat(Self.thumbnailWidth)
        let scale = width / CGFloat(page.size.width)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        let image = UIGraphicsImageRenderer(size: CGSize(width: width, height: (CGFloat(page.size.height) * scale).rounded()), format: format).image { context in
            context.cgContext.scaleBy(x: scale, y: scale)
            painter.drawPage(page, elements: session.elements(page.id), in: context.cgContext, scale: scale, pixel: 1, pdf: ground)
        }.cgImage
        // One without its PDF is not kept, as the file may still come from another device.
        if let image, page.pdf == nil || ground != nil { thumbnails.setObject(image, forKey: key, cost: image.bytesPerRow * image.height) }
        return image
    }

    private static func thumbnailKey(_ pageId: String, _ version: Int) -> NSString { "\(pageId)@\(version)" as NSString }

    // MARK: A short note

    private func setUpNote() {
        note.font = .systemFont(ofSize: 14, weight: .medium)
        note.textColor = .white
        note.backgroundColor = UIColor(argb: 0xE620_2124)
        note.textAlignment = .center
        note.layer.cornerRadius = 18
        note.layer.masksToBounds = true
        note.alpha = 0
        note.isUserInteractionEnabled = false
        addSubview(note)
    }

    private func layoutNote() {
        let size = note.intrinsicContentSize
        let width = min(size.width + 36, bounds.width - 32)
        note.frame = CGRect(x: (bounds.width - width) / 2, y: bounds.height - surface.bottomReserve - 36 - 24, width: width, height: 36)
    }

    /// Shows a short note at the foot of the canvas for a moment.
    func show(note text: String) {
        note.text = text
        layoutNote()
        note.layer.removeAllAnimations()
        note.alpha = 1
        UIView.animate(withDuration: 0.3, delay: 2.2, options: [.beginFromCurrentState]) { self.note.alpha = 0 }
    }
}

extension PKInkingTool {
    static func != (l: PKInkingTool, r: PKInkingTool) -> Bool {
        l.inkType != r.inkType || l.width != r.width || l.color != r.color
    }
}

extension PKStroke {
    /// The same stroke with every point moved by an offset, its transform kept.
    func shifted(by offset: CGPoint) -> PKStroke {
        if offset == .zero { return self }
        let moved = path.map { point in
            PKStrokePoint(
                location: CGPoint(x: point.location.x + offset.x, y: point.location.y + offset.y),
                timeOffset: point.timeOffset,
                size: point.size,
                opacity: point.opacity,
                force: point.force,
                azimuth: point.azimuth,
                altitude: point.altitude,
                secondaryScale: point.secondaryScale
            )
        }
        let newPath = PKStrokePath(controlPoints: moved, creationDate: path.creationDate)
        return PKStroke(ink: ink, path: newPath, transform: transform, mask: mask, randomSeed: randomSeed)
    }
}
