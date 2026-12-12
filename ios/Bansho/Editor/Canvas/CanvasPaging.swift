import BanshoModel
import UIKit

extension EditorCanvasView {
    /// Across, how much of the view's width a page must be pulled past its edge to turn.
    static let turnShare: CGFloat = 0.18
    /// Across, a flick at least this fast turns the page whatever the distance, in points a second.
    static let turnVelocity: CGFloat = 420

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

    /// Scrolls to a page: down the page, its top to the top of the view; across, shown whole.
    func showPage(_ index: Int, animated: Bool = true) {
        guard session.pages.indices.contains(index) else { return }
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
