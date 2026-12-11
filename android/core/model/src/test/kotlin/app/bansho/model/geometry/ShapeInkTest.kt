package app.bansho.model.geometry

import app.bansho.model.FillStyle
import app.bansho.model.Ids
import app.bansho.model.LineHead
import app.bansho.model.StrokeStyle
import app.bansho.model.VectorElement
import app.bansho.model.VectorKind
import app.bansho.model.VectorStyle
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** A shape becomes ink for the precise eraser: its lines cut, a solid fill kept whole. */
class ShapeInkTest {
    private val ink = 0xFF1E1E1E.toInt()
    private val wash = 0xFFA5D8FF.toInt()

    private fun box(fill: Int = 0, fillStyle: FillStyle = FillStyle.SOLID, stroke: StrokeStyle = StrokeStyle.SOLID) = VectorElement(
        id = Ids.next(),
        pageId = "p",
        z = 3L,
        kind = VectorKind.RECTANGLE,
        style = VectorStyle(strokeColor = ink, fillColor = fill, fillStyle = fillStyle, strokeWidth = 2f, strokeStyle = stroke, roughness = 1),
        seed = 11,
        width = 120f,
        height = 80f,
    )

    @Test
    fun aSolidlyFilledShapeLeavesItsFillAndBecomesLinesOfItsOwnInk() {
        val result = ShapeInk.of(box(fill = wash))

        assertThat(result.lines).isNotEmpty()
        assertThat(result.lines.map { it.brush.colorArgb }.toSet()).containsExactly(ink)
        assertThat(result.lines.map { it.brush.size }.toSet()).containsExactly(2f)
        val fill = result.fill!!
        assertThat(fill.style.fillColor).isEqualTo(wash)
        assertThat(fill.style.strokeColor ushr 24).isEqualTo(0)
        assertThat(ShapeInk.hasLines(fill)).isFalse()
    }

    @Test
    fun hachureIsInkToo_soNothingIsLeftAsAShape() {
        val result = ShapeInk.of(box(fill = wash, fillStyle = FillStyle.HACHURE))

        assertThat(result.fill).isNull()
        assertThat(result.lines.map { it.brush.colorArgb }).contains(wash)
    }

    @Test
    fun aDashedOutlineComesApartIntoItsDashes() {
        val dashes = ShapeInk.of(box(stroke = StrokeStyle.DASHED)).lines

        // A 120 by 80 box has 400 points of outline: a dash of 8 and a gap of 10.5 make about 22 of them.
        assertThat(dashes.size).isAtLeast(18)
        for (dash in dashes) {
            val points = dash.points
            var length = 0f
            for (i in 1 until points.size) length += kotlin.math.hypot(points.x[i] - points.x[i - 1], points.y[i] - points.y[i - 1])
            assertThat(length).isAtMost(8.5f)
        }
    }

    @Test
    fun anArrowsHeadBecomesInkWithItsLine() {
        val arrow = VectorElement(
            id = Ids.next(),
            pageId = "p",
            z = 4L,
            kind = VectorKind.LINE,
            style = VectorStyle(strokeColor = ink, strokeWidth = 2f, roughness = 0),
            seed = 5,
            points = floatArrayOf(0f, 0f, 160f, 40f),
            endHead = LineHead.ARROW,
        )

        val result = ShapeInk.of(arrow)

        assertThat(result.fill).isNull()
        assertThat(result.lines.size).isAtLeast(2)
    }

    @Test
    fun thePreciseEraserCutsOnlyWhereItCrossesALine() {
        val shape = box(fill = wash)
        // In the middle of the fill: the shape is touched, but none of its lines are.
        assertThat(Sketcher.touches(shape, 60f, 40f, 61f, 40f, 4f)).isTrue()
        assertThat(Sketcher.touchesLines(shape, 60f, 40f, 61f, 40f, 4f)).isFalse()
        // Across its left side.
        assertThat(Sketcher.touchesLines(shape, -10f, 40f, 10f, 40f, 4f)).isTrue()
    }
}
