package app.bansho.ink

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import app.bansho.model.Affine
import app.bansho.model.StrokeStyle
import app.bansho.model.VectorElement
import app.bansho.model.geometry.Sketch
import app.bansho.model.geometry.SketchPath
import app.bansho.model.geometry.Sketcher
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * A shape or a line on a page, with its hand-drawn outline worked out once
 * and kept as platform paths.
 */
internal class VectorItem(override val model: VectorElement) : PageItem() {
    override val matrix: Matrix? = model.transform.toMatrixOrNull()

    private val sketch: Sketch by lazy(LazyThreadSafetyMode.PUBLICATION) { Sketcher.sketch(model) }
    val fill: Path? by lazy(LazyThreadSafetyMode.PUBLICATION) { sketch.fill?.toPath() }
    val hatches: Path? by lazy(LazyThreadSafetyMode.PUBLICATION) { sketch.hatches?.toPath() }
    val outline: Path by lazy(LazyThreadSafetyMode.PUBLICATION) { sketch.outline.toPath() }
    val heads: Path? by lazy(LazyThreadSafetyMode.PUBLICATION) { sketch.heads?.toPath() }
    val solidHeads: Path? by lazy(LazyThreadSafetyMode.PUBLICATION) { sketch.solidHeads?.toPath() }
    val hatchWidth: Float get() = sketch.hatchWidth

    /**
     * The same shape moved, turned or enlarged. An enlargement is taken into
     * the box or the points, never left in the transform, so the outline
     * keeps its width and an arrowhead its size however far it is stretched.
     */
    override fun withTransform(transform: Affine): VectorItem = VectorItem(reshaped(model, transform))

    override fun duplicated(id: String, pageId: String, z: Long, transform: Affine): VectorItem =
        VectorItem(reshaped(model.copy(id = id, pageId = pageId, z = z), transform))

    fun withColor(colorArgb: Int): VectorItem = VectorItem(model.copy(style = model.style.copy(strokeColor = colorArgb)))

    companion object {
        /** [element] placed by [transform], its enlargement moved into its size. */
        fun reshaped(element: VectorElement, transform: Affine): VectorElement {
            val sx = hypot(transform.a, transform.b)
            val sy = hypot(transform.c, transform.d)
            val angle = atan2(transform.b, transform.a)
            // Adding zero turns a negative zero into zero, so an upright shape's transform is a plain move.
            val placed = Affine(cos(angle) + 0f, sin(angle) + 0f, -sin(angle) + 0f, cos(angle) + 0f, transform.e, transform.f)
            if (sx == 0f || sy == 0f) return element.copy(transform = placed)
            return if (element.kind.isBox) {
                element.copy(
                    width = (element.width * sx).coerceIn(VectorElement.MIN_SIDE, VectorElement.MAX_SIDE),
                    height = (element.height * sy).coerceIn(VectorElement.MIN_SIDE, VectorElement.MAX_SIDE),
                    transform = placed,
                )
            } else {
                val points = FloatArray(element.points.size) { i -> element.points[i] * if (i % 2 == 0) sx else sy }
                element.copy(points = points, transform = placed)
            }
        }
    }
}

/** Paints shapes and lines. One instance must only be used from one thread. */
internal class VectorPainter {
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    /** Draws [item] in its own space: the caller has already applied its transform. */
    fun draw(canvas: Canvas, item: VectorItem) {
        val style = item.model.style
        val faded = style.opacity < 100
        if (faded) {
            val box = item.model.localBounds().inflate(style.strokeWidth + VectorElement.headLength(style.strokeWidth) + 8f)
            canvas.saveLayerAlpha(box.left, box.top, box.right, box.bottom, style.opacity * 255 / 100)
        }
        item.fill?.let {
            fill.color = style.fillColor
            canvas.drawPath(it, fill)
        }
        item.hatches?.let {
            stroke.color = style.fillColor
            stroke.strokeWidth = item.hatchWidth
            stroke.pathEffect = null
            canvas.drawPath(it, stroke)
        }
        stroke.color = style.strokeColor
        val width = if (style.strokeStyle == StrokeStyle.SOLID) style.strokeWidth else style.strokeWidth + 0.5f
        stroke.strokeWidth = width
        stroke.pathEffect = when (style.strokeStyle) {
            StrokeStyle.SOLID -> null
            StrokeStyle.DASHED -> DashPathEffect(floatArrayOf(8f, 8f + width), 0f)
            StrokeStyle.DOTTED -> DashPathEffect(floatArrayOf(0.01f, 5f + width * 1.5f), 0f)
        }
        canvas.drawPath(item.outline, stroke)
        stroke.pathEffect = null
        item.solidHeads?.let {
            fill.color = style.strokeColor
            canvas.drawPath(it, fill)
        }
        item.heads?.let {
            stroke.strokeWidth = style.strokeWidth
            canvas.drawPath(it, stroke)
        }
        if (faded) canvas.restore()
    }
}

/** The path as Android draws it. */
internal fun SketchPath.toPath(): Path {
    val path = Path()
    forEach(
        move = { x, y -> path.moveTo(x, y) },
        line = { x, y -> path.lineTo(x, y) },
        cubic = { x1, y1, x2, y2, x, y -> path.cubicTo(x1, y1, x2, y2, x, y) },
        close = { path.close() },
    )
    return path
}
