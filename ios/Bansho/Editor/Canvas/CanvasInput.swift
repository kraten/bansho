import BanshoModel
import PencilKit
import UIKit

/// What the touch in progress is doing: Android's `InkCanvasView.Mode`.
enum CanvasMode: Equatable {
    case none
    /// A pen writes with PencilKit; the canvas only watches, to pick up what the pen rests on.
    case ink
    case erase
    case lasso
    case shape
    /// The text tool came down: a tap opens a box of words, a drag moves the page.
    case text
    case moveSelection
    case scaleSelection
    case rotateSelection
    /// A lone line's end or middle handle is dragged.
    case editPoint
    /// A web card, or the mark of something that leads somewhere, is touched: a tap follows it.
    case activate
    /// A box of words' side is dragged to set its width.
    case textWidth
    /// The canvas moves the page itself: for a pen or a pointer with nothing to
    /// draw with, and for a touch it took for something else first.
    case pan
    /// The scroll view moves the page; the canvas only watches for a tap.
    case watch
}

/// How the canvas takes a touch that has just come down.
enum Claim {
    /// The canvas's own: PencilKit and the scroll view keep off it.
    case own
    /// PencilKit and the scroll view have it; the canvas watches it, for a tap or a pen held still.
    case watch
    /// Nothing for the canvas.
    case pass
}

/// Hands the canvas every touch on the surface. A touch the canvas takes as
/// its own makes this recognizer begin, which keeps the scroll view and
/// PencilKit off it; one it only watches leaves them be.
final class CanvasTouches: UIGestureRecognizer {
    weak var canvas: EditorCanvasView?
    private(set) var tracked: UITouch?
    /// How many touches were down at once in this gesture.
    private(set) var most = 0

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
        guard let canvas else {
            state = .failed
            return
        }
        for touch in touches {
            if tracked == nil {
                tracked = touch
                most = 1
                switch canvas.touchDown(touch, event: event) {
                case .own: state = .began
                case .watch: break
                case .pass: state = .failed
                }
            } else {
                most += 1
                canvas.touchAdded(count: most)
            }
        }
    }

    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent) {
        guard let tracked, touches.contains(tracked) else { return }
        canvas?.touchMoved(tracked, event: event)
        if state == .began || state == .changed { state = .changed }
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) {
        guard let tracked, touches.contains(tracked) else { return }
        canvas?.touchUp(tracked, event: event, count: most)
        state = state == .began || state == .changed ? .ended : .failed
    }

    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) {
        guard let tracked, touches.contains(tracked) else { return }
        canvas?.touchCancelled()
        state = state == .began || state == .changed ? .cancelled : .failed
    }

    override func reset() {
        super.reset()
        tracked = nil
        most = 0
    }

    /// The canvas takes the touch it was watching: a pen held still on something picks it up.
    func own() {
        if state == .possible { state = .began }
    }

    /// The canvas lets go of the touch it had: a second finger turns it into a pinch.
    func letGo() {
        switch state {
        case .began, .changed: state = .cancelled
        case .possible: state = .failed
        default: break
        }
    }
}

extension EditorCanvasView {
    /// How far a touch may wander and still be a tap, in view points.
    static let touchSlop: CGFloat = 8
    /// A tap is shorter than this.
    static let tapSeconds: TimeInterval = 0.3
    /// How long a pen must rest on a thing to pick it up instead of writing.
    static let holdSeconds: TimeInterval = 0.45
    /// A finger stroke younger than this gives way to a second finger.
    static let fingerGrace: TimeInterval = 0.18
    /// How near a tap must land to a line to pick it up, in view points.
    static let tapSlop: Float = 10

