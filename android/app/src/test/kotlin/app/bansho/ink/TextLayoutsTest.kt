package app.bansho.ink

import android.app.Application
import app.bansho.model.TextLook
import app.bansho.model.TextElement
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

    @Test
    fun `a box that grows with its words is as wide as its longest line, up to its room, and stays on one line`() {
        val box = TextElement("t", "p", 1L, "Short note", width = 400f, height = 20f, fontSize = 16f, color = 0xFF000000.toInt(), autoWidth = true)
        val fitted = TextLayouts.fitted(box)
        assertThat(fitted.width).isLessThan(140f)
        assertThat(fitted.width).isAtLeast(TextLayouts.naturalWidth("Short note", 16f))
        // Laid out at its own width, the words do not wrap.
        assertThat(TextLayouts.layout(fitted.text, fitted.width, 16f, 0).lineCount).isEqualTo(1)
        // Longer than its room, it stops at the room and wraps there, and stands taller.
        val long = TextLayouts.fitted(box.copy(text = "A line much longer than the room it has to grow in"), maxWidth = 120f)
        assertThat(long.width).isEqualTo(120f)
        assertThat(long.height).isGreaterThan(fitted.height)
    }

    @Test
    fun `a box whose width was set keeps it, and bold words stand wider than plain`() {
        val box = TextElement("t", "p", 1L, "Short", width = 300f, height = 20f, fontSize = 16f, color = 0xFF000000.toInt())
        assertThat(TextLayouts.fitted(box).width).isEqualTo(300f)
        val plain = TextLayouts.naturalWidth("Short note here", 16f)
        val bold = TextLayouts.naturalWidth("Short note here", 16f, look = TextLook(bold = true))
        assertThat(bold).isGreaterThan(plain)
    }
}
