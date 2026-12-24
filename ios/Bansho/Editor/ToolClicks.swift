#if DEBUG
import BanshoModel
import BanshoPencil
import PencilKit
import UIKit

/// The tray's tools, picked up, put down and written with for real: run the app with
/// `BANSHO_SCENE=editor-tool-clicks` and it presses them through the action a
/// screen reader uses, sends a finger, a pen and a pointer to the page through
/// the functions a touch calls, prints a line for each step and quits.
@MainActor
enum ToolClicks {
    /// A touch that says of itself what it is told to.
    private final class Touch: UITouch {
        var kind: UITouch.TouchType = .direct
        var at: CGPoint = .zero
        var when: TimeInterval = 0
        override var type: UITouch.TouchType { kind }
        override var timestamp: TimeInterval { when }
        override func location(in view: UIView?) -> CGPoint { at }
    }

    static func run(_ canvas: EditorCanvasView) async -> Never {
        try? await Task.sleep(for: .milliseconds(1200))
        let editor = canvas.editor
        let surface = canvas.surface
        let middle = CGPoint(x: canvas.bounds.midX, y: canvas.bounds.midY)
        /// Page 2 as it was made: what a tool would leave on it, or take off it.
        let before = canvas.session.elements(CanvasScenes.page).map(\.id)
        func untouched() -> Bool { canvas.session.elements(CanvasScenes.page).map(\.id) == before && canvas.selection == nil }
        /// A drag up the page of 120 points in tenths of a second, and how far the page went with it.
        func drag(_ kind: UITouch.TouchType, seconds: TimeInterval = 0.2) -> (claim: Claim, moved: CGFloat) {
            let touch = Touch()
            touch.kind = kind
            touch.at = middle
            touch.when = 1000
            let start = surface.contentOffset.y
            let claim = canvas.touchDown(touch, event: nil)
            for step in 1...10 {
                touch.at = CGPoint(x: middle.x, y: middle.y - CGFloat(step) * 12)
                touch.when = 1000 + seconds * Double(step) / 10
                canvas.touchMoved(touch, event: nil)
            }
            let moved = surface.contentOffset.y - start
            canvas.touchUp(touch, event: nil, count: 1)
            return (claim, moved)
        }
        func isWatch(_ claim: Claim) -> Bool { if case .watch = claim { true } else { false } }

        SyncClicks.check("a notebook opens with nothing in hand", editor.tools.tool == .hand && !optionsOut())
        SyncClicks.check("and one finger scrolls it at once", surface.panGestureRecognizer.minimumNumberOfTouches == 1 && !surface.drawingGestureRecognizer.isEnabled)
        // What PencilKit does now and then on its own.
        surface.panGestureRecognizer.minimumNumberOfTouches = 2
        SyncClicks.check("whatever PencilKit asks for", surface.panGestureRecognizer.minimumNumberOfTouches == 1)
        SyncClicks.check("with nothing to undo", !editor.canUndo && !editor.canRedo)
        for tool in [Tool.ballpoint, .highlighter, .eraser, .text] {
            await SyncClicks.press(tool.label)
            SyncClicks.check("\(tool.id): a touch picks it up, its options out", editor.tools.tool == tool && optionsOut())
            await SyncClicks.press(tool.label)
            SyncClicks.check("\(tool.id): another puts it down, its options away", editor.tools.tool == .hand && !optionsOut())
        }

        // Looked at a moment later, in case PencilKit puts its own number of fingers back.
        try? await Task.sleep(for: .milliseconds(300))
        SyncClicks.check("nothing in hand: PencilKit writes nothing", !surface.drawingGestureRecognizer.isEnabled)
        SyncClicks.check("one finger scrolls, as nothing draws with it", surface.panGestureRecognizer.minimumNumberOfTouches == 1 && surface.drawingPolicy == .pencilOnly)
        SyncClicks.check("a finger is left to the scroll view", isWatch(drag(.direct).claim) && canvas.surfaceMayScroll(touches: 1))
        let mouse = drag(.indirectPointer)
        // Measured from the point at which it stopped being a tap.
        SyncClicks.check("a pointer dragged moves the page with it (\(Int(mouse.moved)))", abs(mouse.moved - 120) < 1)
        SyncClicks.check("and leaves it where it was dropped", canvas.glide == nil)
        let pen = drag(.pencil)
        SyncClicks.check("a pen dragged moves the page with it (\(Int(pen.moved)))", abs(pen.moved - 120) < 1)
        let lifted = surface.contentOffset.y
        try? await Task.sleep(for: .milliseconds(1500))
        SyncClicks.check("and lets it glide on a little (\(Int(surface.contentOffset.y - lifted)))", surface.contentOffset.y > lifted + 20)
        SyncClicks.check("none of it wrote, rubbed out or selected anything", untouched())
        editor.setPageFlow(.horizontal)
        canvas.showPage(1, animated: false)
        let across = Touch()
        across.kind = .pencil
        across.at = middle
        across.when = 2000
        _ = canvas.touchDown(across, event: nil)
        for step in 1...10 {
            across.at = CGPoint(x: middle.x - CGFloat(step) * canvas.bounds.width * 0.04, y: middle.y)
            across.when = 2000 + Double(step) * 0.02
            canvas.touchMoved(across, event: nil)
        }
        canvas.touchUp(across, event: nil, count: 1)
        try? await Task.sleep(for: .milliseconds(700))
        SyncClicks.check("across, a pen turns the page (\(editor.currentPage + 1))", canvas.turnedPage == 2 && editor.currentPage == 2)
        editor.setPageFlow(.vertical)
        canvas.showPage(1, animated: false)

        await SyncClicks.press(S.toolLasso)
        SyncClicks.check("the lasso is picked up from nothing", editor.tools.tool == .lasso)
        await SyncClicks.press(S.toolLasso)
        SyncClicks.check("and put down, leaves nothing", editor.tools.tool == .hand)
        editor.setLocked(true)
        try? await Task.sleep(for: .milliseconds(300))
        SyncClicks.check("locked, one finger scrolls", surface.panGestureRecognizer.minimumNumberOfTouches == 1)
        SyncClicks.check("and a pen moves the page", abs(drag(.pencil).moved - 120) < 1)
        canvas.stopGlide()
        editor.setLocked(false)
        // The tray slides back in.
        try? await Task.sleep(for: .milliseconds(900))
        var kept = editor.tools
        kept.tool = .highlighter
        kept.highlighter.colorIndex = 4
        SettingsStore.saveTools(kept)
        kept = SettingsStore.loadTools()
        SyncClicks.check("a tool's colour is kept for the next notebook, the tool in hand is not", kept.tool == .hand && kept.highlighter.colorIndex == 4)

        await undoClicks(canvas)

        await SyncClicks.press(Tool.pen.label)
        SyncClicks.check("a pen has been used, so a finger still scrolls", surface.panGestureRecognizer.minimumNumberOfTouches == 1)
        editor.tools.fingerMode = .draw
        try? await Task.sleep(for: .milliseconds(300))
        SyncClicks.check("the pen picked up again writes", editor.tools.tool == .pen && surface.drawingGestureRecognizer.isEnabled)
        SyncClicks.check("and it takes two fingers to scroll where one writes", surface.panGestureRecognizer.minimumNumberOfTouches == 2)
        SyncClicks.finish("tool clicks")
    }

