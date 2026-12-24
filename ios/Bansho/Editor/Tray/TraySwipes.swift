#if DEBUG
import BanshoModel
import UIKit

/// The tray, touched as a finger touches it: run the app with
/// `BANSHO_SCENE=editor-tray-swipes`, and it swipes the tray from every tool in
/// it where the window is too narrow to show it whole, taps the shapes, prints
/// a line for each step and quits. The touches go in where the system's own do, so the
/// tools and the scroll view settle between them who gets each, as on a device.
@MainActor
enum TraySwipes {
    static func run(_ canvas: EditorCanvasView) async -> Never {
        try? await Task.sleep(for: .milliseconds(1200))
        let editor = canvas.editor
        guard let window = canvas.window, let shapes = SyncClicks.place(S.toolShape) else {
            SyncClicks.check("found the tray", false)
            SyncClicks.finish("tray swipes")
        }
        if let tray = scroller(window) {
            await swipes(editor, window, tray)
        } else {
            SyncClicks.check("the whole tray is in the window", window.bounds.width > TrayMetrics.bodyWidth * TrayMetrics.scale)
        }

        if let pen = SyncClicks.place(Tool.pen.label) {
            let spot = CGPoint(x: pen.midX, y: pen.midY)
            await finger(window, from: spot, to: spot)
            try? await Task.sleep(for: .milliseconds(400))
            SyncClicks.check("a tap on the pen picks it up", editor.tools.tool == .pen)
            await finger(window, from: spot, to: spot)
            try? await Task.sleep(for: .milliseconds(400))
            SyncClicks.check("and another puts it down", editor.tools.tool == .hand)
        }

        // Held down, a shape rises; it sinks when the finger moves on, and is not picked up.
        let rest = look(window, shapes)
        let circle = CGPoint(x: shapes.midX - 28 * TrayMetrics.scale, y: shapes.midY + 24 * TrayMetrics.scale)
        let held = MadeTouch(window, at: circle)
        held.send(.began, at: circle)
        try? await Task.sleep(for: .milliseconds(450))
        SyncClicks.check("a shape rises under a finger", !same(look(window, shapes), rest))
        // Straight up: a way the tray does not scroll.
        for step in 1...6 {
            held.send(.moved, at: CGPoint(x: circle.x, y: circle.y - CGFloat(step) * 10))
            try? await Task.sleep(for: .milliseconds(16))
        }
        held.send(.ended, at: CGPoint(x: circle.x, y: circle.y - 60))
        try? await Task.sleep(for: .milliseconds(450))
        SyncClicks.check("and sinks when the finger moves on", same(look(window, shapes), rest))
        SyncClicks.check("with nothing picked up", editor.tools.tool == .hand)

        // Where Android names each shape: a spot where it shows whichever of the three stands in front.
        for (x, y, kind) in [(0, -9, ShapeKind.rectangle), (-28, 24, .ellipse), (18, 15, .triangle)] as [(CGFloat, CGFloat, ShapeKind)] {
            let spot = CGPoint(x: shapes.midX + x * TrayMetrics.scale, y: shapes.midY + y * TrayMetrics.scale)
            await finger(window, from: spot, to: spot)
            try? await Task.sleep(for: .milliseconds(400))
            SyncClicks.check("a tap on the \(kind) picks it up", editor.tools.tool == .shape && editor.tools.shapeKind == kind)
            await finger(window, from: spot, to: spot)
            try? await Task.sleep(for: .milliseconds(400))
            SyncClicks.check("and another puts it down", editor.tools.tool == .hand)
        }
        SyncClicks.finish("tray swipes")
    }

    private static func swipes(_ editor: EditorModel, _ window: UIWindow, _ tray: UIScrollView) async {
        let end = tray.contentSize.width - tray.bounds.width
        let shapes = SyncClicks.place(S.toolShape) ?? .zero
        let rest = look(window, shapes)
        let names = [Tool.pen, .ballpoint, .highlighter, .eraser, .shape, .text].map(\.label)
            + [S.trayPicture, S.trayInsert, S.trayTable, S.trayStickers, S.trayArrows]
        for name in names {
            tray.contentOffset.x = 0
            try? await Task.sleep(for: .milliseconds(80))
            guard var spot = SyncClicks.place(name) else {
                SyncClicks.check("found \(name)", false)
                continue
            }
            // One further along is brought to the middle first, and swiped back if that is where the room is.
            var back = false
            if spot.midX > window.bounds.width - 60 {
                tray.contentOffset.x = min(end, spot.midX - window.bounds.midX)
                back = end - tray.contentOffset.x < 60
                try? await Task.sleep(for: .milliseconds(80))
                spot = SyncClicks.place(name) ?? spot
            }
            let from = tray.contentOffset.x
            let start = CGPoint(x: spot.midX, y: spot.midY)
            await finger(window, from: start, to: CGPoint(x: start.x + (back ? 60 : -60), y: start.y))
            let moved = tray.contentOffset.x - from
            SyncClicks.check("a swipe from \(name) scrolls the tray (\(Int(moved)))", back ? moved < -30 : moved > 30)
            SyncClicks.check("and picks nothing up", editor.tools.tool == .hand && !SyncClicks.shows(S.trayToolSettings))
            try? await Task.sleep(for: .milliseconds(500))
        }

        tray.contentOffset.x = 0
        try? await Task.sleep(for: .milliseconds(300))
        SyncClicks.check("the shapes stand as they did before the swipes", same(look(window, shapes), rest))
    }

