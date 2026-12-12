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
        view.surface.topInset = topInset
        view.surface.bottomReserve = bottomReserve
        view.toolsChanged()
    }
}

/// The canvas as UIKit draws it: the PencilKit surface with the pages under
/// it, and the layer for selections, the lasso and the eraser over it.
final class EditorCanvasView: UIView, PKCanvasViewDelegate, UIGestureRecognizerDelegate {
    let editor: EditorModel
    let session: EditorSession
    let surface = NotebookSurface()
    private var pageViews: [String: PageView] = [:]
    /// The saved stroke behind each stroke on screen, by the seed PencilKit carries through moves and copies.
    private var bySeed: [UInt32: (page: String, element: StrokeElement)] = [:]
    /// Set while the canvas itself changes the drawing, so that change is not taken for the pen's.
    private var applying = false
    private var lastInput: InputTool = .unknown

    init(editor: EditorModel, session: EditorSession) {
        self.editor = editor
        self.session = session
        super.init(frame: .zero)
        backgroundColor = .clear
        surface.delegate = self
        surface.onViewport = { [weak self] in self?.viewportChanged() }
        addSubview(surface)
        let recognizer = InputKindRecognizer { [weak self] input in self?.noteInput(input) }
        recognizer.delegate = self
        surface.addGestureRecognizer(recognizer)
        session.onPagesChanged = { [weak self] in self?.pagesChanged() }
        session.onInkChanged = { [weak self] page in self?.inkChanged(page) }
        pagesChanged()
        toolsChanged()
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError() }

    override func layoutSubviews() {
        super.layoutSubviews()
        surface.frame = bounds
        layoutPages()
    }

    // MARK: Pages

    private func pagesChanged() {
        surface.layout = NotebookLayout(sizes: session.pages.map(\.size), horizontal: editor.pageFlow == .horizontal)
        let ids = Set(session.pages.map(\.id))
        for (id, view) in pageViews where !ids.contains(id) {
            view.removeFromSuperview()
            pageViews[id] = nil
        }
        for page in session.pages where pageViews[page.id] == nil {
            let view = PageView()
            pageViews[page.id] = view
            surface.underlay.addSubview(view)
        }
        for page in session.pages {
            pageViews[page.id]?.size = page.size
            pageViews[page.id]?.paper = page.paper
        }
        redrawInk()
        layoutPages()
        editor.pages = session.pages.enumerated().map { index, page in
            PageInfo(id: page.id, number: index + 1, paper: page.paper, size: page.size, version: page.version)
        }
        editor.canUndo = session.canUndo
        editor.canRedo = session.canRedo
    }

    private func layoutPages() {
        let scale = surface.zoomScale
        for (index, page) in session.pages.enumerated() {
            guard let view = pageViews[page.id], surface.layout.sizes.indices.contains(index) else { continue }
            let frame = surface.layout.frame(index)
            view.frame = CGRect(x: frame.minX * scale, y: frame.minY * scale, width: frame.width * scale, height: frame.height * scale)
        }
    }

    private func viewportChanged() {
        layoutPages()
        let page = surface.pageInView
        if editor.currentPage != page { editor.currentPage = page }
        let zoom = surface.zoomPercent
        if editor.zoomPercent != zoom { editor.zoomPercent = zoom }
    }

    // MARK: Ink

    /// Draws every page's strokes again from what is saved.
    private func redrawInk() {
        var strokes: [PKStroke] = []
        var seeds: [UInt32: (page: String, element: StrokeElement)] = [:]
        for (index, page) in session.pages.enumerated() where surface.layout.sizes.indices.contains(index) {
            let origin = surface.layout.frame(index).origin
            for element in session.strokes(page.id) {
                let seed = freshSeed(avoiding: seeds)
                seeds[seed] = (page.id, element)
                var stroke = PencilStrokes.stroke(from: element, randomSeed: seed)
                stroke.transform = stroke.transform.concatenating(CGAffineTransform(translationX: origin.x, y: origin.y))
                strokes.append(stroke)
            }
        }
        bySeed = seeds
        applying = true
        surface.drawing = PKDrawing(strokes: strokes)
        applying = false
        editor.canUndo = session.canUndo
        editor.canRedo = session.canRedo
    }

    private func inkChanged(_ pageId: String) {
        redrawInk()
        pageViews[pageId]?.setNeedsDisplay()
    }

    func canvasViewDrawingDidChange(_ canvasView: PKCanvasView) {
        guard !applying else { return }
        // A stroke the pen just finished: saved on the page under it, and drawn again from what was saved.
        var added: [String: [StrokeElement]] = [:]
        for stroke in canvasView.drawing.strokes where bySeed[stroke.randomSeed] == nil {
            let bounds = stroke.renderBounds
            let middle = CGPoint(x: bounds.midX, y: bounds.midY)
            guard let index = surface.layout.page(at: middle) ?? surface.layout.nearestPage(to: middle) else { continue }
            let origin = surface.layout.frame(index).origin
            let local = stroke.shifted(by: CGPoint(x: -origin.x, y: -origin.y))
            let brush = editor.tools.brush()
            guard let element = try? PencilStrokes.element(from: local, tool: lastInput, size: brush?.size, id: Ids.next(), z: session.nextZ()) else { continue }
            added[session.pages[index].id, default: []].append(element)
        }
        if added.isEmpty {
            // Something PencilKit did on its own (an undo of its own, say): put back what is saved.
            redrawInk()
            return
        }
        for (page, strokes) in added { session.addStrokes(strokes, to: page) }
    }

    func scrollViewDidZoom(_ scrollView: UIScrollView) {
        surface.fitContent()
    }

    func scrollViewDidScroll(_ scrollView: UIScrollView) {
        viewportChanged()
    }

    private func noteInput(_ input: InputTool) {
        lastInput = input
        if input == .stylus, !editor.tools.stylusSeen {
            editor.tools.stylusSeen = true
        }
    }

    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool {
        true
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
        surface.drawingPolicy = editor.locked ? .pencilOnly : (tools.fingerDraws ? .anyInput : .pencilOnly)
        if let brush = tools.brush(), !editor.locked {
            surface.drawingGestureRecognizer.isEnabled = true
            let width = PencilStrokes.pointWidth(kind: brush.kind, size: brush.size, pressure: nil)
            surface.tool = PKInkingTool(PencilStrokes.inkType(for: brush.kind), color: UIColor(argb: brush.colorArgb), width: width)
        } else {
            surface.drawingGestureRecognizer.isEnabled = false
        }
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

/// Notes whether a pencil, a finger or a pointer is touching the page, so a
/// stroke is saved with the tool that drew it. It never takes the touch.
final class InputKindRecognizer: UIGestureRecognizer {
    private let report: (InputTool) -> Void

    init(report: @escaping (InputTool) -> Void) {
        self.report = report
        super.init(target: nil, action: nil)
        cancelsTouchesInView = false
        delaysTouchesBegan = false
        delaysTouchesEnded = false
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
        if let touch = touches.first {
            report(Self.tool(for: touch.type))
        }
        state = .failed
    }

    static func tool(for type: UITouch.TouchType) -> InputTool {
        switch type {
        case .pencil: .stylus
        case .direct: .touch
        case .indirectPointer, .indirect: .mouse
        @unknown default: .unknown
        }
    }
}
