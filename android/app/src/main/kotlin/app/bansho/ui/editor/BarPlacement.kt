package app.bansho.ui.editor

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize

/**
 * Where the selection bar stands: beside the selection, never over the bars
 * at the top or the tray at the foot, and over as little of the selection as
 * can be. The spots are tried in order (above it, below it, to its right, to
 * its left, then along the top and the foot of the room there is); the first
 * that covers none of it wins, or, when every spot covers some, the one that
 * covers least. When even that covers most of the bar's own room, the
 * selection fills the screen and the bar stands at the top, where it is
 * looked for.
 *
 * @param selection the selection's box on the canvas, in pixels.
 * @param topLimit the highest the bar may stand: below the bars at the top.
 * @param bottomLimit the lowest the bar's foot may reach: above the tray.
 */
internal fun selectionBarSpot(
    selection: IntRect,
    bar: IntSize,
    canvas: IntSize,
    topLimit: Int,
    bottomLimit: Int,
    margin: Int,
): IntOffset {
    val centredX = selection.left + (selection.width - bar.width) / 2
    val rightX = selection.right + margin
    val leftX = selection.left - margin - bar.width
    val aboveY = selection.top - bar.height - margin
    val belowY = selection.bottom + margin
    val middleY = selection.top + (selection.height - bar.height) / 2
    val footY = bottomLimit - bar.height
    val spots = listOf(
        centredX to aboveY,
        centredX to belowY,
        rightX to middleY,
        leftX to middleY,
        rightX to topLimit,
        leftX to topLimit,
        rightX to footY,
        leftX to footY,
        centredX to topLimit,
        centredX to footY,
    )
    val maxX = (canvas.width - bar.width - margin).coerceAtLeast(margin)
    val maxY = footY.coerceAtLeast(topLimit)
    var best = IntOffset(centredX.coerceIn(margin, maxX), topLimit)
    var least = Long.MAX_VALUE
    for ((x, y) in spots) {
        val spot = IntOffset(x.coerceIn(margin, maxX), y.coerceIn(topLimit, maxY))
        val covered = overlap(selection, IntRect(spot.x, spot.y, spot.x + bar.width, spot.y + bar.height))
        if (covered < least) {
            least = covered
            best = spot
            if (covered == 0L) break
        }
    }
    val room = bar.width.toLong() * bar.height.toLong()
    return if (least * 2 > room) IntOffset(centredX.coerceIn(margin, maxX), topLimit) else best
}

private fun overlap(a: IntRect, b: IntRect): Long {
    val width = minOf(a.right, b.right) - maxOf(a.left, b.left)
    val height = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
    return if (width <= 0 || height <= 0) 0L else width.toLong() * height.toLong()
}
