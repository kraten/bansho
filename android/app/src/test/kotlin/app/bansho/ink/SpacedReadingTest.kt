package app.bansho.ink

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Words read from writing go in after what is typed, with a space only where two words would run together. */
class SpacedReadingTest {
    @Test
    fun aWordAfterAWordGetsASpace() {
        assertThat(spacedReading("Organic", "chemistry")).isEqualTo(" chemistry")
    }

    @Test
    fun aWordAfterASpaceOrAtTheStartGetsNone() {
        assertThat(spacedReading("Organic ", "chemistry")).isEqualTo("chemistry")
        assertThat(spacedReading("", " chemistry ")).isEqualTo("chemistry")
    }

    @Test
    fun aMarkKeepsToTheWordBeforeIt() {
        assertThat(spacedReading("done", ".")).isEqualTo(".")
        assertThat(spacedReading("done", ", then")).isEqualTo(", then")
    }

    @Test
    fun nothingReadPutsNothingIn() {
        assertThat(spacedReading("done", "   ")).isEmpty()
    }
}
