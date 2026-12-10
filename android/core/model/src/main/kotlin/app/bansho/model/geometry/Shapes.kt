package app.bansho.model.geometry

import app.bansho.model.ShapeKind
import app.bansho.model.StrokePoints
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Geometric shapes, produced as ordinary stroke samples.
 *
 * A shape is stored and drawn as a constant-width stroke, so it erases, selects,
 * moves and syncs exactly like handwriting with no second code path.
 */
object Shapes {
    /** Distance between generated samples along the outline, in points. */
    const val SPACING = 2f

    /** Synthetic time between samples. Shapes have no real timing. */
    private const val STEP_MILLIS = 4

    /**
     * Builds [kind] from a drag that started at ([x0], [y0]) and is now at
     * ([x1], [y1]). Lines and arrows run between the two points; the other
     * shapes fill the box they span.
     */
    fun build(kind: ShapeKind, x0: Float, y0: Float, x1: Float, y1: Float): StrokePoints {
        val path = Path()
        when (kind) {
            ShapeKind.LINE -> {
                path.moveTo(x0, y0)
                path.lineTo(x1, y1)
            }
            ShapeKind.ARROW -> arrow(path, x0, y0, x1, y1)
            ShapeKind.RECTANGLE -> {
                val left = min(x0, x1)
                val right = max(x0, x1)
                val top = min(y0, y1)
                val bottom = max(y0, y1)
                path.moveTo(left, top)
                path.lineTo(right, top)
                path.lineTo(right, bottom)
                path.lineTo(left, bottom)
                path.lineTo(left, top)
            }
            ShapeKind.TRIANGLE -> {
                val left = min(x0, x1)
                val right = max(x0, x1)
                val top = min(y0, y1)
                val bottom = max(y0, y1)
                path.moveTo(left, bottom)
                path.lineTo((left + right) / 2f, top)
                path.lineTo(right, bottom)
                path.lineTo(left, bottom)
            }
            ShapeKind.ELLIPSE -> ellipse(path, x0, y0, x1, y1)
            ShapeKind.DIAMOND -> {
                val left = min(x0, x1)
                val right = max(x0, x1)
                val top = min(y0, y1)
                val bottom = max(y0, y1)
                val middleX = (left + right) / 2f
                val middleY = (top + bottom) / 2f
                path.moveTo(middleX, top)
                path.lineTo(right, middleY)
                path.lineTo(middleX, bottom)
                path.lineTo(left, middleY)
                path.lineTo(middleX, top)
            }
        }
        return path.build()
    }

    private fun arrow(path: Path, x0: Float, y0: Float, x1: Float, y1: Float) {
        path.moveTo(x0, y0)
        path.lineTo(x1, y1)
        val length = sqrt((x1 - x0) * (x1 - x0) + (y1 - y0) * (y1 - y0))
        if (length < 1f) return
        val head = (length * 0.28f).coerceIn(6f, 22f)
        val angle = atan2(y1 - y0, x1 - x0)
        val spread = (PI / 7).toFloat()
        // One continuous line: out to each barb and back to the tip.
        path.lineTo(x1 - head * cos(angle - spread), y1 - head * sin(angle - spread))
        path.lineTo(x1, y1)
        path.lineTo(x1 - head * cos(angle + spread), y1 - head * sin(angle + spread))
    }

    private fun ellipse(path: Path, x0: Float, y0: Float, x1: Float, y1: Float) {
        val cx = (x0 + x1) / 2f
        val cy = (y0 + y1) / 2f
        val rx = abs(x1 - x0) / 2f
        val ry = abs(y1 - y0) / 2f
        // Ramanujan's approximation of the perimeter, to pick a step count
        // that keeps chords near SPACING.
        val perimeter = (PI * (3 * (rx + ry) - sqrt((3 * rx + ry) * (rx + 3 * ry)))).toFloat()
        val steps = max(16, ceil(perimeter / SPACING).toInt())
        for (i in 0..steps) {
            val a = (2 * PI * i / steps).toFloat()
            val px = cx + rx * cos(a)
            val py = cy + ry * sin(a)
            if (i == 0) path.moveTo(px, py) else path.vertexTo(px, py)
        }
    }

    /** Collects outline vertices and resamples straight runs at [SPACING]. */
    private class Path {
        private val builder = StrokePoints.Builder(
            hasPressure = false,
            hasTilt = false,
            hasOrientation = false,
            capacity = 64,
        )
        private var lastX = 0f
        private var lastY = 0f

        fun moveTo(x: Float, y: Float) {
            add(x, y)
        }

        /** A straight edge, subdivided so the stroke renderer has even input. */
        fun lineTo(x: Float, y: Float) {
            val dx = x - lastX
            val dy = y - lastY
            val length = sqrt(dx * dx + dy * dy)
            val steps = max(1, ceil(length / SPACING).toInt())
            val fromX = lastX
            val fromY = lastY
            for (i in 1..steps) {
                val f = i.toFloat() / steps
                add(fromX + dx * f, fromY + dy * f)
            }
        }

        /** A vertex that is already finely spaced (curves). */
        fun vertexTo(x: Float, y: Float) {
            add(x, y)
        }

        fun build(): StrokePoints = builder.build()

        private fun add(x: Float, y: Float) {
            builder.add(x, y, builder.size * STEP_MILLIS)
            lastX = x
            lastY = y
        }
    }
}
