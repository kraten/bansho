import BanshoModel
import UIKit

extension EditorCanvasView {
    static let minShapeExtent: Float = 3

    // MARK: Shapes and lines

    func beginShape() {
        mode = .shape
        shapeStart = (tapPageX, tapPageY)
        shapeEnd = shapeStart
        // One wobble for the whole drag, so the outline does not shimmer while it is drawn.
        shapeSeed = Int32.random(in: 1...Int32.max)
    }

    /// The shape or line the drag so far would make, or nil while it is too small to be one.
    func shapeDraft(pageId: String, id: String, z: Int64) -> VectorElement? {
        if hypotf(shapeEnd.0 - shapeStart.0, shapeEnd.1 - shapeStart.1) < Self.minShapeExtent { return nil }
        let tools = editor.tools
        return VectorDrafts.drag(tools, tool: tools.tool, id: id, pageId: pageId, z: z, seed: shapeSeed, shapeStart.0, shapeStart.1, shapeEnd.0, shapeEnd.1)
    }

    func finishShape() {
        guard let page = session.pages[safe: gesturePage],
              let model = shapeDraft(pageId: page.id, id: Ids.next(), z: session.nextZ()) else { return }
        session.add([.vector(model)], to: page.id)
        syncUndo()
    }

    // MARK: Lasso

    func beginLasso() {
        mode = .lasso
        lasso = [(tapPageX, tapPageY)]
    }

    func finishLasso() {
        let loop = Lasso(xs: lasso.map(\.0), ys: lasso.map(\.1))
        let first = lasso.first
        lasso.removeAll()
        guard let page = session.pages[safe: gesturePage] else { return }
        let elements = session.elements(page.id)
        if !loop.isUsable {
            // Too small to be a loop: a tap. A tap picks up the thing under it: a stroke of ink by its
            // ink, a line by itself, anything else by its box. A drag draws a loop instead.
            if !gestureMoved, let first {
                let slop = Self.tapSlop * pagePerView
                if let tapped = elements.last(where: { !hiddenIds.contains($0.id) && hits($0, first.0, first.1, slop: slop) }) {
                    select(gesturePage, [tapped])
                }
            }
            return
        }
        let chosen = elements.filter { element in
            if let stroke = element.stroke { return loop.selects(stroke) }
            // A sticker, a box of words or a picture is taken when the loop goes round its middle.
            let box = element.bounds
            return loop.contains(box.centerX, box.centerY)
        }
        if chosen.isEmpty { return }
        select(gesturePage, chosen)
    }

    // MARK: Eraser

    func beginErase(_ touch: UITouch) {
        mode = .erase
        session.beginLive()
        erasePage = gesturePage
        eraseLast = (tapPageX, tapPageY)
        showCursor(down, eraser: true)
        eraseSweeps(erasePage, [Eraser.Sweep(tapPageX, tapPageY, tapPageX, tapPageY, editor.tools.eraserRadius)])
    }

    /// Erases along everything the pen reported since the last event: one pass
    /// over the page for the whole run of samples, so a stroke cut many times
    /// in one frame has its ink rebuilt once, not once a sample.
    func continueErase(_ touch: UITouch, event: UIEvent?) {
        var run: [Eraser.Sweep] = []
        var runPage = erasePage
        let samples = event?.coalescedTouches(for: touch) ?? [touch]
        let radius = editor.tools.eraserRadius
        for sample in samples {
            let point = sample.location(in: self)
            guard let page = pageIndex(at: point) else {
                erasePage = -1
                continue
            }
            if page != erasePage {
                // Crossed onto another page: erase what was gathered on the last one, and start afresh here.
                if !run.isEmpty { queueSweeps(runPage, run) }
                run.removeAll()
                erasePage = page
                eraseLast = pagePoint(point, page: page)
            }
            runPage = page
            let (x, y) = pagePoint(point, page: page)
            run.append(Eraser.Sweep(eraseLast.0, eraseLast.1, x, y, radius))
            eraseLast = (x, y)
        }
        if !run.isEmpty { queueSweeps(runPage, run) }
        showCursor(touch.location(in: self), eraser: true)
    }

