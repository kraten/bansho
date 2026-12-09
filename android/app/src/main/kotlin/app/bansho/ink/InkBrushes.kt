package app.bansho.ink

import androidx.ink.brush.Brush
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.InputToolType
import androidx.ink.brush.SelfOverlap
import androidx.ink.brush.StockBrushes
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import androidx.ink.strokes.StrokeInputBatch
import app.bansho.model.BrushKind
import app.bansho.model.BrushSpec
import app.bansho.model.InputTool
import app.bansho.model.StrokePoints
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The bridge between Bansho's stored strokes and the ink engine.
 *
 * A stroke on screen is always generated from the same three things: the stored
 * samples, the stored [BrushSpec], and the constants in this file. Nothing about
 * the device, the zoom level or the moment of writing leaks in, which is what
 * makes a note look the same after a reload and on another device.
 */
internal object InkBrushes {

    /**
     * Geometric tolerance of generated strokes, in page points. About a tenth
     * of a pixel when a page fills a tablet's width.
     */
    const val EPSILON = 0.02f

    /**
     * Physical length of one stroke unit. A page point is 1/72 inch by
     * definition, and pinning it here (instead of letting the engine measure
     * the screen) keeps speed-sensitive brushes independent of zoom.
     */
    const val UNIT_LENGTH_CM = 2.54f / 72f

    /** How strongly a highlighter covers what is underneath. */
    const val HIGHLIGHT_ALPHA = 0.38f

    private val pen: BrushFamily by lazy { StockBrushes.pressurePen() }
    private val ballpoint: BrushFamily by lazy { StockBrushes.marker() }
    private val highlighter: BrushFamily by lazy { StockBrushes.highlighter(SelfOverlap.DISCARD) }

    private fun family(kind: BrushKind): BrushFamily = when (kind) {
        BrushKind.PEN -> pen
        BrushKind.BALLPOINT -> ballpoint
        BrushKind.HIGHLIGHTER -> highlighter
    }

    fun brush(spec: BrushSpec, colorArgb: Int = spec.colorArgb): Brush =
        Brush.createWithColorIntArgb(family(spec.kind), colorArgb, max(spec.size, EPSILON), EPSILON)

    /** The colour a stroke has while it is still being drawn. */
    fun wetColor(spec: BrushSpec): Int =
        if (spec.kind == BrushKind.HIGHLIGHTER) translucent(spec.colorArgb) else spec.colorArgb

    /**
     * The colour a finished stroke is painted with.
     *
     * On light paper a highlighter is painted opaque and multiplied into the
     * page, so text underneath stays fully dark. The opaque colour is chosen so
     * that on white paper it matches the translucent wet stroke exactly and the
     * stroke does not shift when the pen lifts. On dark paper multiplying would
     * make it vanish, so it stays translucent.
     */
    fun dryColor(spec: BrushSpec, darkPaper: Boolean): Int = when {
        spec.kind != BrushKind.HIGHLIGHTER -> spec.colorArgb
        darkPaper -> translucent(spec.colorArgb)
        else -> overWhite(spec.colorArgb)
    }

    private fun translucent(argb: Int): Int =
        ((HIGHLIGHT_ALPHA * 255).roundToInt() shl 24) or (argb and 0x00FFFFFF)

    /** [argb] at [HIGHLIGHT_ALPHA] composited over white, as an opaque colour. */
    private fun overWhite(argb: Int): Int {
        fun channel(shift: Int): Int {
            val c = (argb shr shift) and 0xFF
            return (c * HIGHLIGHT_ALPHA + 255 * (1 - HIGHLIGHT_ALPHA)).roundToInt().coerceIn(0, 255)
        }
        return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
    }

    /** Builds the engine's stroke from stored data, or null when nothing is drawable. */
    fun stroke(spec: BrushSpec, points: StrokePoints): Stroke? {
        val inputs = inputs(points)
        if (inputs.isEmpty()) return null
        return Stroke(brush(spec), inputs)
    }

