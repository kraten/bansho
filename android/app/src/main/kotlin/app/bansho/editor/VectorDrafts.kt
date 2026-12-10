package app.bansho.editor

import app.bansho.model.Affine
import app.bansho.model.LineHead
import app.bansho.model.LineType
import app.bansho.model.ShapeKind
import app.bansho.model.VectorElement
import app.bansho.model.VectorKind
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** What the shape tool and the arrow tool make of a drag across a page. */
internal object VectorDrafts {
    /**
     * The shape or line for a drag from ([x0], [y0]) to ([x1], [y1]), in page
     * points, as [tool] is set in [tools]. A shape fills the box the drag
     * spans; a line runs from where the drag began to where it is.
     */
    fun drag(
        tools: ToolState,
        tool: Tool,
        id: String,
        pageId: String,
        z: Long,
        seed: Int,
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
    ): VectorElement {
        val style = tools.vectorStyle(tool)
        val line = tool == Tool.ARROW || tools.shapeKind == ShapeKind.LINE || tools.shapeKind == ShapeKind.ARROW
        if (line) {
            val (type, start, end) = when {
                tool == Tool.ARROW -> Triple(tools.arrowType, tools.arrowStart, tools.arrowEnd)
                tools.shapeKind == ShapeKind.ARROW -> Triple(LineType.STRAIGHT, LineHead.NONE, LineHead.ARROW)
                else -> Triple(LineType.STRAIGHT, LineHead.NONE, LineHead.NONE)
            }
            val dx = x1 - x0
            val dy = y1 - y0
            val points = if (type == LineType.CURVED) {
                // A curved line starts out gently bowed, to the left of the way it was drawn; its middle can be pulled further.
                val (mx, my) = bowedMiddle(0f, 0f, dx, dy)
                floatArrayOf(0f, 0f, mx, my, dx, dy)
            } else {
                floatArrayOf(0f, 0f, dx, dy)
            }
            return VectorElement(
                id = id,
                pageId = pageId,
                z = z,
                kind = VectorKind.LINE,
                style = style,
                seed = seed,
                points = points,
                lineType = type,
                startHead = start,
                endHead = end,
                transform = Affine.translation(x0, y0),
            )
        }
        val kind = when (tools.shapeKind) {
            ShapeKind.ELLIPSE -> VectorKind.ELLIPSE
            ShapeKind.TRIANGLE -> VectorKind.TRIANGLE
            ShapeKind.DIAMOND -> VectorKind.DIAMOND
            else -> VectorKind.RECTANGLE
        }
        return VectorElement(
            id = id,
            pageId = pageId,
            z = z,
            kind = kind,
            style = style,
            seed = seed,
            width = max(abs(x1 - x0), VectorElement.MIN_SIDE),
            height = max(abs(y1 - y0), VectorElement.MIN_SIDE),
            transform = Affine.translation(min(x0, x1), min(y0, y1)),
        )
    }

    /** The middle point of a gentle bow from ([x0], [y0]) to ([x1], [y1]), to the left of the way it runs. */
    fun bowedMiddle(x0: Float, y0: Float, x1: Float, y1: Float): Pair<Float, Float> {
        val dx = x1 - x0
        val dy = y1 - y0
        val length = hypot(dx, dy).coerceAtLeast(1e-3f)
        val bow = length * CURVE_BOW
        return (x0 + dx / 2f + dy / length * bow) to (y0 + dy / 2f - dx / length * bow)
    }

    /** How far a new curved line bows from straight, as a share of its length. */
    private const val CURVE_BOW = 0.2f
}
