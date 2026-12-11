package app.bansho.model.geometry

import app.bansho.model.BrushKind
import app.bansho.model.BrushSpec
import app.bansho.model.StrokePoints
import app.bansho.model.StrokeStyle
import app.bansho.model.VectorElement
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max

/**
 * A shape or a line turned into ink, for the precise eraser to cut part of
 * it: every line of its hand-drawn sketch, its hachure and its arrowheads,
 * each a run of samples in the shape's own space with the even-width brush it
 * is drawn in. A dashed or dotted outline comes apart into its dashes and
 * dots. A solid fill is not a line and cannot be cut, so it is handed back as
 * a shape of its own, the same shape with no outline.
 */
object ShapeInk {
    /** One run of ink and the brush it is drawn with. */
    class Line(val brush: BrushSpec, val points: StrokePoints)

    /** The ink a shape becomes, and the fill it leaves behind, if any. */
    class Result(val lines: List<Line>, val fill: VectorElement?)

    /** Samples are laid at most this far apart along a curve, in page points. */
    private const val CURVE_STEP = 3f

    /** Time between made-up samples. Ink needs one; nothing reads it here. */
    private const val SAMPLE_MILLIS = 8

    /** Whether the shape shows any line at all for the eraser to cut. */
    fun hasLines(element: VectorElement): Boolean = element.style.strokeColor ushr 24 != 0 ||
        (element.style.hasFill && element.style.fillStyle != app.bansho.model.FillStyle.SOLID)

    fun of(element: VectorElement): Result {
        val style = element.style
        val sketch = Sketcher.sketch(element)
        val lines = ArrayList<Line>()
        val outlineColour = faded(style.strokeColor, style.opacity)
        if (outlineColour ushr 24 != 0) {
            // As the painter draws it: a dashed or dotted line a hair wider than a solid one.
            val width = if (style.strokeStyle == StrokeStyle.SOLID) style.strokeWidth else style.strokeWidth + 0.5f
            val outline = brush(outlineColour, width)
            for (run in runs(sketch.outline)) {
                for (piece in dashed(run, style.strokeStyle, width)) lines += Line(outline, samples(piece))
            }
            val heads = brush(outlineColour, style.strokeWidth)
            sketch.heads?.let { path -> for (run in runs(path)) lines += Line(heads, samples(run)) }
            sketch.solidHeads?.let { path -> for (run in runs(path)) lines += Line(heads, samples(run)) }
        }
        sketch.hatches?.let { path ->
            val hatch = brush(faded(style.fillColor, style.opacity), sketch.hatchWidth)
            for (run in runs(path)) lines += Line(hatch, samples(run))
        }
        val fill = if (sketch.fill != null) element.copy(style = style.copy(strokeColor = 0)) else null
        return Result(lines, fill)
    }

    private fun brush(colour: Int, width: Float) = BrushSpec(BrushKind.BALLPOINT, colour, max(width, BrushSpec.MIN_SIZE))

    /** [argb] with its alpha scaled by an opacity of 0 to 100. */
    private fun faded(argb: Int, opacity: Int): Int {
        val alpha = ((argb ushr 24) * opacity.coerceIn(0, 100) + 50) / 100
        return (alpha shl 24) or (argb and 0x00FFFFFF)
    }

    /** The path as runs of points, a new run at each move, curves laid out in short straight steps. */
    internal fun runs(path: SketchPath): List<FloatArray> {
        val runs = ArrayList<FloatArray>()
        var run = ArrayList<Float>()
        var startX = 0f
        var startY = 0f
        var lastX = 0f
        var lastY = 0f
        fun finish() {
            if (run.size >= 2) runs += run.toFloatArray()
            run = ArrayList()
        }
        fun add(x: Float, y: Float) {
            run += x
            run += y
            lastX = x
            lastY = y
        }
        path.forEach(
            move = { x, y ->
                finish()
                startX = x
                startY = y
                add(x, y)
            },
            line = { x, y -> add(x, y) },
            cubic = { x1, y1, x2, y2, x, y ->
                val x0 = lastX
                val y0 = lastY
                val reach = hypot(x1 - x0, y1 - y0) + hypot(x2 - x1, y2 - y1) + hypot(x - x2, y - y2)
                val steps = max(4, ceil(reach / CURVE_STEP).toInt())
                for (i in 1..steps) {
                    val t = i / steps.toFloat()
                    val u = 1f - t
                    val a = u * u * u
                    val b = 3f * u * u * t
                    val c = 3f * u * t * t
                    val d = t * t * t
                    add(a * x0 + b * x1 + c * x2 + d * x, a * y0 + b * y1 + c * y2 + d * y)
                }
            },
            close = { add(startX, startY) },
        )
        finish()
        return runs
    }

    /** A run broken into the dashes or dots of [style], as the painter would draw it; whole when solid. */
    internal fun dashed(run: FloatArray, style: StrokeStyle, width: Float): List<FloatArray> {
        if (style == StrokeStyle.SOLID) return listOf(run)
        val dash = if (style == StrokeStyle.DASHED) 8f else 0f
        val gap = if (style == StrokeStyle.DASHED) 8f + width else 5f + width * 1.5f
        val pieces = ArrayList<FloatArray>()
        var piece = ArrayList<Float>()
        var drawing = true
        var left = dash
        for (i in 0 until run.size / 2 - 1) {
            var ax = run[i * 2]
            var ay = run[i * 2 + 1]
            val bx = run[i * 2 + 2]
            val by = run[i * 2 + 3]
            var length = hypot(bx - ax, by - ay)
            if (drawing && piece.isEmpty()) {
                piece += ax
                piece += ay
            }
            while (length > 0f) {
                val step = minOf(left, length)
                val f = if (length == 0f) 0f else step / length
                val nx = ax + (bx - ax) * f
                val ny = ay + (by - ay) * f
                if (drawing) {
                    piece += nx
                    piece += ny
                }
                left -= step
                length -= step
                ax = nx
                ay = ny
                if (left <= 0f) {
                    if (drawing) {
                        pieces += piece.toFloatArray()
                        piece = ArrayList()
                    } else {
                        piece += ax
                        piece += ay
                    }
                    drawing = !drawing
                    left = if (drawing) dash else gap
                }
            }
        }
        if (drawing && piece.size >= 2) pieces += piece.toFloatArray()
        return pieces
    }

    private fun samples(run: FloatArray): StrokePoints {
        val count = run.size / 2
        return StrokePoints(
            x = FloatArray(count) { run[it * 2] },
            y = FloatArray(count) { run[it * 2 + 1] },
            t = IntArray(count) { it * SAMPLE_MILLIS },
        )
    }
}
