import BanshoModel
import BanshoPencil
import PencilKit
import UIKit

/// Where each page of a notebook sits, in page points, as Android's
/// `PageLayout` lays them: down the page, stacked with a 14 point gap and
/// centred on one axis; across, side by side and centred on the tallest.
/// Here the notebook's space starts at (0, 0) at its top left corner, since
/// that is the space PencilKit draws in.
struct NotebookLayout: Equatable {
    var sizes: [PageSize]
    var horizontal: Bool
    var gap: CGFloat = 14

    private(set) var origins: [CGPoint] = []
    private(set) var size: CGSize = .zero

    init(sizes: [PageSize], horizontal: Bool, gap: CGFloat = 14) {
        self.sizes = sizes
        self.horizontal = horizontal
        self.gap = gap
        let widest = sizes.map { CGFloat($0.width) }.max() ?? 0
        let tallest = sizes.map { CGFloat($0.height) }.max() ?? 0
        var along: CGFloat = 0
        var origins: [CGPoint] = []
        for (index, page) in sizes.enumerated() {
            let w = CGFloat(page.width)
            let h = CGFloat(page.height)
            origins.append(horizontal ? CGPoint(x: along, y: (tallest - h) / 2) : CGPoint(x: (widest - w) / 2, y: along))
            along += horizontal ? w : h
            if index < sizes.count - 1 { along += gap }
        }
        self.origins = origins
        size = horizontal ? CGSize(width: along, height: tallest) : CGSize(width: widest, height: along)
    }

    var maxWidth: CGFloat { sizes.map { CGFloat($0.width) }.max() ?? 0 }
    var maxHeight: CGFloat { sizes.map { CGFloat($0.height) }.max() ?? 0 }

    func frame(_ index: Int) -> CGRect {
        CGRect(origin: origins[index], size: CGSize(width: CGFloat(sizes[index].width), height: CGFloat(sizes[index].height)))
    }

    /// The page under a point of the notebook, or nil in a gap or beside a narrower page.
    func page(at point: CGPoint) -> Int? {
        guard let index = nearestPage(to: point) else { return nil }
        return frame(index).contains(point) ? index : nil
    }

    /// The page nearest a point along the way pages follow each other.
    func nearestPage(to point: CGPoint) -> Int? {
        guard !sizes.isEmpty else { return nil }
        let along = horizontal ? point.x : point.y
        var best = 0
        var distance = CGFloat.greatestFiniteMagnitude
        for index in sizes.indices {
            let box = frame(index)
            let low = horizontal ? box.minX : box.minY
            let high = horizontal ? box.maxX : box.maxY
            let d = along < low ? low - along : (along > high ? along - high : 0)
            if d < distance {
                distance = d
                best = index
            }
        }
        return best
    }
}

/// The ink layer of the editor: one PencilKit canvas over the whole notebook,
/// so the Apple Pencil writes with PencilKit's own feel and lag on every page,
/// zoomed and scrolled as one. The pages' paper and what lies beneath the ink
/// are in `underlay`; what was put over the ink after it was written is in
/// `overlay`, above PencilKit's own drawing; the selection, lasso and eraser
/// are drawn over the whole surface by the canvas.
///
/// Zoom follows Android's camera: 100% is the widest page filling the width
/// less 16 on either side; it zooms out to 40% of that and in to eight times
/// it. Pages start below the bars at the top and stop above the tray.
final class NotebookSurface: PKCanvasView {
    /// Lays the pages, scaled, under the ink.
    let underlay = UIView()
    /// Holds what lies on the pages over the ink, scaled as they are.
    let overlay = UIView()
    /// Asked whether the scroll view's own pan may start with this many
    /// touches, and its pinch: not while the canvas is using the touch.
    weak var gate: SurfaceGate?
    var layout = NotebookLayout(sizes: [], horizontal: false) {
        didSet { if layout != oldValue { relayout(keepZoom: true) } }
    }
    /// How far the bars at the top reach down, and the tray up.
    var topInset: CGFloat = 68 {
        didSet {
            guard topInset != oldValue else { return }
            // A notebook still resting at its top moves down with the bars; one scrolled away keeps its place.
            let resting = positioned && contentOffset.y <= -contentInset.top + 1
            updateInsets()
            if resting, !layout.horizontal { contentOffset.y = -contentInset.top }
        }
    }
    var bottomReserve: CGFloat = 0 { didSet { if bottomReserve != oldValue { updateInsets() } } }
    let edgeInset: CGFloat = 16
    private(set) var fitScale: CGFloat = 1
    private var laidOutWidth: CGFloat = 0
    private var positioned = false
    /// Called whenever the zoom or the scroll changes.
    var onViewport: (() -> Void)?
    /// How many fingers scroll: two while one draws, or else one.
    var fingersToScroll = 1 { didSet { keepFingersToScroll() } }
    private var panWatch: NSKeyValueObservation?

