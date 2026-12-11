package app.bansho.model.geometry

import app.bansho.model.Affine
import app.bansho.model.Bounds
import app.bansho.model.StrokeElement
import app.bansho.model.StrokePoints
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Erasing, as geometry on stroke samples.
 *
 * The eraser is a disc dragged along a path. Between two input events it sweeps
 * a capsule: a segment with a radius. Both eraser modes are defined against
 * that capsule so they behave the same on every platform:
 *
 * - [touches] answers "did the eraser touch this stroke at all" (stroke eraser).
 * - [cut] removes only the part of the stroke under the eraser and returns what
 *   is left (precise eraser).
 */
object Eraser {

    /** One swept step of the eraser, in page coordinates. */
    data class Sweep(
        val x0: Float,
        val y0: Float,
        val x1: Float,
        val y1: Float,
        val radius: Float,
    ) {
        val bounds: Bounds
            get() = Bounds(min(x0, x1), min(y0, y1), max(x0, x1), max(y0, y1)).inflate(radius)

        /** The same sweep expressed in an element's own coordinate space. */
        internal fun toLocal(inverse: Affine): Sweep = Sweep(
            inverse.mapX(x0, y0),
            inverse.mapY(x0, y0),
            inverse.mapX(x1, y1),
            inverse.mapY(x1, y1),
            radius * inverse.scaleFactor,
        )
    }

    /** True when the sweep touches any part of the drawn stroke. */
    fun touches(element: StrokeElement, sweep: Sweep): Boolean {
        if (!element.bounds.intersects(sweep.bounds)) return false
        val local = localSweep(element, sweep) ?: return false
        return touches(element.points, element.brush.size / 2f, local)
    }

    /**
     * Removes the part of the stroke under the sweep.
     *
     * @return null when the sweep does not reach the stroke (nothing changes),
     *   otherwise the remaining pieces in drawing order. The list is empty when
     *   the whole stroke was erased.
     */
    fun cut(element: StrokeElement, sweep: Sweep): List<StrokePoints>? {
        if (!element.bounds.intersects(sweep.bounds)) return null
        val local = localSweep(element, sweep) ?: return null
        return cut(element.points, element.brush.size / 2f, local)
    }

    private fun localSweep(element: StrokeElement, sweep: Sweep): Sweep? {
        if (element.transform.isIdentity) return sweep
        val inverse = element.transform.inverse() ?: return null
        return sweep.toLocal(inverse)
    }

    internal fun touches(points: StrokePoints, halfWidth: Float, sweep: Sweep): Boolean {
        val n = points.size
        if (n == 0) return false
        val reach = sweep.radius + halfWidth
        val reachSq = reach * reach
        val x = points.x
        val y = points.y
        if (n == 1) {
            return Distance.pointToSegmentSq(x[0], y[0], sweep.x0, sweep.y0, sweep.x1, sweep.y1) <= reachSq
        }
        // The box the sweep could reach: a piece of the stroke wholly outside it is passed over
        // without measuring, so a long stroke costs only the few pieces near the eraser.
        val left = min(sweep.x0, sweep.x1) - reach
        val right = max(sweep.x0, sweep.x1) + reach
        val top = min(sweep.y0, sweep.y1) - reach
        val bottom = max(sweep.y0, sweep.y1) + reach
        for (i in 0 until n - 1) {
            if (outside(x[i], y[i], x[i + 1], y[i + 1], left, top, right, bottom)) continue
            val d = Distance.segmentToSegmentSq(
                x[i], y[i], x[i + 1], y[i + 1],
                sweep.x0, sweep.y0, sweep.x1, sweep.y1,
            )
            if (d <= reachSq) return true
        }
        return false
    }

    internal fun cut(points: StrokePoints, halfWidth: Float, sweep: Sweep): List<StrokePoints>? {
        val n = points.size
        if (n == 0) return null
        val reach = sweep.radius + halfWidth
        val reachSq = reach * reach
        val x = points.x
        val y = points.y

        if (n == 1) {
            val d = Distance.pointToSegmentSq(x[0], y[0], sweep.x0, sweep.y0, sweep.x1, sweep.y1)
            return if (d <= reachSq) emptyList() else null
        }

        // Erased spans in "stroke parameter" space, where the integer part is
        // the segment index and the fraction is the position along it. The
        // capsule is convex, so each straight segment is covered by at most one
        // span, and spans arrive already sorted.
        val erased = ArrayList<FloatArray>()
        val left = min(sweep.x0, sweep.x1) - reach
        val right = max(sweep.x0, sweep.x1) + reach
        val top = min(sweep.y0, sweep.y1) - reach
        val bottom = max(sweep.y0, sweep.y1) + reach
        for (i in 0 until n - 1) {
            // Far from the eraser, a piece needs no search at all.
            if (outside(x[i], y[i], x[i + 1], y[i + 1], left, top, right, bottom)) continue
            val span = coveredSpan(
                x[i], y[i], x[i + 1], y[i + 1], sweep, reachSq,
            ) ?: continue
            val from = i + span[0]
            val to = i + span[1]
            val last = erased.lastOrNull()
            if (last != null && from <= last[1] + JOIN_TOLERANCE) {
                last[1] = max(last[1], to)
            } else {
                erased.add(floatArrayOf(from, to))
            }
        }
        if (erased.isEmpty()) return null

        val pieces = ArrayList<StrokePoints>()
        var cursor = 0f
        val end = (n - 1).toFloat()
        for (span in erased) {
            if (span[0] - cursor > MIN_PIECE) pieces.addIfDrawable(slice(points, cursor, span[0]))
            cursor = span[1]
        }
        if (end - cursor > MIN_PIECE) pieces.addIfDrawable(slice(points, cursor, end))
        return pieces
    }

