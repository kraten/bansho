package app.bansho.model.geometry

import app.bansho.model.Affine
import app.bansho.model.BrushKind
import app.bansho.model.BrushSpec
import app.bansho.model.InputTool
import app.bansho.model.StrokeElement
import app.bansho.model.StrokePoints
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class EraserTest {

    /** A horizontal line from x = 0 to x = 100 at y = 50, one sample every 10 points. */
    private fun horizontal(width: Float = 2f, transform: Affine = Affine.IDENTITY): StrokeElement {
        val n = 11
        return StrokeElement(
            id = "s",
            pageId = "p",
            z = 1,
            brush = BrushSpec(BrushKind.BALLPOINT, 0xFF000000.toInt(), width),
            points = StrokePoints(
                x = FloatArray(n) { it * 10f },
                y = FloatArray(n) { 50f },
                t = IntArray(n) { it * 10 },
                pressure = FloatArray(n) { it / 10f },
                tool = InputTool.STYLUS,
            ),
            transform = transform,
        )
    }

    private fun dot(x: Float, y: Float): StrokeElement = StrokeElement(
        id = "d",
        pageId = "p",
        z = 1,
        brush = BrushSpec(BrushKind.BALLPOINT, 0xFF000000.toInt(), 2f),
        points = StrokePoints(floatArrayOf(x), floatArrayOf(y), intArrayOf(0)),
    )

    private fun tap(x: Float, y: Float, radius: Float) = Eraser.Sweep(x, y, x, y, radius)

    @Test
    fun `touches when the eraser disc overlaps the line`() {
        assertThat(Eraser.touches(horizontal(), tap(45f, 53f, 4f))).isTrue()
    }

    @Test
    fun `does not touch when the disc stops short of the ink`() {
        // Line edge is at y = 51 (half of width 2). Disc reaches down to y = 51.5.
        assertThat(Eraser.touches(horizontal(), tap(45f, 56f, 4.5f))).isFalse()
    }

    @Test
    fun `brush width counts toward a touch`() {
        // Same disc as above, but a 12 point wide stroke reaches y = 56.
        assertThat(Eraser.touches(horizontal(width = 12f), tap(45f, 58f, 4.5f))).isTrue()
    }

    @Test
    fun `a fast sweep that crosses the line touches it`() {
        val sweep = Eraser.Sweep(45f, 0f, 47f, 100f, 1f)

        assertThat(Eraser.touches(horizontal(), sweep)).isTrue()
    }

    @Test
    fun `touch respects the element transform`() {
        val moved = horizontal(transform = Affine.translation(0f, 200f))

        assertThat(Eraser.touches(moved, tap(45f, 50f, 4f))).isFalse()
        assertThat(Eraser.touches(moved, tap(45f, 250f, 4f))).isTrue()
    }

    @Test
    fun `cut returns null when nothing is under the eraser`() {
        assertThat(Eraser.cut(horizontal(), tap(45f, 80f, 4f))).isNull()
    }

    @Test
    fun `cutting the middle leaves two pieces ending at the eraser edge`() {
        // Reach = eraser radius 4 + half width 1 = 5, centred on x = 45.
        val pieces = Eraser.cut(horizontal(), tap(45f, 50f, 4f))!!

        assertThat(pieces).hasSize(2)
        val left = pieces[0]
        val right = pieces[1]
        assertThat(left.x.first()).isWithin(0.001f).of(0f)
        assertThat(left.x.last()).isWithin(0.01f).of(40f)
        assertThat(right.x.first()).isWithin(0.01f).of(50f)
        assertThat(right.x.last()).isWithin(0.001f).of(100f)
    }

    @Test
    fun `cut ends interpolate pressure and restart time at zero`() {
        val pieces = Eraser.cut(horizontal(), tap(45f, 50f, 2f))!!

        val left = pieces[0]
        val right = pieces[1]
        // Reach 3, so the cut runs from x = 42 to x = 48. Pressure is x / 100.
        assertThat(left.x.last()).isWithin(0.01f).of(42f)
        assertThat(left.pressure!!.last()).isWithin(0.002f).of(0.42f)
        assertThat(right.x.first()).isWithin(0.01f).of(48f)
        assertThat(right.pressure!!.first()).isWithin(0.002f).of(0.48f)
        assertThat(right.t.first()).isEqualTo(0)
        assertThat(left.tool).isEqualTo(InputTool.STYLUS)
        assertThat(right.tool).isEqualTo(InputTool.STYLUS)
        for (i in 1 until right.size) {
            assertThat(right.t[i]).isAtLeast(right.t[i - 1])
        }
    }

    @Test
    fun `cutting the start leaves one piece`() {
        val pieces = Eraser.cut(horizontal(), tap(0f, 50f, 4f))!!

        assertThat(pieces).hasSize(1)
        assertThat(pieces[0].x.first()).isWithin(0.01f).of(5f)
        assertThat(pieces[0].x.last()).isWithin(0.001f).of(100f)
    }

    @Test
    fun `a sweep along the whole line erases everything`() {
        val sweep = Eraser.Sweep(-5f, 50f, 105f, 50f, 3f)

        assertThat(Eraser.cut(horizontal(), sweep)).isEmpty()
    }

    @Test
    fun `a wide cut spanning several samples leaves clean ends`() {
        val sweep = Eraser.Sweep(30f, 50f, 70f, 50f, 4f)

        val pieces = Eraser.cut(horizontal(), sweep)!!

        assertThat(pieces).hasSize(2)
        assertThat(pieces[0].x.last()).isWithin(0.01f).of(25f)
        assertThat(pieces[1].x.first()).isWithin(0.01f).of(75f)
    }

    @Test
    fun `cut works in the element's own space when it is scaled`() {
        // Drawn twice as large: page x runs 0 to 200, page y = 100.
        val scaled = horizontal(transform = Affine.scale(2f, 2f))

        val pieces = Eraser.cut(scaled, tap(90f, 100f, 8f))!!

        // Page reach = 8 + scaled half width 2 = 10, so the gap is page x 80 to 100,
        // which is local x 40 to 50.
        assertThat(pieces).hasSize(2)
        assertThat(pieces[0].x.last()).isWithin(0.02f).of(40f)
        assertThat(pieces[1].x.first()).isWithin(0.02f).of(50f)
    }

    @Test
    fun `a dot is erased whole or not at all`() {
        assertThat(Eraser.cut(dot(10f, 10f), tap(12f, 10f, 4f))).isEmpty()
        assertThat(Eraser.cut(dot(10f, 10f), tap(30f, 10f, 4f))).isNull()
        assertThat(Eraser.touches(dot(10f, 10f), tap(12f, 10f, 4f))).isTrue()
    }

    @Test
    fun `tiny leftovers are dropped instead of becoming specks`() {
        // Erase everything except the last 0.01 of a point.
        val sweep = Eraser.Sweep(0f, 50f, 96.99f, 50f, 2f)

        assertThat(Eraser.cut(horizontal(), sweep)).isEmpty()
    }
}
