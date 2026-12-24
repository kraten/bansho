import BanshoModel
import UIKit

extension EditorCanvasView {
    /// Across, how much of the view's width a page must be pulled past its edge to turn.
    static let turnShare: CGFloat = 0.18
    /// Across, a flick at least this fast turns the page whatever the distance, in points a second.
    static let turnVelocity: CGFloat = 420
    /// How far back a pen's travel is looked at to tell how fast it was going, in seconds.
    static let trailSeconds: TimeInterval = 0.08
    /// Slower than this, in points a second, the page stops where the pen left it.
    static let glideVelocity: CGFloat = 60

    /// Across, the finger let go: far enough past the page's edge, or flicked
    /// that way, the page turns, the next one sliding in. Otherwise it springs
    /// back, or, zoomed in and flicked within the page, glides on inside it.
    func settleAcross(velocity: CGPoint, target: UnsafeMutablePointer<CGPoint>) {
        guard editor.pageFlow == .horizontal, !session.pages.isEmpty else { return }
        let offset = surface.contentOffset
        let held = surface.heldOffset(turnedPage, from: offset)
        // How far the view was pulled past the page's edge: positive towards the page before.
        let over = held.x - offset.x
        // Android's velocity is the finger's, points a second; the scroll view's is the content's, points a millisecond.
        let page = PageTurn.afterSwipe(
            page: turnedPage,
            pageCount: session.pages.count,
            over: Float(over),
            far: Float(bounds.width * Self.turnShare),
            slop: Float(Self.touchSlop),
            velocity: Float(-velocity.x * 1000),
            flick: Float(Self.turnVelocity)
        )
        if page != turnedPage {
            let forward = page > turnedPage
            turnedPage = page
            target.pointee = surface.pageOffset(page, forward: forward)
        } else if abs(over) > 0.5 {
            target.pointee = CGPoint(x: held.x, y: target.pointee.y)
        } else {
            target.pointee = surface.heldOffset(page, from: target.pointee)
        }
    }

    // MARK: Moving the page by a pen or a pointer

    /// The touch moves the page from here on.
    func startPan(_ touch: UITouch) {
        mode = .pan
        panTrail = [(touch.location(in: self), touch.timestamp)]
        // Whatever the page was still gliding from stops under the touch.
        surface.setContentOffset(surface.contentOffset, animated: false)
    }

    func notePan(_ touch: UITouch) {
        panTrail.append((touch.location(in: self), touch.timestamp))
        panTrail.removeAll { touch.timestamp - $0.time > Self.trailSeconds }
    }

    /// The touch that moved the page lifted. Across, the page turns or springs
    /// back; down the page, a pen let go on the move leaves it gliding, as a
    /// finger does. A pointer leaves the page where it was dropped.
    func finishPan(_ touch: UITouch) {
        notePan(touch)
        var speed = CGPoint.zero
        if touch.type != .indirectPointer, let first = panTrail.first, let end = panTrail.last, end.time - first.time > 0.01 {
            let seconds = end.time - first.time
            speed = CGPoint(x: (end.at.x - first.at.x) / seconds, y: (end.at.y - first.at.y) / seconds)
        }
        panTrail.removeAll()
        if editor.pageFlow == .horizontal {
            var target = surface.contentOffset
            // The scroll view tells its velocity as the content's, in points a millisecond.
            settleAcross(velocity: CGPoint(x: -speed.x / 1000, y: -speed.y / 1000), target: &target)
            surface.setContentOffset(target, animated: true)
        } else if hypot(speed.x, speed.y) > Self.glideVelocity {
            glide = Glide(speed) { [weak self] step in self?.pan(by: step) }
        }
    }

    func stopGlide() {
        glide?.stop()
        glide = nil
    }

    /// Scrolls to a page: down the page, its top to the top of the view; across, shown whole.
    func showPage(_ index: Int, animated: Bool = true) {
        guard session.pages.indices.contains(index) else { return }
        stopGlide()
        let forward = index >= turnedPage
        turnedPage = index
        surface.layoutIfNeeded()
        if editor.pageFlow == .horizontal, abs(surface.zoomScale - surface.fitScale) > 0.0001 {
            surface.setZoomScale(surface.fitScale, animated: false)
            surface.fitContent()
            redrawPages()
        }
        surface.scrollToPage(index, animated: animated, forward: forward)
        if !animated { viewportChanged() }
    }
}

/// Carries the page on after the pen that moved it lifts, slowing down as a
/// scroll view does behind a finger.
@MainActor
final class Glide: NSObject {
    private var speed: CGPoint
    private let move: (CGPoint) -> Void
    private var link: CADisplayLink?
    private var last: CFTimeInterval = 0

    /// `speed` is in points a second; `move` is given each frame's travel.
    init(_ speed: CGPoint, move: @escaping (CGPoint) -> Void) {
        self.speed = speed
        self.move = move
        super.init()
        let link = CADisplayLink(target: self, selector: #selector(tick(_:)))
        link.add(to: .main, forMode: .common)
        self.link = link
    }

    @objc private func tick(_ link: CADisplayLink) {
        defer { last = link.timestamp }
        guard last > 0 else { return }
        let seconds = min(link.timestamp - last, 0.05)
        move(CGPoint(x: speed.x * seconds, y: speed.y * seconds))
        let kept = pow(UIScrollView.DecelerationRate.normal.rawValue, seconds * 1000)
        speed = CGPoint(x: speed.x * kept, y: speed.y * kept)
        if hypot(speed.x, speed.y) < 12 { stop() }
    }

    /// The link holds this object, so it must be stopped to be let go.
    func stop() {
        link?.invalidate()
        link = nil
    }
}
