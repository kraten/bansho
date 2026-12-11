package app.bansho.ink

import app.bansho.model.Affine
import app.bansho.model.Bounds
import com.google.common.truth.Truth.assertThat
import kotlin.math.PI
import org.junit.Test

class SelectionFrameTest {
    private val upright = SelectionFrame.around(Bounds(100f, 200f, 300f, 260f))

    @Test
    fun aTurnAboutTheCentreKeepsTheSizeAndAddsTheAngle() {
        val turned = upright.after(Affine.rotation((PI / 6).toFloat(), upright.cx, upright.cy))
        assertThat(turned.cx).isWithin(1e-3f).of(200f)
        assertThat(turned.cy).isWithin(1e-3f).of(230f)
        assertThat(turned.halfW).isWithin(1e-3f).of(100f)
        assertThat(turned.halfH).isWithin(1e-3f).of(30f)
        assertThat(turned.degrees).isEqualTo(30)
    }

    @Test
    fun turnsAddUpAndMovesAndEnlargementsKeepTheTurn() {
        val turned = upright
            .after(Affine.rotation((PI / 4).toFloat(), 200f, 230f))
            .after(Affine.rotation((PI / 4).toFloat(), 200f, 230f))
            .after(Affine.translation(10f, -5f))
            .after(Affine.scale(2f, 2f, 0f, 0f))
        assertThat(turned.degrees).isEqualTo(90)
        assertThat(turned.halfW).isWithin(1e-3f).of(200f)
        assertThat(turned.cx).isWithin(1e-2f).of(420f)
        assertThat(turned.cy).isWithin(1e-2f).of(450f)
    }

    @Test
    fun aTurnedBoxHoldsWhatIsInsideItAndNotItsOldCorners() {
        val turned = upright.after(Affine.rotation((PI / 2).toFloat(), upright.cx, upright.cy))
        // Upright, the box ran 100 to 300 across; a quarter turn stands it 60 wide and 200 tall.
        assertThat(turned.contains(200f, 320f)).isTrue()
        assertThat(turned.contains(290f, 230f)).isFalse()
        assertThat(upright.contains(290f, 230f)).isTrue()
    }

    @Test
    fun aTurnSettlesOnTheNearestEighthWhenClose() {
        val degree = (PI / 180).toFloat()
        assertThat(SelectionFrame.snapped(3f * degree)).isEqualTo(0f)
        assertThat(SelectionFrame.snapped(88f * degree)).isWithin(1e-6f).of((PI / 2).toFloat())
        assertThat(SelectionFrame.snapped(-47f * degree)).isWithin(1e-6f).of((-PI / 4).toFloat())
        // Far from any eighth, the hand decides.
        assertThat(SelectionFrame.snapped(20f * degree)).isEqualTo(20f * degree)
    }

    @Test
    fun anglesReadFromMinus179To180() {
        val turned = upright.copy(angle = (3 * PI / 2).toFloat())
        assertThat(turned.degrees).isEqualTo(-90)
        assertThat(upright.copy(angle = PI.toFloat()).degrees).isEqualTo(180)
    }
}
