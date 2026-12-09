package app.bansho.model.layout

/**
 * Across, which page a swipe ends on.
 *
 * @param over how far the view was pulled past the side edge of the page in
 *   view when the finger let go: below zero towards the next page, above zero
 *   towards the one before. Pixels.
 * @param far how far is far enough to turn without a flick.
 * @param slop movement smaller than this is a shaky hand, not a pull.
 * @param velocity the finger's speed across as it let go, pixels a second, below zero going left.
 * @param flick a speed at least this high turns the page from any pull past the slop.
 * @return the page to show: the one in view, or the next, or the one before.
 */
fun turnAfterSwipe(
    page: Int,
    pageCount: Int,
    over: Float,
    far: Float,
    slop: Float,
    velocity: Float,
    flick: Float,
): Int {
    val flicked = kotlin.math.abs(velocity) > flick
    return when {
        over < -slop && (over < -far || (flicked && velocity < 0f)) && page < pageCount - 1 -> page + 1
        over > slop && (over > far || (flicked && velocity > 0f)) && page > 0 -> page - 1
        else -> page
    }
}
