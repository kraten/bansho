package app.bansho.model.geometry

import app.bansho.model.Bounds
import kotlin.math.abs

/**
 * Sizes and lines worth settling on while something is resized: the page's
 * edges and margins, the edges of the other things on it, and their sizes.
 * Near enough to one, a resize lands on it exactly; a guide shows which.
 */
object Snaps {
    /** The margin a page is given for snapping, in page points: half an inch. */
    const val MARGIN = 36f

    /**
     * What a resize can settle on: upright lines across ([xs]) and down
     * ([ys]), and the boxes of the other things, whose widths and heights
     * can be matched.
     */
    class Targets(val xs: FloatArray, val ys: FloatArray, val others: List<Bounds>)

    /**
     * Where a resize settled. [guideX] and [guideY] are the lines it landed
     * on, [sameAs] the thing whose width or height it took; all null when it
     * landed on nothing.
     */
    data class Settled(val value: Float, val guideX: Float? = null, val guideY: Float? = null, val sameAs: Bounds? = null)

    /** The page's edges and margins, and the edges and sizes of [others]. */
    fun targets(pageWidth: Float, pageHeight: Float, others: List<Bounds>): Targets {
        val xs = ArrayList<Float>()
        val ys = ArrayList<Float>()
        xs += listOf(0f, MARGIN, pageWidth - MARGIN, pageWidth)
        ys += listOf(0f, MARGIN, pageHeight - MARGIN, pageHeight)
        for (box in others) {
            xs += box.left
            xs += box.right
            ys += box.top
            ys += box.bottom
        }
        return Targets(xs.toFloatArray(), ys.toFloatArray(), others)
    }

    /**
     * An even enlargement by [factor] about the corner ([anchorX], [anchorY])
     * of [content], settled: its far side on a line, its far edge on a line,
     * or its width or height on another thing's, whichever is nearest within
     * [reach] page points. Returns the factor to use.
     */
    fun scale(anchorX: Float, anchorY: Float, content: Bounds, factor: Float, targets: Targets, reach: Float): Settled {
        val toRight = content.right - anchorX
        val toBottom = content.bottom - anchorY
        var best = Settled(factor)
        var nearest = reach
        if (toRight > 0f) {
            val right = anchorX + toRight * factor
            for (x in targets.xs) {
                val off = abs(right - x)
                if (off < nearest && x > anchorX) {
                    nearest = off
                    best = Settled((x - anchorX) / toRight, guideX = x)
                }
            }
        }
        if (toBottom > 0f) {
            val bottom = anchorY + toBottom * factor
            for (y in targets.ys) {
                val off = abs(bottom - y)
                if (off < nearest && y > anchorY) {
                    nearest = off
                    best = Settled((y - anchorY) / toBottom, guideY = y)
                }
            }
        }
        if (content.width > 0f && content.height > 0f) {
            for (other in targets.others) {
                val wide = abs(content.width * factor - other.width)
                if (wide < nearest) {
                    nearest = wide
                    best = Settled(other.width / content.width, sameAs = other)
                }
                val tall = abs(content.height * factor - other.height)
                if (tall < nearest) {
                    nearest = tall
                    best = Settled(other.height / content.height, sameAs = other)
                }
            }
        }
        return best
    }

    /**
     * An edge dragged to [edge] across the page, settled on the nearest line
     * within [reach]. Returns where the edge goes.
     */
    fun edge(edge: Float, targets: Targets, reach: Float): Settled {
        var best = Settled(edge)
        var nearest = reach
        for (x in targets.xs) {
            val off = abs(edge - x)
            if (off < nearest) {
                nearest = off
                best = Settled(x, guideX = x)
            }
        }
        return best
    }

    /**
     * A width, from a fixed left edge [left], settled on a line for its
     * right edge or on another thing's width, whichever is nearest within [reach].
     */
    fun width(left: Float, width: Float, targets: Targets, reach: Float): Settled {
        var best = Settled(width)
        var nearest = reach
        for (x in targets.xs) {
            val off = abs(left + width - x)
            if (off < nearest && x > left) {
                nearest = off
                best = Settled(x - left, guideX = x)
            }
        }
        for (other in targets.others) {
            val off = abs(width - other.width)
            if (off < nearest) {
                nearest = off
                best = Settled(other.width, sameAs = other)
            }
        }
        return best
    }

    /** A letter size settled on the nearest of [sizes] within [share] of it, or left as it is. */
    fun letterSize(size: Float, sizes: List<Float>, share: Float): Float {
        val nearest = sizes.minByOrNull { abs(it - size) } ?: return size
        return if (abs(nearest - size) <= nearest * share) nearest else size
    }
}