    fun toolType(tool: InputTool): InputToolType = when (tool) {
        InputTool.MOUSE -> InputToolType.MOUSE
        InputTool.TOUCH -> InputToolType.TOUCH
        InputTool.STYLUS -> InputToolType.STYLUS
        InputTool.UNKNOWN -> InputToolType.UNKNOWN
    }

    fun tool(type: InputToolType): InputTool = when (type) {
        InputToolType.MOUSE -> InputTool.MOUSE
        InputToolType.TOUCH -> InputTool.TOUCH
        InputToolType.STYLUS -> InputTool.STYLUS
        else -> InputTool.UNKNOWN
    }

    /**
     * Converts stored samples into engine inputs.
     *
     * The engine rejects a batch that repeats a position at the same instant or
     * holds an out-of-range value. Stored data is quantised, so two distinct
     * samples can collapse into one; such samples are dropped here instead of
     * letting one bad point throw the whole stroke away.
     */
    fun inputs(points: StrokePoints): MutableStrokeInputBatch {
        val batch = MutableStrokeInputBatch()
        val type = toolType(points.tool)
        val pressure = points.pressure
        val tilt = points.tilt
        val orientation = points.orientation
        var lastX = Float.NaN
        var lastY = Float.NaN
        var lastT = -1L
        for (i in 0 until points.size) {
            val x = points.x[i]
            val y = points.y[i]
            if (!x.isFinite() || !y.isFinite()) continue
            val t = max(points.t[i].toLong(), max(lastT, 0L))
            if (x == lastX && y == lastY && t == lastT) continue
            try {
                batch.add(
                    type = type,
                    x = x,
                    y = y,
                    elapsedTimeMillis = t,
                    strokeUnitLengthCm = UNIT_LENGTH_CM,
                    pressure = pressure?.get(i)?.finiteOr(0.5f)?.coerceIn(0f, 1f) ?: StrokeInput.NO_PRESSURE,
                    tiltRadians = tilt?.get(i)?.finiteOr(0f)?.coerceIn(0f, HALF_PI) ?: StrokeInput.NO_TILT,
                    orientationRadians = orientation?.get(i)?.finiteOr(0f)?.let(::wrapAngle)
                        ?: StrokeInput.NO_ORIENTATION,
                )
            } catch (rejected: IllegalArgumentException) {
                continue
            }
            lastX = x
            lastY = y
            lastT = t
        }
        return batch
    }

    /** Reads the samples back out of a finished engine stroke. */
    fun points(inputs: StrokeInputBatch): StrokePoints {
        val n = inputs.size
        val x = FloatArray(n)
        val y = FloatArray(n)
        val t = IntArray(n)
        val pressure = if (inputs.hasPressure()) FloatArray(n) else null
        val tilt = if (inputs.hasTilt()) FloatArray(n) else null
        val orientation = if (inputs.hasOrientation()) FloatArray(n) else null
        val scratch = StrokeInput()
        for (i in 0 until n) {
            inputs.populate(i, scratch)
            x[i] = scratch.x
            y[i] = scratch.y
            t[i] = scratch.elapsedTimeMillis.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            pressure?.set(i, scratch.pressure)
            tilt?.set(i, scratch.tiltRadians)
            orientation?.set(i, scratch.orientationRadians)
        }
        return StrokePoints(x, y, t, pressure, tilt, orientation, tool(inputs.getToolType()))
    }

    private const val HALF_PI = (PI / 2).toFloat()
    private const val TWO_PI = (2 * PI).toFloat()

    /** Largest float below 2 pi: the engine's orientation range excludes 2 pi itself. */
    private val BELOW_TWO_PI = Math.nextDown(TWO_PI)

    private fun wrapAngle(radians: Float): Float {
        var a = radians % TWO_PI
        if (a < 0f) a += TWO_PI
        return a.coerceIn(0f, BELOW_TWO_PI)
    }

    private fun Float.finiteOr(fallback: Float): Float = if (isFinite()) this else fallback
}
