package app.bansho.model.geometry

import app.bansho.model.Bounds
import app.bansho.model.StrokeElement
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Freehand selection. The lasso is a closed polygon in page coordinates; an
 * element is selected when most of its ink lies inside.
 */
class Lasso(private val xs: FloatArray, private val ys: FloatArray) {

    init {
        require(xs.size == ys.size) { "lasso x and y must be the same length" }
    }

    val pointCount: Int get() = xs.size

    val bounds: Bounds = run {
        if (xs.isEmpty()) {
            Bounds.EMPTY
        } else {
            var left = xs[0]
            var right = xs[0]
            var top = ys[0]
            var bottom = ys[0]
            for (i in 1 until xs.size) {
                left = min(left, xs[i])
                right = max(right, xs[i])
                top = min(top, ys[i])
                bottom = max(bottom, ys[i])
            }
            Bounds(left, top, right, bottom)
        }
    }

    /** True when the loop is big enough to mean something (not a stray tap). */
    val isUsable: Boolean
        get() = xs.size >= 3 && max(bounds.width, bounds.height) >= MIN_EXTENT

    /** Even-odd test: is the page point inside the closed loop? */
    fun contains(x: Float, y: Float): Boolean {
        if (!bounds.contains(x, y)) return false
        var inside = false
        var j = xs.size - 1
        for (i in xs.indices) {
            val yi = ys[i]
            val yj = ys[j]
            if ((yi > y) != (yj > y)) {
                val crossX = xs[j] + (y - yj) / (yi - yj) * (xs[i] - xs[j])
                if (x < crossX) inside = !inside
            }
            j = i
        }
        return inside
    }

    /**
     * The share of the stroke's length that lies inside the loop, 0 to 1.
     * Length is used instead of a sample count so a slowly drawn section, which
     * has many more samples, does not outvote the rest of the stroke.
     */
    fun coverage(element: StrokeElement): Float {
        if (!element.bounds.intersects(bounds)) return 0f
        val points = element.points
        val n = points.size
        if (n == 0) return 0f
        val transform = element.transform
        val x = points.x
        val y = points.y
        if (n == 1) {
            return if (contains(transform.mapX(x[0], y[0]), transform.mapY(x[0], y[0]))) 1f else 0f
        }
        var total = 0f
        var inside = 0f
        var px = transform.mapX(x[0], y[0])
        var py = transform.mapY(x[0], y[0])
        for (i in 1 until n) {
            val qx = transform.mapX(x[i], y[i])
            val qy = transform.mapY(x[i], y[i])
            val dx = qx - px
            val dy = qy - py
            val length = sqrt(dx * dx + dy * dy)
            total += length
            if (contains((px + qx) / 2f, (py + qy) / 2f)) inside += length
            px = qx
            py = qy
        }
        if (total <= 0f) return if (contains(px, py)) 1f else 0f
        return inside / total
    }

    fun selects(element: StrokeElement, threshold: Float = DEFAULT_THRESHOLD): Boolean =
        coverage(element) >= threshold

    companion object {
        /** An element is selected when at least this share of it is enclosed. */
        const val DEFAULT_THRESHOLD = 0.6f
        private const val MIN_EXTENT = 4f
    }
}
