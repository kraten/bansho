package app.bansho.ui

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import app.bansho.ui.editor.besideSelection
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class BesideSelectionTest {
    private val window = IntSize(1600, 2400)
    private val card = IntSize(640, 1500)

    @Test
    fun theCardGoesToTheRightOfTheSelectionWhenItFits() {
        val spot = besideSelection(window, IntRect(200, 600, 700, 900), card, margin = 20, gap = 28)
        assertThat(spot).isEqualTo(IntOffset(728, 600))
    }

    @Test
    fun elseToItsLeft() {
        val spot = besideSelection(window, IntRect(900, 600, 1400, 900), card, margin = 20, gap = 28)
        assertThat(spot.x).isEqualTo(900 - 28 - 640)
        assertThat(spot.x + card.width).isAtMost(900)
    }

    @Test
    fun withRoomOnNeitherSideItKeepsToTheRoomierEdge() {
        val wide = IntRect(300, 600, 1500, 900)
        val spot = besideSelection(window, wide, card, margin = 20, gap = 28)
        assertThat(spot.x).isEqualTo(20)
    }

    @Test
    fun itStaysInTheWindowTopToBottom() {
        val low = besideSelection(window, IntRect(200, 2200, 400, 2300), card, margin = 20, gap = 28)
        assertThat(low.y + card.height).isAtMost(window.height - 20)
        val high = besideSelection(window, IntRect(200, -50, 400, 100), card, margin = 20, gap = 28)
        assertThat(high.y).isEqualTo(20)
    }
}