    /// Gathers the eraser's sweeps until the next frame and erases them in one
    /// pass: the pen reports far more often than the screen is drawn, and each
    /// pass cuts ink and redraws the page.
    private func queueSweeps(_ pageIndex: Int, _ sweeps: [Eraser.Sweep]) {
        if sweeps.isEmpty { return }
        if pageIndex != queuedPage, !queuedSweeps.isEmpty { flushSweeps() }
        queuedPage = pageIndex
        queuedSweeps += sweeps
        if sweepLink == nil {
            let link = CADisplayLink(target: SweepTicker(self), selector: #selector(SweepTicker.tick))
            link.add(to: .main, forMode: .common)
            sweepLink = link
        }
    }

    /// Erases what was gathered now.
    func flushSweeps() {
        cancelSweepTimer()
        if queuedSweeps.isEmpty { return }
        let run = queuedSweeps
        queuedSweeps.removeAll()
        eraseSweeps(queuedPage, run)
    }

    /// Lets go of what was gathered without erasing it.
    func dropSweeps() {
        cancelSweepTimer()
        queuedSweeps.removeAll()
    }

    func cancelSweepTimer() {
        sweepLink?.invalidate()
        sweepLink = nil
    }

    /// Erases a run of sweeps from one page, as one step of the live edit the
    /// drag is: Android's `eraseSweeps`.
    func eraseSweeps(_ pageIndex: Int, _ sweeps: [Eraser.Sweep]) {
        guard let page = session.pages[safe: pageIndex], !sweeps.isEmpty else { return }
        let elements = session.elements(page.id)
        if elements.isEmpty { return }
        var area = sweeps[0].bounds
        for sweep in sweeps.dropFirst() { area = area.union(sweep.bounds) }
        var removed: [PageElement] = []
        var added: [PageElement] = []
        let whole = editor.tools.eraserMode == .stroke
        for element in elements where element.bounds.intersects(area) {
            switch element {
            // A drawn shape or line, in either mode, turns into ink where the eraser crosses its lines,
            // and that ink is cut: the eraser takes only what it touches.
            case let .vector(shape):
                if ShapeInk.hasLines(shape), sweeps.contains(where: { Sketcher.touchesLines(shape, $0.x0, $0.y0, $0.x1, $0.y1, $0.radius) }) {
                    removed.append(element)
                    added += cutShape(shape, sweeps)
                }
            // A picture is cleared where the eraser passes, in either mode; its file is never changed.
            case let .image(picture):
                if let erased = PictureEraser.erase(picture, sweeps) {
                    removed.append(element)
                    added.append(.image(erased))
                }
            // A highlight is long, so the eraser always takes only the part it passes over.
            case let .stroke(stroke):
                if whole, stroke.brush.kind != .highlighter {
                    if sweeps.contains(where: { Eraser.touches(stroke, $0) }) { removed.append(element) }
                } else if let pieces = cutAll(stroke, sweeps) {
                    removed.append(element)
                    for piece in pieces {
                        // Pieces keep the stacking position of the stroke they came from.
                        var kept = stroke
                        kept.id = Ids.next()
                        kept.points = piece
                        kept.shape = nil
                        added.append(.stroke(kept))
                    }
                }
            // The eraser passes over a sticker, words, a card and a table: they are taken off a page by selecting them.
            default:
                break
            }
        }
        if !removed.isEmpty { session.applyLive(on: page.id, removed: removed, added: added) }
    }

    /// A shape cut by the eraser: its solid fill, if it has one, kept whole
    /// beneath, then its lines as ink in its own colour and width, cut where
    /// the run crossed them. All keep the shape's place in the stack.
    private func cutShape(_ shape: VectorElement, _ sweeps: [Eraser.Sweep]) -> [PageElement] {
        let ink = ShapeInk.of(shape)
        var left: [PageElement] = []
        if var fill = ink.fill {
            fill.id = Ids.next()
            left.append(.vector(fill))
        }
        for line in ink.lines {
            let stroke = StrokeElement(id: Ids.next(), pageId: shape.pageId, z: shape.z, brush: line.brush, points: line.points, transform: shape.transform)
            guard let pieces = cutAll(stroke, sweeps) else {
                left.append(.stroke(stroke))
                continue
            }
            for piece in pieces {
                var kept = stroke
                kept.id = Ids.next()
                kept.points = piece
                left.append(.stroke(kept))
            }
        }
        return left
    }

    /// What is left of a stroke after every sweep of the run has cut it, or nil when none reached it.
    private func cutAll(_ stroke: StrokeElement, _ sweeps: [Eraser.Sweep]) -> [StrokePoints]? {
        var pieces = [stroke.points]
        var touched = false
        for sweep in sweeps {
            var next: [StrokePoints] = []
            for piece in pieces {
                var part = stroke
                part.points = piece
                if let cut = Eraser.cut(part, sweep) {
                    touched = true
                    next += cut
                } else {
                    next.append(piece)
                }
            }
            pieces = next
            if pieces.isEmpty { break }
        }
        return touched ? pieces : nil
    }
}

/// Calls the canvas once a frame while the eraser has sweeps waiting, without the display link holding the canvas.
@MainActor
final class SweepTicker: NSObject {
    private weak var canvas: EditorCanvasView?

    init(_ canvas: EditorCanvasView) {
        self.canvas = canvas
    }

    @objc func tick() {
        canvas?.flushSweeps()
    }
}
