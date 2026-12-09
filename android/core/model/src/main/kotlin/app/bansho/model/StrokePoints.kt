package app.bansho.model

import kotlin.math.max
import kotlin.math.min

/**
 * What produced a stroke. Brushes may react differently to a stylus than to a
 * finger (pen pressure only applies to a stylus), so the tool is part of what
 * must be stored to redraw a stroke identically. [id] is the stored value.
 */
enum class InputTool(val id: Int) {
    UNKNOWN(0),
    MOUSE(1),
    TOUCH(2),
    STYLUS(3),
    ;

    companion object {
        fun fromId(id: Int): InputTool = entries.firstOrNull { it.id == id } ?: UNKNOWN
    }
}

/**
 * The raw samples of one stroke, exactly as the pen produced them.
 *
 * Bansho never stores a baked outline or mesh. Every platform regenerates the
 * visible stroke from these samples plus a [BrushSpec], which is what keeps a
 * note editable, re-renderable at any zoom, and identical across devices.
 *
 * Coordinates are in the element's own space (page points before the element
 * transform). [t] is milliseconds since the first sample and never decreases.
 * Optional channels are null when the input device did not report them.
 */
class StrokePoints(
    val x: FloatArray,
    val y: FloatArray,
    val t: IntArray,
    val pressure: FloatArray? = null,
    val tilt: FloatArray? = null,
    val orientation: FloatArray? = null,
    val tool: InputTool = InputTool.UNKNOWN,
) {
    val size: Int get() = x.size

    init {
        require(y.size == size && t.size == size) { "x, y and t must be the same length" }
        require(pressure == null || pressure.size == size) { "pressure length mismatch" }
        require(tilt == null || tilt.size == size) { "tilt length mismatch" }
        require(orientation == null || orientation.size == size) { "orientation length mismatch" }
    }

    /** The box around the sample centres. Brush width is not included. */
    val bounds: Bounds by lazy(LazyThreadSafetyMode.PUBLICATION) {
        if (size == 0) {
            Bounds.EMPTY
        } else {
            var left = x[0]
            var right = x[0]
            var top = y[0]
            var bottom = y[0]
            for (i in 1 until size) {
                left = min(left, x[i])
                right = max(right, x[i])
                top = min(top, y[i])
                bottom = max(bottom, y[i])
            }
            Bounds(left, top, right, bottom)
        }
    }

    /** Length of the polyline through the samples, in the element's own space. */
    val length: Float by lazy(LazyThreadSafetyMode.PUBLICATION) {
        var total = 0.0
        for (i in 1 until size) {
            val dx = (x[i] - x[i - 1]).toDouble()
            val dy = (y[i] - y[i - 1]).toDouble()
            total += kotlin.math.sqrt(dx * dx + dy * dy)
        }
        total.toFloat()
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is StrokePoints) return false
        return tool == other.tool &&
            x.contentEquals(other.x) &&
            y.contentEquals(other.y) &&
            t.contentEquals(other.t) &&
            pressure.contentEqualsNullable(other.pressure) &&
            tilt.contentEqualsNullable(other.tilt) &&
            orientation.contentEqualsNullable(other.orientation)
    }

    override fun hashCode(): Int {
        var result = x.contentHashCode()
        result = 31 * result + y.contentHashCode()
        result = 31 * result + t.contentHashCode()
        result = 31 * result + (pressure?.contentHashCode() ?: 0)
        result = 31 * result + (tilt?.contentHashCode() ?: 0)
        result = 31 * result + (orientation?.contentHashCode() ?: 0)
        result = 31 * result + tool.hashCode()
        return result
    }

    override fun toString(): String = "StrokePoints(size=$size)"

    private fun FloatArray?.contentEqualsNullable(other: FloatArray?): Boolean =
        if (this == null || other == null) this === other else contentEquals(other)

    /** Growable builder used while a stroke is being assembled or cut. */
    class Builder(
        private val hasPressure: Boolean,
        private val hasTilt: Boolean,
        private val hasOrientation: Boolean,
        private val tool: InputTool = InputTool.UNKNOWN,
        capacity: Int = 32,
    ) {
        private var xs = FloatArray(capacity)
        private var ys = FloatArray(capacity)
        private var ts = IntArray(capacity)
        private var ps = if (hasPressure) FloatArray(capacity) else null
        private var tilts = if (hasTilt) FloatArray(capacity) else null
        private var orients = if (hasOrientation) FloatArray(capacity) else null

        var size: Int = 0
            private set

        fun add(
            x: Float,
            y: Float,
            t: Int,
            pressure: Float = 0f,
            tilt: Float = 0f,
            orientation: Float = 0f,
        ): Builder {
            if (size == xs.size) grow()
            xs[size] = x
            ys[size] = y
            ts[size] = t
            ps?.let { it[size] = pressure }
            tilts?.let { it[size] = tilt }
            orients?.let { it[size] = orientation }
            size++
            return this
        }

        fun build(): StrokePoints = StrokePoints(
            xs.copyOf(size),
            ys.copyOf(size),
            ts.copyOf(size),
            ps?.copyOf(size),
            tilts?.copyOf(size),
            orients?.copyOf(size),
            tool,
        )

        private fun grow() {
            val capacity = max(8, xs.size * 2)
            xs = xs.copyOf(capacity)
            ys = ys.copyOf(capacity)
            ts = ts.copyOf(capacity)
            ps = ps?.copyOf(capacity)
            tilts = tilts?.copyOf(capacity)
            orients = orients?.copyOf(capacity)
        }
    }
}
