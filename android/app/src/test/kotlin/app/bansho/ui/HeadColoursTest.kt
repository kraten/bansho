package app.bansho.ui

import androidx.compose.ui.graphics.Color
import app.bansho.ui.library.LibraryUiState
import app.bansho.ui.library.headColoursOf
import app.bansho.ui.library.hueOf
import app.bansho.ui.library.tint
import app.bansho.ui.theme.CoverColors
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** The colours the head of the library is washed with come from the shelf itself. */
class HeadColoursTest {
    @Test
    fun theHeadTakesTheShelfsOwnColoursAtMostFourAndRoundTheWheel() {
        val shelf = Fixtures.populated
        val colours = headColoursOf(shelf)

        assertThat(colours).hasSize(4)
        assertThat(colours).containsNoDuplicates()
        // The first notebook and the first folder each give theirs, taken in turn.
        assertThat(colours).contains(CoverColors[shelf.notebooks.first().notebook.cover])
        assertThat(colours).contains(shelf.folders.first().folder.tint().back)
        // Laid round the wheel, so neighbours are neighbouring hues.
        assertThat(colours.map { hueOf(it) }).isInOrder()
    }

    @Test
    fun anEmptyShelfIsWashedInMossAndSlateBlue() {
        val colours = headColoursOf(LibraryUiState(loading = false))

        assertThat(colours).containsExactly(CoverColors[2], CoverColors[3]).inOrder()
    }

    @Test
    fun hueRunsRoundTheWheelFromRed() {
        assertThat(hueOf(Color.Red)).isEqualTo(0f)
        assertThat(hueOf(Color.Green)).isEqualTo(120f)
        assertThat(hueOf(Color.Blue)).isEqualTo(240f)
        assertThat(hueOf(Color.Gray)).isEqualTo(0f)
    }
}
