package app.bansho.ui.editor

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** The selection bar stands beside what is selected, over as little of it as can be. */
class BarPlacementTest {
    private val canvas = IntSize(1280, 800)
    private val bar = IntSize(400, 50)

    private fun spot(selection: IntRect) = selectionBarSpot(selection, bar, canvas, topLimit = 80, bottomLimit = 700, margin = 10)

    @Test
    fun withRoomAboveItStandsAboveTheMiddle() {
        assertThat(spot(IntRect(500, 300, 700, 400))).isEqualTo(IntOffset(400, 240))
    }

    @Test
    fun aTallNarrowSelectionHasItBesideIt() {
        // From the bars at the top to the tray: no room above or below, but plenty to the right.
        val tall = IntRect(300, 90, 500, 690)
        val at = spot(tall)
        assertThat(at.x).isAtLeast(tall.right)
    }

    @Test
    fun aSelectionFillingTheRoomIsCoveredAsLittleAsCanBe() {
        val huge = IntRect(20, 60, 1260, 720)
        val at = spot(huge)
        // Nothing is free, so it stands at the top or the foot of the room, never across the middle.
        assertThat(at.y == 80 || at.y == 650).isTrue()
    }
}
