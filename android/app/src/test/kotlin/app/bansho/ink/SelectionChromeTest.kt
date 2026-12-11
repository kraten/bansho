package app.bansho.ink

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import app.bansho.model.Affine
import app.bansho.model.Bounds
import com.google.common.truth.Truth.assertThat
import java.io.File
import kotlin.math.PI
import kotlin.math.roundToInt
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The selection's box, handle and turning knob, drawn as the canvas draws them, upright and turned. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class)
class SelectionChromeTest {
    private val density = 2f
    private val ink = 0xFF1B1C20.toInt()

    private fun frame(degrees: Double) = SelectionFrame.around(Bounds(140f, 220f, 460f, 380f))
        .let { it.after(Affine.rotation(Math.toRadians(degrees).toFloat(), it.cx, it.cy)) }

    private fun picture(degrees: Double, turning: Boolean, dark: Boolean = false): Bitmap {
        val bitmap = Bitmap.createBitmap(600, 560, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(if (dark) 0xFF1B2421.toInt() else Color.WHITE)
        SelectionChrome(density).draw(canvas, frame(degrees), if (dark) 0xFFF4F4F6.toInt() else ink, dark, turning)
        return bitmap
    }

    @Test
    fun theKnobStandsAboveTheMiddleOfTheTopEdgeAndTurnsWithTheBox() {
        val knob = SelectionChrome.knob(frame(0.0), density)
        assertThat(knob.x).isWithin(0.01f).of(300f)
        assertThat(knob.y).isWithin(0.01f).of(220f - SelectionChrome.KNOB_OFFSET * density)

        // A quarter turn clockwise puts the top edge on the right.
        val turned = SelectionChrome.knob(frame(90.0), density)
        assertThat(turned.x).isWithin(0.01f).of(300f + 80f + SelectionChrome.KNOB_OFFSET * density)
        assertThat(turned.y).isWithin(0.01f).of(300f)
        assertThat(SelectionChrome.onKnob(frame(90.0), turned.x + 5f, turned.y - 5f, density)).isTrue()
    }

    @Test
    fun whatTheBarKeepsClearOfHoldsEveryDrawnPixelOfTheFrameWithRoomToSpare() {
        for (degrees in listOf(0.0, 30.0)) {
            val reach = SelectionChrome.reach(frame(degrees), density)
            val bitmap = picture(degrees, turning = false)
            // Everything drawn, the resize handle included, lies inside the reach and clear of its sides and foot.
            val room = 2f
            for (y in 0 until bitmap.height) {
                for (x in 0 until bitmap.width) {
                    if (bitmap.getPixel(x, y) == Color.WHITE) continue
                    assertThat(x.toFloat()).isAtLeast(reach.left + room)
                    assertThat(x.toFloat()).isAtMost(reach.right - room)
                    assertThat(y.toFloat()).isAtMost(reach.bottom - room)
                    assertThat(y.toFloat()).isAtLeast(reach.top)
                }
            }
        }
    }

    @Test
    fun theArrowInsideTheKnobIsCentredInIt() {
        val bitmap = picture(0.0, turning = false)
        val knob = SelectionChrome.knob(frame(0.0), density)
        val inner = (SelectionChrome.KNOB_RADIUS * density * 0.8f).roundToInt()
        var left = Int.MAX_VALUE
        var right = Int.MIN_VALUE
        var top = Int.MAX_VALUE
        var bottom = Int.MIN_VALUE
        for (y in knob.y.roundToInt() - inner..knob.y.roundToInt() + inner) {
            for (x in knob.x.roundToInt() - inner..knob.x.roundToInt() + inner) {
                if (Color.red(bitmap.getPixel(x, y)) < 128) {
                    left = minOf(left, x)
                    right = maxOf(right, x)
                    top = minOf(top, y)
                    bottom = maxOf(bottom, y)
                }
            }
        }
        // The mark's own box is centred on the knob, within two pixels either way.
        assertThat((left + right) / 2f).isWithin(2f).of(knob.x)
        assertThat((top + bottom) / 2f).isWithin(2f).of(knob.y)
    }

    @Test
    fun pictures() {
        val out = File("build/outputs/roborazzi").apply { mkdirs() }
        for ((name, bitmap) in listOf(
            "selection-upright" to picture(0.0, turning = false),
            "selection-turning-30" to picture(30.0, turning = true),
            "selection-turned-dark" to picture(-45.0, turning = false, dark = true),
            "selection-line-handles" to picture(0.0, turning = false).also { bitmap ->
                // A lone line's ends and middle, as the canvas shows them.
                SelectionChrome(density).drawPoints(
                    Canvas(bitmap),
                    listOf(android.graphics.PointF(150f, 370f), android.graphics.PointF(300f, 240f), android.graphics.PointF(450f, 370f)),
                    ink,
                    darkPaper = false,
                )
            },
        )) {
            File(out, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        assertThat(File(out, "selection-upright.png").length()).isGreaterThan(0L)
        assertThat(PI).isGreaterThan(3.0)
    }
}