    func setUpGestures() {
        touches.canvas = self
        touches.delegate = self
        touches.cancelsTouchesInView = false
        touches.delaysTouchesBegan = false
        touches.delaysTouchesEnded = false
        surface.addGestureRecognizer(touches)

        // Two fingers tapped: undo. Three: redo.
        for (tap, count) in [(undoTap, 2), (redoTap, 3)] {
            tap.numberOfTouchesRequired = count
            tap.allowedTouchTypes = [NSNumber(value: UITouch.TouchType.direct.rawValue)]
            tap.cancelsTouchesInView = false
            tap.delegate = self
            surface.addGestureRecognizer(tap)
        }
        undoTap.addTarget(self, action: #selector(undoTapped))
        redoTap.addTarget(self, action: #selector(redoTapped))

        hover.addTarget(self, action: #selector(hovered(_:)))
        hover.delegate = self
        surface.addGestureRecognizer(hover)
    }

    @objc private func undoTapped() {
        guard !editor.locked, typing == nil else { return }
        undo()
    }

    @objc private func redoTapped() {
        guard !editor.locked, typing == nil else { return }
        redo()
    }

    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool {
        true
    }

    // MARK: Down

    /// A touch came down on the surface: Android's `onDown`.
    func touchDown(_ touch: UITouch, event: UIEvent?) -> Claim {
        let isStylus = touch.type == .pencil
        let isMouse = touch.type == .indirectPointer
        noteInput(InputKindRecognizer.tool(for: touch.type))
        cancelSweepTimer()
        stopGlide()
        gestureIsFinger = !isStylus && !isMouse
        gestureStart = touch.timestamp
        gestureMoved = false
        down = touch.location(in: self)
        last = down
        cursor = nil
        mode = .none

        // A touch anywhere but the box being typed in ends the typing, and does nothing else.
        if typing != nil {
            commitText()
            owning = true
            return .own
        }

        // Typing is not drawing: a finger can open a box of words whatever fingers otherwise do.
        let tools = editor.tools
        let draws = !editor.locked && (isStylus || isMouse || (!editor.focused && (tools.fingerDraws || tools.tool == .text)))
        let pageIndex = pageIndex(at: down)
        tapOnPage = pageIndex != nil
        tapPage = pageIndex ?? -1
        if let pageIndex {
            (tapPageX, tapPageY) = pagePoint(down, page: pageIndex)
        }

        // A live selection gets first refusal: drag it, resize it, or dismiss it.
        dismissedSelection = false
        if let selected = selection, draws {
            let frame = selectionViewFrame(selected)
            let point = lineHandle(at: down, selected)
            let side = loneWords(selected) != nil ? SelectionChrome.onSide(frame, down.x, down.y) : 0
            if side != 0 {
                mode = .textWidth
                widthSide = side
                widthOriginal = loneWords(selected)
            } else if point >= 0 {
                mode = .editPoint
                pointIndex = point
                pointOriginal = selected.elements.first?.vector
            } else if SelectionChrome.onKnob(frame, down.x, down.y) {
                mode = .rotateSelection
                turnStart = atan2(Float(down.y) - frame.cy, Float(down.x) - frame.cx)
            } else if loneLine(selected) == nil, SelectionChrome.onHandle(frame, down.x, down.y) {
                mode = .scaleSelection
            } else if frame.contains(Float(down.x), Float(down.y)) {
                mode = .moveSelection
            }
            if mode != .none {
                owning = true
                lift(true)
                return .own
            }
            clearSelection()
            dismissedSelection = true
        }

        guard draws, tools.tool != .hand, let pageIndex else {
            // Beside the pages, locked, or nothing in hand: the touch moves the page. A finger's is the
            // scroll view's, watched for a tap; the scroll view leaves pens and pointers be, so those
            // the canvas moves the page by itself.
            if gestureIsFinger {
                mode = .watch
                return .watch
            }
            startPan(touch)
            owning = true
            return .own
        }
        gesturePage = pageIndex
        let erasing = tools.tool == .eraser
        // A web card, or the mark of something that leads somewhere, answers a tap instead of being written on.
        if !erasing, tools.tool != .lasso, let target = targetAt(pageIndex, tapPageX, tapPageY, wholeLinked: false) {
            mode = .activate
            activateTarget = target
            owning = true
            return .own
        }
        if erasing {
            owning = true
            beginErase(touch)
            return .own
        }
        if tools.tool == .lasso {
            owning = true
            beginLasso()
            return .own
        }
        if tools.tool.drawsVectors {
            owning = true
            beginShape()
            return .own
        }
        if tools.tool == .text {
            mode = .text
            textTap = (tapPageX, tapPageY)
            owning = true
            return .own
        }
        guard tools.brush() != nil else {
            mode = .watch
            return .watch
        }
        // A tap that only put a selection away leaves nothing behind it: no dot of ink.
        if dismissedSelection {
            mode = .none
            owning = true
            return .own
        }
        // The pen writes with PencilKit. Resting on a thing a moment picks the thing up instead,
        // and a quick tap still writes a dot, so a full stop inside a box stays a full stop.
        mode = .ink
        demoteUnderPen(pageIndex, tapPageX, tapPageY)
        holdTarget = objectAt(pageIndex, tapPageX, tapPageY)
        if holdTarget != nil {
            holdTimer = Timer.scheduledTimer(withTimeInterval: Self.holdSeconds, repeats: false) { [weak self] _ in
                MainActor.assumeIsolated { self?.pickUpHeld() }
            }
            return .watch
        }
        return .pass
    }

    /// Another finger came down while the first is in use: Android's `onPointerDown`.
    func touchAdded(count: Int) {
        // A second finger on a tap of the text tool, or on a card, makes it a pinch.
        if mode == .text || mode == .activate {
            abortGesture()
            touches.letGo()
            return
        }
        // A pen in use ignores every other touch. A finger that has only just started drawing gives way.
        if [.erase, .lasso, .shape].contains(mode), gestureIsFinger, CACurrentMediaTime() - gestureStart < Self.fingerGrace {
            abortGesture()
            touches.letGo()
        }
    }

    func surfaceMayScroll(touches count: Int) -> Bool {
        if !owning { return true }
        if count >= 2, gestureIsFinger, [.erase, .lasso, .shape, .text, .activate].contains(mode),
           CACurrentMediaTime() - gestureStart < Self.fingerGrace || mode == .text || mode == .activate {
            abortGesture()
            touches.letGo()
            return true
        }
        return false
    }

    // MARK: Move

    /// The touch moved: Android's `onMove`.
    func touchMoved(_ touch: UITouch, event: UIEvent?) {
        let point = touch.location(in: self)
        if !gestureMoved {
            gestureMoved = hypot(point.x - down.x, point.y - down.y) > Self.touchSlop
            if gestureMoved { cancelHold() }
        }
        switch mode {
        case .erase:
            continueErase(touch, event: event)
        case .lasso:
            let samples = event?.coalescedTouches(for: touch) ?? [touch]
            for sample in samples { lasso.append(pagePoint(sample.location(in: self), page: gesturePage)) }
            chrome.setNeedsDisplay()
        case .shape:
            shapeEnd = pagePoint(point, page: gesturePage)
            chrome.setNeedsDisplay()
        case .moveSelection:
            let zoom = surface.zoomScale
            selectionDelta = Affine.translation(Float((point.x - down.x) / zoom), Float((point.y - down.y) / zoom))
            chromeChanged()
        case .scaleSelection:
            continueScale(point)
        case .rotateSelection:
            continueTurn(point)
        case .editPoint:
            continuePoint(point)
        case .textWidth:
            continueWidth(point)
        case .activate:
            // A finger dragged from a card moves the page; a pen dragged from one does nothing.
            if gestureMoved, gestureIsFinger {
                activateTarget = nil
                startPan(touch)
                pan(by: CGPoint(x: point.x - down.x, y: point.y - down.y))
            }
        case .text:
            // The text tool opens a box on a tap. Dragged instead, it moves the page.
            if gestureMoved {
                startPan(touch)
                pan(by: CGPoint(x: point.x - down.x, y: point.y - down.y))
            }
        case .pan:
            // Held still enough to be a tap, the page keeps its place.
            if gestureMoved {
                pan(by: CGPoint(x: point.x - last.x, y: point.y - last.y))
                notePan(touch)
            }
        case .ink, .watch, .none:
            break
        }
        last = point
    }

    /// Moves the page by a touch's travel, for one the canvas took itself.
    func pan(by delta: CGPoint) {
        let inset = surface.adjustedContentInset
        let maxX = max(surface.contentSize.width + inset.right - surface.bounds.width, -inset.left)
        let maxY = max(surface.contentSize.height + inset.bottom - surface.bounds.height, -inset.top)
        surface.contentOffset = CGPoint(
            x: min(max(surface.contentOffset.x - delta.x, -inset.left), maxX),
            y: min(max(surface.contentOffset.y - delta.y, -inset.top), maxY)
        )
    }

    // MARK: Up

    /// The touch lifted: Android's `finishGesture`.
    func touchUp(_ touch: UITouch, event: UIEvent?, count: Int) {
        cancelHold()
        let quick = touch.timestamp - gestureStart < Self.tapSeconds
        // A tap that only put a selection away must leave nothing behind it: nothing rubbed out, nothing drawn.
        let onlyDismissed = dismissedSelection && !gestureMoved && quick
        switch mode {
        case .erase:
            if onlyDismissed {
                dropSweeps()
            } else {
                continueErase(touch, event: event)
                flushSweeps()
            }
            session.endLive(commit: !onlyDismissed)
            cursor = nil
        case .lasso:
            finishLasso()
        case .shape:
            // With a shape or a line in hand, a tap on a thing picks it up: a tap draws nothing.
            if !pickUpTapped(quick: quick) { finishShape() }
        case .text:
            if !gestureMoved, !onlyDismissed { openText(gesturePage, textTap.0, textTap.1) }
        case .moveSelection, .scaleSelection, .rotateSelection:
            commitSelectionTransform()
        case .editPoint:
            commitPoint()
        case .textWidth:
            commitWidth()
        case .activate:
            if !gestureMoved, !onlyDismissed, let target = activateTarget { activate(target) }
            activateTarget = nil
        case .watch:
            if count == 1, !gestureMoved, quick { tapped() }
        case .pan:
            if gestureMoved { finishPan(touch) } else if quick { tapped() }
        case .ink:
            // A pen that wrote nothing (it picked something up, or was lifted at once) puts back what it took beneath the ink.
            let page = session.pages[safe: gesturePage]?.id
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) { [weak self] in
                guard let self, !self.penDemoted.isEmpty, let page else { return }
                self.penDemoted = []
                self.covers[page] = self.computeCovers(page)
                self.redrawPage(page)
            }
        case .none:
            break
        }
        mode = .none
        owning = false
        chromeChanged()
    }

    /// A tap that did nothing else. On something that leads somewhere, the tap
    /// follows it: reading a locked notebook, links work like links.
    private func tapped() {
        if dismissedSelection { return }
        let target = tapPage >= 0 ? targetAt(tapPage, tapPageX, tapPageY, wholeLinked: true) : nil
        if let target { activate(target) } else { canvasTapped(onPage: tapOnPage) }
    }

    func touchCancelled() {
        abortGesture()
    }

    /// Stops whatever is in progress and undoes its uncommitted effects.
    func abortGesture() {
        cancelHold()
        endSnapping()
        switch mode {
        case .erase:
            dropSweeps()
            session.endLive(commit: false)
            cursor = nil
        case .lasso:
            lasso.removeAll()
        case .moveSelection, .scaleSelection, .rotateSelection:
            selectionDelta = .identity
            if selection != nil { lift(false) }
        case .editPoint:
            // Put the line back as it was.
            if let original = pointOriginal, selection != nil {
                selection?.elements = [.vector(original)]
                lift(false)
            }
            pointOriginal = nil
        case .textWidth:
            abortWidth()
        case .activate:
            activateTarget = nil
        case .ink, .shape, .text, .pan, .watch, .none:
            break
        }
        mode = .none
        owning = false
        chromeChanged()
    }

    /// A tap that did nothing on the page: beside the pages it puts every
    /// control away, and any tap brings them back. Android's `canvasTapped`.
    func canvasTapped(onPage: Bool) {
        if editor.focused {
            editor.focused = false
        } else if !onPage {
            commitText()
            clearSelection()
            editor.focused = true
        }
        toolsChanged()
    }

    /// PencilKit writes every stroke on its one layer, over everything that is
    /// not ink. Something put over the ink, under the pen as it starts to
    /// write, goes beneath the ink now, where it will be once the stroke is
    /// written over it, so the stroke shows as it is written.
    private func demoteUnderPen(_ pageIndex: Int, _ x: Float, _ y: Float) {
        guard let page = session.pages[safe: pageIndex], let over = covers[page.id], !over.isEmpty else { return }
        let reach = editor.tools.brush().map { $0.size / 2 } ?? 0
        let touched = session.elements(page.id).filter { over.contains($0.id) && $0.bounds.inflate(reach).contains(x, y) }.map(\.id)
        if touched.isEmpty { return }
        penDemoted.formUnion(touched)
        covers[page.id] = computeCovers(page.id)
        redrawPage(page.id)
    }

    // MARK: Holding the pen still

    /// The pen has been held still on a thing: the dot it was starting goes,
    /// the thing is selected, and, still held, it is carried with the pen.
    private func pickUpHeld() {
        guard let target = holdTarget else { return }
        holdTarget = nil
        holdTimer = nil
        guard mode == .ink, !gestureMoved else { return }
        // Taking the touch from PencilKit drops the stroke it was starting.
        owning = true
        select(gesturePage, [target])
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
        lift(true)
        mode = .moveSelection
        touches.own()
    }

    func cancelHold() {
        holdTimer?.invalidate()
        holdTimer = nil
        holdTarget = nil
    }

    func cancelHoldIfMoved() {
        if gestureMoved { cancelHold() }
    }

    // MARK: The ring that follows the pen

    @objc private func hovered(_ recognizer: UIHoverGestureRecognizer) {
        guard !editor.locked else { return }
        var pencil = false
        if #available(iOS 16.1, *) { pencil = recognizer.zOffset > 0 }
        switch recognizer.state {
        case .began, .changed:
            if pencil { showCursor(recognizer.location(in: self), eraser: editor.tools.tool == .eraser) }
        default:
            if mode != .erase { cursor = nil }
            chrome.setNeedsDisplay()
        }
    }

    /// Puts the ring that follows the pen at a point of the view, sized for the tool it stands for.
    func showCursor(_ point: CGPoint, eraser: Bool) {
        let zoom = surface.zoomScale
        if eraser {
            cursor = (point, CGFloat(editor.tools.eraserRadius) * zoom, true)
        } else if let brush = editor.tools.brush() {
            cursor = (point, max(1.5, CGFloat(brush.size) * zoom / 2), false)
        } else {
            cursor = nil
        }
        chrome.setNeedsDisplay()
    }
}

/// The tool a touch stands for, so a stroke is saved with the tool that drew it.
enum InputKindRecognizer {
    static func tool(for type: UITouch.TouchType) -> InputTool {
        switch type {
        case .pencil: .stylus
        case .direct: .touch
        case .indirectPointer, .indirect: .mouse
        @unknown default: .unknown
        }
    }
}
