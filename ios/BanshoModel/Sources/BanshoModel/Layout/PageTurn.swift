/// Across, which page a swipe ends on. Android's top-level `turnAfterSwipe`.
public enum PageTurn {
    /// - Parameters:
    ///   - over: how far the view was pulled past the side edge of the page in
    ///     view when the finger let go: below zero towards the next page, above
    ///     zero towards the one before. Screen points.
    ///   - far: how far is far enough to turn without a flick.
    ///   - slop: movement smaller than this is a shaky hand, not a pull.
    ///   - velocity: the finger's speed across as it let go, points a second, below zero going left.
    ///   - flick: a speed at least this high turns the page from any pull past the slop.
    /// - Returns: the page to show: the one in view, or the next, or the one before.
    public static func afterSwipe(page: Int, pageCount: Int, over: Float, far: Float, slop: Float, velocity: Float, flick: Float) -> Int {
        let flicked = abs(velocity) > flick
        if over < -slop && (over < -far || (flicked && velocity < 0)) && page < pageCount - 1 { return page + 1 }
        if over > slop && (over > far || (flicked && velocity > 0)) && page > 0 { return page - 1 }
        return page
    }
}
