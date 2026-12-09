package app.bansho.model.geometry

import app.bansho.model.Affine
import app.bansho.model.BrushKind
import app.bansho.model.BrushSpec
import app.bansho.model.ShapeKind
import app.bansho.model.StrokeElement
import app.bansho.model.StrokePoints
import com.google.common.truth.Truth.assertThat
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Test

class LassoAndShapesTest {

    private fun square(left: Float, top: Float, side: Float) = Lasso(
        floatArrayOf(left, left + side, left + side, left),
        floatArrayOf(top, top, top + side, top + side),
    )

    private fun line(x0: Float, y0: Float, x1: Float, y1: Float, transform: Affine = Affine.IDENTITY) =
        StrokeElement(
            id = "s",
            pageId = "p",
            z = 1,
            brush = BrushSpec(BrushKind.BALLPOINT, 0xFF000000.toInt(), 1f),
            points = Shapes.build(ShapeKind.LINE, x0, y0, x1, y1),
            transform = transform,
        )

    @Test
    fun `contains follows the even-odd rule on a concave loop`() {
        // A "U" shape: the notch between x 40 and 60, above y 60, is outside.
        val u = Lasso(
            floatArrayOf(0f, 40f, 40f, 60f, 60f, 100f, 100f, 0f),
            floatArrayOf(0f, 0f, 60f, 60f, 0f, 0f, 100f, 100f),
        )

        assertThat(u.contains(20f, 30f)).isTrue()
        assertThat(u.contains(80f, 30f)).isTrue()
        assertThat(u.contains(50f, 80f)).isTrue()
        assertThat(u.contains(50f, 30f)).isFalse()
        assertThat(u.contains(150f, 30f)).isFalse()
    }

    @Test
    fun `a stroke fully inside is selected and one outside is not`() {
        val lasso = square(0f, 0f, 100f)

        assertThat(lasso.selects(line(10f, 10f, 90f, 90f))).isTrue()
        assertThat(lasso.selects(line(110f, 10f, 190f, 90f))).isFalse()
    }

    @Test
    fun `coverage is the share of length inside the loop`() {
        val lasso = square(0f, 0f, 100f)

        // 40 of 160 points of length are inside.
        val coverage = lasso.coverage(line(60f, 50f, 220f, 50f))

        assertThat(coverage).isWithin(0.03f).of(0.25f)
        assertThat(lasso.selects(line(60f, 50f, 220f, 50f))).isFalse()
    }

    @Test
    fun `selection uses the element transform`() {
        val lasso = square(0f, 0f, 100f)
        val movedAway = line(10f, 10f, 90f, 90f, Affine.translation(500f, 0f))
        val movedIn = line(510f, 10f, 590f, 90f, Affine.translation(-500f, 0f))

        assertThat(lasso.selects(movedAway)).isFalse()
        assertThat(lasso.selects(movedIn)).isTrue()
    }

    @Test
    fun `a dot counts when its centre is inside`() {
        val lasso = square(0f, 0f, 100f)
        val dot = StrokeElement(
            "d", "p", 1,
            BrushSpec(BrushKind.PEN, 0xFF000000.toInt(), 2f),
            StrokePoints(floatArrayOf(50f), floatArrayOf(50f), intArrayOf(0)),
        )

        assertThat(lasso.coverage(dot)).isEqualTo(1f)
    }

    @Test
    fun `a stray tap is not a usable lasso`() {
        assertThat(square(10f, 10f, 1f).isUsable).isFalse()
        assertThat(square(10f, 10f, 40f).isUsable).isTrue()
        assertThat(Lasso(floatArrayOf(0f, 50f), floatArrayOf(0f, 50f)).isUsable).isFalse()
    }

    @Test
    fun `a line shape runs end to end with even spacing and rising time`() {
        val points = Shapes.build(ShapeKind.LINE, 10f, 20f, 110f, 20f)

        assertThat(points.x.first()).isEqualTo(10f)
        assertThat(points.x.last()).isWithin(0.001f).of(110f)
        assertThat(points.pressure).isNull()
        for (i in 1 until points.size) {
            assertThat(points.x[i] - points.x[i - 1]).isAtMost(Shapes.SPACING + 0.001f)
            assertThat(points.t[i]).isGreaterThan(points.t[i - 1])
        }
    }

    @Test
    fun `a rectangle is closed and passes through all four corners`() {
        // Dragged from bottom right to top left: the box is still normalised.
        val points = Shapes.build(ShapeKind.RECTANGLE, 90f, 70f, 10f, 30f)

        assertThat(points.x.first()).isEqualTo(points.x.last())
        assertThat(points.y.first()).isEqualTo(points.y.last())
        val corners = listOf(10f to 30f, 90f to 30f, 90f to 70f, 10f to 70f)
        for ((cx, cy) in corners) {
            val hit = (0 until points.size).any {
                abs(points.x[it] - cx) < 0.001f && abs(points.y[it] - cy) < 0.001f
            }
            assertThat(hit).isTrue()
        }
        assertThat(points.bounds.width).isWithin(0.001f).of(80f)
        assertThat(points.bounds.height).isWithin(0.001f).of(40f)
    }

    @Test
    fun `an ellipse is closed and every sample lies on the curve`() {
        val points = Shapes.build(ShapeKind.ELLIPSE, 0f, 0f, 200f, 100f)

        assertThat(points.x.last()).isWithin(0.01f).of(points.x.first())
        assertThat(points.y.last()).isWithin(0.01f).of(points.y.first())
        for (i in 0 until points.size) {
            val nx = (points.x[i] - 100f) / 100f
            val ny = (points.y[i] - 50f) / 50f
            assertThat(nx * nx + ny * ny).isWithin(0.001f).of(1f)
        }
        for (i in 1 until points.size) {
            val dx = points.x[i] - points.x[i - 1]
            val dy = points.y[i] - points.y[i - 1]
            assertThat(sqrt(dx * dx + dy * dy)).isAtMost(Shapes.SPACING * 1.6f)
        }
    }

    @Test
    fun `an arrow adds a head behind the tip`() {
        val shaft = Shapes.build(ShapeKind.LINE, 0f, 0f, 100f, 0f)
        val arrow = Shapes.build(ShapeKind.ARROW, 0f, 0f, 100f, 0f)

        assertThat(arrow.size).isGreaterThan(shaft.size)
        // Barbs spread to both sides of the shaft and never pass the tip.
        assertThat(arrow.bounds.top).isLessThan(-3f)
        assertThat(arrow.bounds.bottom).isGreaterThan(3f)
        assertThat(arrow.bounds.right).isWithin(0.001f).of(100f)
    }

    @Test
    fun `a triangle is closed with its apex centred on top`() {
        val points = Shapes.build(ShapeKind.TRIANGLE, 0f, 0f, 60f, 80f)

        assertThat(points.x.first()).isEqualTo(points.x.last())
        assertThat(points.y.first()).isEqualTo(points.y.last())
        val apex = (0 until points.size).minByOrNull { points.y[it] }!!
        assertThat(points.x[apex]).isWithin(0.001f).of(30f)
        assertThat(points.y[apex]).isWithin(0.001f).of(0f)
    }
}