    override init(frame: CGRect) {
        super.init(frame: frame)
        backgroundColor = .clear
        isOpaque = false
        // The page is paper: inks keep their colours whatever the system's appearance.
        overrideUserInterfaceStyle = .light
        underlay.isUserInteractionEnabled = false
        insertSubview(underlay, at: 0)
        overlay.isUserInteractionEnabled = false
        addSubview(overlay)
        showsVerticalScrollIndicator = false
        showsHorizontalScrollIndicator = false
        bouncesZoom = true
        contentInsetAdjustmentBehavior = .never
        // PencilKit sets this too, in its own time: a moment after a notebook opens it can ask for two
        // fingers though one has nothing to draw, and the page would not scroll until a tool was touched.
        panWatch = panGestureRecognizer.observe(\.minimumNumberOfTouches) { [weak self] _, _ in
            MainActor.assumeIsolated { self?.keepFingersToScroll() }
        }
    }

    private func keepFingersToScroll() {
        if panGestureRecognizer.minimumNumberOfTouches != fingersToScroll { panGestureRecognizer.minimumNumberOfTouches = fingersToScroll }
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError() }

    override func layoutSubviews() {
        super.layoutSubviews()
        if bounds.width > 0, bounds.width != laidOutWidth {
            laidOutWidth = bounds.width
            relayout(keepZoom: true)
        }
        // The notebook opens at its top, below the bars.
        if !positioned, bounds.height > 0, contentSize.height > 0 {
            positioned = true
            contentOffset = CGPoint(x: -contentInset.left, y: -contentInset.top)
        }
        // PencilKit keeps its drawing view at the front; the pages stay beneath it, and what lies over the ink above it.
        if subviews.first !== underlay { sendSubviewToBack(underlay) }
        if subviews.last !== overlay { bringSubviewToFront(overlay) }
    }

    override func gestureRecognizerShouldBegin(_ recognizer: UIGestureRecognizer) -> Bool {
        if recognizer === panGestureRecognizer, gate?.surfaceMayScroll(touches: recognizer.numberOfTouches) == false { return false }
        if recognizer === pinchGestureRecognizer, gate?.surfaceMayScroll(touches: recognizer.numberOfTouches) == false { return false }
        return super.gestureRecognizerShouldBegin(recognizer)
    }

    /// The zoom called 100%: down the page, the widest page fills the width;
    /// across, the largest page fits whole between the bars and the tray.
    private func fitScaleFor(_ size: CGSize) -> CGFloat {
        guard layout.maxWidth > 0 else { return 1 }
        let across = max(size.width - edgeInset * 2, 1) / layout.maxWidth
        if !layout.horizontal || layout.maxHeight <= 0 { return across }
        let room = size.height - topInset - bottomReserve - edgeInset * 2
        return room > 0 ? min(across, room / layout.maxHeight) : across
    }

    func relayout(keepZoom: Bool) {
        guard bounds.width > 0 else { return }
        // The point of the notebook at the top of the view stays there.
        let topDoc = zoomScale > 0 ? (contentOffset.y + contentInset.top) / zoomScale : 0
        let ratio = fitScale > 0 ? zoomScale / fitScale : 1
        fitScale = fitScaleFor(bounds.size)
        minimumZoomScale = layout.horizontal ? fitScale : fitScale * 0.4
        maximumZoomScale = fitScale * 8
        let wanted = keepZoom ? min(max(fitScale * ratio, minimumZoomScale), maximumZoomScale) : fitScale
        if abs(zoomScale - wanted) > 0.0001 { zoomScale = wanted }
        fitContent()
        if positioned {
            contentOffset = CGPoint(x: contentOffset.x, y: max(topDoc, 0) * zoomScale - contentInset.top)
        }
    }

    /// The scrollable area is the notebook at the current zoom, centred
    /// sideways while it is narrower than the view.
    func fitContent() {
        contentSize = CGSize(width: layout.size.width * zoomScale, height: layout.size.height * zoomScale)
        underlay.frame = CGRect(origin: .zero, size: contentSize)
        overlay.frame = underlay.frame
        updateInsets()
        onViewport?()
    }