    /// What part of the window looks like at this moment, as its colours one after another.
    private static func look(_ window: UIWindow, _ part: CGRect) -> [UInt8] {
        let image = UIGraphicsImageRenderer(size: part.size).image { _ in
            window.drawHierarchy(in: CGRect(x: -part.minX, y: -part.minY, width: window.bounds.width, height: window.bounds.height), afterScreenUpdates: false)
        }
        guard let drawn = image.cgImage else { return [] }
        var colours = [UInt8](repeating: 0, count: drawn.width * drawn.height * 4)
        CGContext(
            data: &colours, width: drawn.width, height: drawn.height, bitsPerComponent: 8, bytesPerRow: drawn.width * 4,
            space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
        )?.draw(drawn, in: CGRect(x: 0, y: 0, width: drawn.width, height: drawn.height))
        return colours
    }

    /// True if two looks are alike to the eye: the same drawing comes out a shade apart from one time to the next.
    private static func same(_ one: [UInt8], _ other: [UInt8]) -> Bool {
        !one.isEmpty && one.count == other.count && zip(one, other).allSatisfy { abs(Int($0) - Int($1)) <= 8 }
    }

    /// The scroll view the tray is in, near the foot of the window.
    private static func scroller(_ view: UIView) -> UIScrollView? {
        if let found = view as? UIScrollView, !(found is NotebookSurface), found.contentSize.width > found.bounds.width + 1 { return found }
        for sub in view.subviews.reversed() {
            if let found = scroller(sub) { return found }
        }
        return nil
    }

    /// One finger down, along a line in a sixth of a second, and up.
    private static func finger(_ window: UIWindow, from start: CGPoint, to end: CGPoint) async {
        let touch = MadeTouch(window, at: start)
        touch.send(.began, at: start)
        try? await Task.sleep(for: .milliseconds(30))
        if start != end {
            for step in 1...10 {
                let along = CGFloat(step) / 10
                touch.send(.moved, at: CGPoint(x: start.x + (end.x - start.x) * along, y: start.y + (end.y - start.y) * along))
                try? await Task.sleep(for: .milliseconds(16))
            }
        }
        touch.send(.ended, at: end)
        try? await Task.sleep(for: .milliseconds(60))
    }
}

/// A finger's touch made by hand and handed to the app as the system hands it
/// one. UIKit has no public way to do this, so it is only ever in debug builds.
@MainActor
private final class MadeTouch {
    private let touch = UITouch()
    private let event: UIEvent?

    init(_ window: UIWindow, at point: CGPoint) {
        event = UIApplication.shared.perform(NSSelectorFromString("_touchesEvent"))?.takeUnretainedValue() as? UIEvent
        call("setWindow:", window)
        call("setView:", window.hitTest(point, with: nil))
        // What SwiftUI draws is not made of views: its buttons and gestures are found and told of touches as responders.
        if let responder = Self.responder(window, at: point) { call("_setResponder:", responder) }
        typealias SetCount = @convention(c) (AnyObject, Selector, UInt) -> Void
        method("setTapCount:", as: SetCount.self)?(touch, NSSelectorFromString("setTapCount:"), 1)
        typealias SetFlag = @convention(c) (AnyObject, Selector, Bool) -> Void
        method("_setIsFirstTouchForView:", as: SetFlag.self)?(touch, NSSelectorFromString("_setIsFirstTouchForView:"), true)
        place(point, first: true)
    }

    /// The nearest thing around a point that takes touches for SwiftUI, asked for from the innermost view outwards.
    private static func responder(_ window: UIWindow, at point: CGPoint) -> UIResponder? {
        let make = NSSelectorFromString("contextWithPoint:radius:"), find = NSSelectorFromString("_hitTestWithContext:")
        guard let kind = NSClassFromString("_UIHitTestContext") as? NSObject.Type, kind.responds(to: make) else { return nil }
        typealias Make = @convention(c) (AnyObject, Selector, CGPoint, CGFloat) -> AnyObject?
        let context = unsafeBitCast(kind.method(for: make), to: Make.self)
        var view = window.hitTest(point, with: nil)
        while let now = view, now.responds(to: find) {
            if let found = now.perform(find, with: context(kind, make, window.convert(point, to: now), 0))?.takeUnretainedValue() as? UIResponder {
                return found
            }
            view = now.superview
        }
        return nil
    }

    func send(_ phase: UITouch.Phase, at point: CGPoint) {
        guard let event else { return }
        if phase != .began { place(point, first: false) }
        typealias SetPhase = @convention(c) (AnyObject, Selector, Int) -> Void
        method("setPhase:", as: SetPhase.self)?(touch, NSSelectorFromString("setPhase:"), phase.rawValue)
        typealias SetTime = @convention(c) (AnyObject, Selector, Double) -> Void
        method("setTimestamp:", as: SetTime.self)?(touch, NSSelectorFromString("setTimestamp:"), ProcessInfo.processInfo.systemUptime)
        event.perform(NSSelectorFromString("_clearTouches"))
        let add = NSSelectorFromString("_addTouch:forDelayedDelivery:")
        typealias Add = @convention(c) (AnyObject, Selector, AnyObject, Bool) -> Void
        unsafeBitCast(event.method(for: add), to: Add.self)(event, add, touch, false)
        UIApplication.shared.sendEvent(event)
    }

    private func place(_ point: CGPoint, first: Bool) {
        typealias Place = @convention(c) (AnyObject, Selector, CGPoint, Bool) -> Void
        let name = "_setLocationInWindow:resetPrevious:"
        method(name, as: Place.self)?(touch, NSSelectorFromString(name), point, first)
    }

    private func call(_ name: String, _ value: AnyObject?) {
        if touch.responds(to: NSSelectorFromString(name)) { touch.perform(NSSelectorFromString(name), with: value) }
    }

    private func method<T>(_ name: String, as type: T.Type) -> T? {
        let selector = NSSelectorFromString(name)
        return touch.responds(to: selector) ? unsafeBitCast(touch.method(for: selector), to: type) : nil
    }
}
#endif