    /**
     * The part of segment AB, as a [from, to] pair in 0..1, that lies within
     * `sqrt(reachSq)` of the sweep's centre line, or null when none does.
     *
     * Squared distance to a segment is convex along a straight line, so the
     * minimum is found by ternary search and the two crossings by bisection.
     */
    private fun coveredSpan(
        ax: Float,
        ay: Float,
        bx: Float,
        by: Float,
        sweep: Sweep,
        reachSq: Float,
    ): FloatArray? {
        fun distanceAt(t: Float): Float = Distance.pointToSegmentSq(
            ax + (bx - ax) * t,
            ay + (by - ay) * t,
            sweep.x0, sweep.y0, sweep.x1, sweep.y1,
        )

        var lo = 0f
        var hi = 1f
        repeat(SEARCH_STEPS) {
            val m1 = lo + (hi - lo) / 3f
            val m2 = hi - (hi - lo) / 3f
            if (distanceAt(m1) <= distanceAt(m2)) hi = m2 else lo = m1
        }
        val nearest = (lo + hi) / 2f
        // Endpoints are checked as well: ternary search can settle just inside
        // a flat stretch and miss an endpoint that is equally close.
        val atNearest = min(distanceAt(nearest), min(distanceAt(0f), distanceAt(1f)))
        if (atNearest > reachSq) return null
        val inside = when {
            distanceAt(nearest) <= reachSq -> nearest
            distanceAt(0f) <= reachSq -> 0f
            else -> 1f
        }

        val from = if (distanceAt(0f) <= reachSq) 0f else crossing(0f, inside, ::distanceAt, reachSq)
        val to = if (distanceAt(1f) <= reachSq) 1f else crossing(1f, inside, ::distanceAt, reachSq)
        return floatArrayOf(from, to)
    }

    /** True when segment AB lies wholly to one side of the box: then it cannot come near the sweep. */
    private fun outside(ax: Float, ay: Float, bx: Float, by: Float, left: Float, top: Float, right: Float, bottom: Float): Boolean =
        (ax < left && bx < left) || (ax > right && bx > right) || (ay < top && by < top) || (ay > bottom && by > bottom)

    /** Bisects between a point outside the capsule and a point inside it. */
    private inline fun crossing(
        outside: Float,
        inside: Float,
        distanceAt: (Float) -> Float,
        reachSq: Float,
    ): Float {
        var out = outside
        var inn = inside
        repeat(SEARCH_STEPS) {
            val mid = (out + inn) / 2f
            if (distanceAt(mid) <= reachSq) inn = mid else out = mid
        }
        return inn
    }

    /** The stretch of the stroke between two parameters, with interpolated ends. */
    private fun slice(points: StrokePoints, from: Float, to: Float): StrokePoints {
        val builder = StrokePoints.Builder(
            hasPressure = points.pressure != null,
            hasTilt = points.tilt != null,
            hasOrientation = points.orientation != null,
            tool = points.tool,
        )
        val startTime = timeAt(points, from)
        addInterpolated(builder, points, from, startTime)
        val firstWhole = floor(from).toInt() + 1
        val lastWhole = ceil(to).toInt() - 1
        for (i in firstWhole..lastWhole) {
            builder.add(
                points.x[i],
                points.y[i],
                points.t[i] - startTime,
                points.pressure?.get(i) ?: 0f,
                points.tilt?.get(i) ?: 0f,
                points.orientation?.get(i) ?: 0f,
            )
        }
        addInterpolated(builder, points, to, startTime)
        return builder.build()
    }

    private fun timeAt(points: StrokePoints, u: Float): Int {
        val i = min(floor(u).toInt(), points.size - 2)
        val f = u - i
        return (points.t[i] + (points.t[i + 1] - points.t[i]) * f).toInt()
    }

    private fun addInterpolated(
        builder: StrokePoints.Builder,
        points: StrokePoints,
        u: Float,
        startTime: Int,
    ) {
        val i = min(floor(u).toInt(), points.size - 2)
        val f = u - i
        builder.add(
            lerp(points.x[i], points.x[i + 1], f),
            lerp(points.y[i], points.y[i + 1], f),
            max(0, timeAt(points, u) - startTime),
            points.pressure?.let { lerp(it[i], it[i + 1], f) } ?: 0f,
            points.tilt?.let { lerp(it[i], it[i + 1], f) } ?: 0f,
            points.orientation?.let { lerpAngle(it[i], it[i + 1], f) } ?: 0f,
        )
    }

    private fun lerp(a: Float, b: Float, f: Float): Float = a + (b - a) * f

    /** Interpolates along the shorter arc so 359 to 1 degrees does not sweep backwards. */
    private fun lerpAngle(a: Float, b: Float, f: Float): Float {
        val turn = (2 * PI).toFloat()
        var delta = (b - a) % turn
        if (delta > turn / 2f) delta -= turn
        if (delta < -turn / 2f) delta += turn
        var result = (a + delta * f) % turn
        if (result < 0f) result += turn
        return result
    }

    /** Drops leftovers too short to be seen: they would only be stray specks. */
    private fun ArrayList<StrokePoints>.addIfDrawable(piece: StrokePoints) {
        if (piece.size >= 2 && piece.length > MIN_LENGTH) add(piece)
    }

    private const val SEARCH_STEPS = 24
    private const val JOIN_TOLERANCE = 1e-4f
    private const val MIN_PIECE = 1e-3f
    private const val MIN_LENGTH = 0.05f
}
