package app.bansho.ink

import android.app.Application
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class)
class TextLayoutsTest {
    @Test
    fun `a box of words is as tall as its lines, and never less than one`() {
        val one = TextLayouts.height("Entropy", 320f, 16f)
        val many = TextLayouts.height("Entropy rises, always, in a closed system. ".repeat(8), 320f, 16f)
        val empty = TextLayouts.height("", 320f, 16f)
        assertThat(one).isAtLeast(16f)
        assertThat(many).isGreaterThan(one * 4f)
        assertThat(empty).isAtLeast(16f)
        // Wrapped in a narrower box, the same words stand taller.
        assertThat(TextLayouts.height("Entropy rises, always.", 60f, 16f)).isGreaterThan(one)
    }

    @Test
    fun `words are set no wider than their box`() {
        val layout = TextLayouts.layout("a fairly long line that has to wrap somewhere", 120f, 14f, 0xFF000000.toInt())
        for (line in 0 until layout.lineCount) assertThat(layout.getLineWidth(line)).isAtMost(120f)
        assertThat(layout.lineCount).isGreaterThan(1)
    }
}
