package app.bansho.model.geometry

import app.bansho.model.Bounds
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** A resize near a useful size or line lands on it exactly; elsewhere it is left alone. */
class SnapsTest {
    private val photo = Bounds(100f, 100f, 300f, 250f)
    private val other = Bounds(320f, 400f, 560f, 520f)
    private val targets = Snaps.targets(595f, 842f, listOf(other))

    @Test
    fun aCornerDraggedNearTheMarginLandsOnIt() {
        // From the top left corner, the right side is 200 away; at 2.25 it would sit at 550, near the margin at 559.
        val settled = Snaps.scale(100f, 100f, photo, 2.25f, targets, reach = 12f)

        assertThat(settled.guideX).isEqualTo(559f)
        assertThat(100f + 200f * settled.value).isWithin(0.01f).of(559f)
    }

    @Test
    fun aCornerDraggedNearAnotherThingsWidthTakesIt() {
        // 200 wide at 1.18 is 236; the other thing is 240 wide.
        val settled = Snaps.scale(100f, 100f, photo, 1.18f, targets, reach = 6f)

        assertThat(settled.sameAs).isEqualTo(other)
        assertThat(200f * settled.value).isWithin(0.01f).of(240f)
    }

    @Test
    fun farFromAnythingTheResizeIsLeftAlone() {
        val settled = Snaps.scale(100f, 100f, photo, 1.4f, targets, reach = 4f)

        assertThat(settled).isEqualTo(Snaps.Settled(1.4f))
    }

    @Test
    fun aDraggedSideLandsOnALineOrAWidth() {
        assertThat(Snaps.edge(318f, targets, reach = 6f).value).isEqualTo(320f)
        assertThat(Snaps.width(100f, 457f, targets, reach = 6f).value).isEqualTo(459f)
        assertThat(Snaps.width(50f, 243f, targets, reach = 6f).sameAs).isEqualTo(other)
    }

    @Test
    fun letterSizesSettleOnTheSizesOnOffer() {
        val sizes = listOf(12f, 16f, 20f, 26f, 34f, 44f)

        assertThat(Snaps.letterSize(19.4f, sizes, 0.06f)).isEqualTo(20f)
        assertThat(Snaps.letterSize(23f, sizes, 0.06f)).isEqualTo(23f)
    }
}