    private func updateInsets() {
        if layout.horizontal, !layout.sizes.isEmpty {
            // Across, the first and the last page can each be shown whole in the middle of the view,
            // and the row of pages stands in the middle of the room between the bars and the tray.
            let first = CGFloat(layout.sizes[0].width) * zoomScale
            let last = CGFloat(layout.sizes[layout.sizes.count - 1].width) * zoomScale
            let room = bounds.height - topInset - bottomReserve - edgeInset * 2
            let spare = max((room - contentSize.height) / 2, 0)
            contentInset = UIEdgeInsets(
                top: topInset + edgeInset + spare,
                left: max(edgeInset, (bounds.width - first) / 2),
                bottom: bottomReserve + edgeInset + spare,
                right: max(edgeInset, (bounds.width - last) / 2)
            )
            return
        }
        let side = max(edgeInset, (bounds.width - contentSize.width) / 2)
        contentInset = UIEdgeInsets(top: topInset, left: side, bottom: edgeInset * 2 + bottomReserve, right: side)
    }

    /// Across, where the view stands to show a page at the zoom in force:
    /// centred where it fits, otherwise from its leading edge, the left one
    /// when turning forward; and down, centred in the room where the page
    /// fits it, otherwise from its top.
    func pageOffset(_ index: Int, forward: Bool = true) -> CGPoint {
        guard layout.sizes.indices.contains(index) else { return contentOffset }
        let frame = layout.frame(index)
        let width = frame.width * zoomScale
        let x: CGFloat
        if width <= bounds.width - edgeInset * 2 {
            x = frame.midX * zoomScale - bounds.width / 2
        } else if forward {
            x = frame.minX * zoomScale - edgeInset
        } else {
            x = frame.maxX * zoomScale - bounds.width + edgeInset
        }
        let height = frame.height * zoomScale
        let room = bounds.height - topInset - bottomReserve - edgeInset * 2
        let y = height <= room
            ? frame.minY * zoomScale - (topInset + edgeInset + (room - height) / 2)
            : frame.minY * zoomScale - topInset - edgeInset
        return CGPoint(x: x, y: y)
    }

    /// Across, an offset held to a page: no further than its edges, and centred where it is smaller than the view.
    func heldOffset(_ index: Int, from offset: CGPoint) -> CGPoint {
        guard layout.sizes.indices.contains(index) else { return offset }
        let frame = layout.frame(index)
        let width = frame.width * zoomScale
        if width <= bounds.width - edgeInset * 2 { return CGPoint(x: frame.midX * zoomScale - bounds.width / 2, y: offset.y) }
        let low = frame.minX * zoomScale - edgeInset
        let high = frame.maxX * zoomScale - bounds.width + edgeInset
        return CGPoint(x: min(max(offset.x, low), high), y: offset.y)
    }

    /// Zoom relative to fitting the width, in percent.
    var zoomPercent: Int { Int((zoomScale / fitScale * 100).rounded()) }

    /// Back to the natural page width, keeping the top of the view where it is.
    func fitWidth() {
        let top = (contentOffset.y + contentInset.top) / zoomScale
        setZoomScale(fitScale, animated: false)
        fitContent()
        contentOffset = CGPoint(x: -contentInset.left, y: top * zoomScale - contentInset.top)
    }

    /// A point in this view as a point of the notebook, in page points from its top left.
    func notebookPoint(_ point: CGPoint) -> CGPoint {
        CGPoint(x: point.x / zoomScale, y: point.y / zoomScale)
    }

    /// A rectangle of the notebook as seen in the window's own coordinates of this view's superview.
    func viewRect(_ rect: CGRect) -> CGRect {
        let scaled = CGRect(x: rect.minX * zoomScale, y: rect.minY * zoomScale, width: rect.width * zoomScale, height: rect.height * zoomScale)
        return convert(scaled, to: superview)
    }

    /// The first page whose top is in view, the way Android names the page in view.
    var pageInView: Int {
        let middle = CGPoint(x: (contentOffset.x + bounds.width / 2) / zoomScale, y: (contentOffset.y + contentInset.top + 1) / zoomScale)
        return layout.nearestPage(to: middle) ?? 0
    }

    /// Scrolls so the given page starts at the top of the view (across: is shown whole).
    func scrollToPage(_ index: Int, animated: Bool, forward: Bool = true) {
        guard layout.sizes.indices.contains(index) else { return }
        let frame = layout.frame(index)
        if layout.horizontal {
            setContentOffset(pageOffset(index, forward: forward), animated: animated)
        } else {
            let maxY = max(contentSize.height + contentInset.bottom - bounds.height, -contentInset.top)
            let y = min(frame.minY * zoomScale - contentInset.top, maxY)
            setContentOffset(CGPoint(x: contentOffset.x, y: y), animated: animated)
        }
    }
}

/// What the surface asks the canvas before scrolling or zooming on its own.
@MainActor
protocol SurfaceGate: AnyObject {
    /// False while the canvas is using the touches for something of its own:
    /// a selection being carried, the lasso, the eraser.
    func surfaceMayScroll(touches: Int) -> Bool
}