    /// Undo and redo follow every stroke at once, the first one too.
    private static func undoClicks(_ canvas: EditorCanvasView) async {
        let editor = canvas.editor
        func marks() -> Int { canvas.session.elements(CanvasScenes.page).count }
        let start = marks()
        await SyncClicks.press(Tool.highlighter.label)
        await write(canvas, line: 0)
        SyncClicks.check("the first mark of a highlighter is on the page", marks() == start + 1)
        SyncClicks.check("and can be undone at once", editor.canUndo && !editor.canRedo)
        await SyncClicks.press(S.editorUndo)
        SyncClicks.check("Undo takes it off, and there is no more to undo", marks() == start && !editor.canUndo && editor.canRedo)
        await SyncClicks.press(S.editorRedo)
        SyncClicks.check("Redo brings it back", marks() == start + 1 && editor.canUndo && !editor.canRedo)
        await write(canvas, line: 1)
        await SyncClicks.press(S.editorUndo)
        SyncClicks.check("of two marks, one undo leaves one", marks() == start + 1 && editor.canUndo && editor.canRedo)
        await SyncClicks.press(S.editorUndo)
        SyncClicks.check("and the second leaves none", marks() == start && !editor.canUndo)
        await SyncClicks.press(Tool.highlighter.label)
        SyncClicks.check("the highlighter is put down again", editor.tools.tool == .hand)
    }

    /// Puts a stroke in PencilKit's drawing, as it does itself when a pen is lifted.
    private static func write(_ canvas: EditorCanvasView, line: Int) async {
        guard case let .stroke(element) = CanvasScenes.handwriting()[line], let page = canvas.session.indexOf(CanvasScenes.page) else { return }
        let origin = canvas.surface.layout.frame(page).origin
        var stroke = PencilStrokes.stroke(from: element, randomSeed: .random(in: 0...UInt32.max))
        stroke.transform = stroke.transform.concatenating(CGAffineTransform(translationX: origin.x, y: origin.y))
        canvas.surface.drawing.strokes.append(stroke)
        // The buttons are drawn again on the next frame.
        try? await Task.sleep(for: .milliseconds(100))
    }

    /// The button at the end of the options is there only while they are.
    private static func optionsOut() -> Bool { SyncClicks.shows(S.trayToolSettings) }
}
#endif
