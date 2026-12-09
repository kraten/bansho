package app.bansho.model.geometry

import kotlin.math.max
import kotlin.math.min

/** Distance helpers shared by erasing and selection. All values are squared. */
internal object Distance {

    fun pointToSegmentSq(
        px: Float,
        py: Float,
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float,
    ): Float {
        val abx = bx - ax
        val aby = by - ay
        val lengthSq = abx * abx + aby * aby
        if (lengthSq <= 0f) {
            val dx = px - ax
            val dy = py - ay
            return dx * dx + dy * dy
        }
        val t = (((px - ax) * abx + (py - ay) * aby) / lengthSq).coerceIn(0f, 1f)
        val dx = px - (ax + t * abx)
        val dy = py - (ay + t * aby)
        return dx * dx + dy * dy
    }

    fun segmentToSegmentSq(
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float,
        cx: Float,
        cy: Float,
        dx: Float,
        dy: Float,
    ): Float {
        if (segmentsCross(ax, ay, bx, by, cx, cy, dx, dy)) return 0f
        return min(
            min(pointToSegmentSq(ax, ay, cx, cy, dx, dy), pointToSegmentSq(bx, by, cx, cy, dx, dy)),
            min(pointToSegmentSq(cx, cy, ax, ay, bx, by), pointToSegmentSq(dx, dy, ax, ay, bx, by)),
        )
    }

    /** True when the two segments share at least one point. */
    fun segmentsCross(
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float,
        cx: Float,
        cy: Float,
        dx: Float,
        dy: Float,
    ): Boolean {
        val d1 = cross(cx, cy, dx, dy, ax, ay)
        val d2 = cross(cx, cy, dx, dy, bx, by)
        val d3 = cross(ax, ay, bx, by, cx, cy)
        val d4 = cross(ax, ay, bx, by, dx, dy)
        if (((d1 > 0f && d2 < 0f) || (d1 < 0f && d2 > 0f)) &&
            ((d3 > 0f && d4 < 0f) || (d3 < 0f && d4 > 0f))
        ) {
            return true
        }
        if (d1 == 0f && onSegment(cx, cy, dx, dy, ax, ay)) return true
        if (d2 == 0f && onSegment(cx, cy, dx, dy, bx, by)) return true
        if (d3 == 0f && onSegment(ax, ay, bx, by, cx, cy)) return true
        if (d4 == 0f && onSegment(ax, ay, bx, by, dx, dy)) return true
        return false
    }

    /** Twice the signed area of triangle (o, a, p). */
    private fun cross(ox: Float, oy: Float, ax: Float, ay: Float, px: Float, py: Float): Float =
        (ax - ox) * (py - oy) - (ay - oy) * (px - ox)

    /** For a point already known to be collinear with the segment. */
    private fun onSegment(ax: Float, ay: Float, bx: Float, by: Float, px: Float, py: Float): Boolean =
        px >= min(ax, bx) && px <= max(ax, bx) && py >= min(ay, by) && py <= max(ay, by)
}
