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
/// zoomed and scrolled as one. The pages' paper and everything on them that is
/// not ink lie beneath it in `PageViews`, and the selection, lasso and eraser
/// above it.
///
/// Zoom follows Android's camera: 100% is the widest page filling the width
/// less 16 on either side; it zooms out to 40% of that and in to eight times
/// it. Pages start below the bars at the top and stop above the tray.
final class NotebookSurface: PKCanvasView {
    /// Lays the pages, scaled, under the ink.
    let underlay = UIView()
    var layout = NotebookLayout(sizes: [], horizontal: false) {
        didSet { if layout != oldValue { relayout(keepZoom: true) } }
    }
    /// How far the bars at the top reach down, and the tray up.
    var topInset: CGFloat = 68 { didSet { if topInset != oldValue { updateInsets() } } }
    var bottomReserve: CGFloat = 0 { didSet { if bottomReserve != oldValue { updateInsets() } } }
    let edgeInset: CGFloat = 16
    private(set) var fitScale: CGFloat = 1
    private var laidOutWidth: CGFloat = 0
    private var positioned = false
    /// Called whenever the zoom or the scroll changes.
    var onViewport: (() -> Void)?

    override init(frame: CGRect) {
        super.init(frame: frame)
        backgroundColor = .clear
        isOpaque = false
        // The page is paper: inks keep their colours whatever the system's appearance.
        overrideUserInterfaceStyle = .light
        underlay.isUserInteractionEnabled = false
        insertSubview(underlay, at: 0)
        showsVerticalScrollIndicator = false
        showsHorizontalScrollIndicator = false
        bouncesZoom = true
        contentInsetAdjustmentBehavior = .never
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
        // PencilKit keeps its drawing view at the front; the pages stay beneath it.
        if subviews.first !== underlay { sendSubviewToBack(underlay) }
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
        updateInsets()
        onViewport?()
    }

    private func updateInsets() {
        let side = max(edgeInset, (bounds.width - contentSize.width) / 2)
        contentInset = UIEdgeInsets(top: topInset, left: side, bottom: edgeInset * 2 + bottomReserve, right: side)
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
    func scrollToPage(_ index: Int, animated: Bool) {
        guard layout.sizes.indices.contains(index) else { return }
        let frame = layout.frame(index)
        if layout.horizontal {
            let x = frame.midX * zoomScale - bounds.width / 2
            setContentOffset(CGPoint(x: x, y: contentOffset.y), animated: animated)
        } else {
            let maxY = max(contentSize.height + contentInset.bottom - bounds.height, -contentInset.top)
            let y = min(frame.minY * zoomScale - contentInset.top, maxY)
            setContentOffset(CGPoint(x: contentOffset.x, y: y), animated: animated)
        }
    }
}
