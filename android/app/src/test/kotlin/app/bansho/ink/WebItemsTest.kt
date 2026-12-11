package app.bansho.ink

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import app.bansho.model.Affine
import app.bansho.model.TableElement
import app.bansho.model.WebElement
import app.bansho.model.WebKind
import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class)
class WebItemsTest {
    /** A stand-in for a fetched preview picture: a soft landscape of colour. */
    private fun picture(): Bitmap {
        val bitmap = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888)
        val paint = Paint().apply { shader = LinearGradient(0f, 0f, 480f, 270f, 0xFF3D7A6A.toInt(), 0xFFE9C46A.toInt(), Shader.TileMode.CLAMP) }
        Canvas(bitmap).drawRect(0f, 0f, 480f, 270f, paint)
        return bitmap
    }

    private fun web(kind: WebKind, title: String, description: String = "", withPicture: Boolean = true): WebItem {
        val (w, h) = WebCards.defaultSize(kind, title)
        return WebItem(
            WebElement("w", "p", 0L, kind, "https://en.wikipedia.org/wiki/Mitochondrion", title, description, "en.wikipedia.org", null, w, h),
            if (withPicture) picture() else null,
        )
    }

    @Test
    fun cardsAndATableAsTheyStandOnAPage() {
        val scale = 2f
        val bitmap = Bitmap.createBitmap((760 * scale).toInt(), (560 * scale).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        canvas.scale(scale, scale)
        fun at(x: Float, y: Float, draw: Canvas.() -> Unit) {
            canvas.save()
            canvas.translate(x, y)
            canvas.draw()
            canvas.restore()
        }
        at(20f, 20f) { WebCards.draw(this, web(WebKind.LINK, "Mitochondrion – Wikipedia"), darkPaper = false) }
        at(20f, 60f) {
            WebCards.draw(this, web(WebKind.CARD, "Mitochondrion – Wikipedia", "A mitochondrion is an organelle found in the cells of most eukaryotes, such as animals, plants and fungi."), false)
        }
        at(20f, 180f) { WebCards.draw(this, web(WebKind.CARD, "A page without a picture", "Its words take the whole card.", withPicture = false), false) }
        at(400f, 20f) {
            val video = web(WebKind.VIDEO, "The cell: a tour of the organelles").let { WebItem(it.model.copy(site = "youtube.com"), it.bitmap) }
            WebCards.draw(this, video, false)
        }
        val table = Tables.fitted(
            TableElement.blank("t", "p", 0L, 3, 3, 13f, 0xFF1C2120.toInt(), Affine.IDENTITY)
                .withCell(0, 0, "Organelle").withCell(0, 1, "Job").withCell(0, 2, "Found in")
                .withCell(1, 0, "Mitochondrion").withCell(1, 1, "Makes energy from food, as ATP").withCell(1, 2, "Animals and plants")
                .withCell(2, 0, "Chloroplast").withCell(2, 1, "Photosynthesis").withCell(2, 2, "Plants"),
        )
        at(20f, 300f) { Tables.draw(this, TableItem(table), false) }
        // The mark on something that leads elsewhere.
        WebCards.drawChain(canvas, 600f, 320f, WebCards.BADGE * 0.9f, 0xFF1F5FD0.toInt(), halo = true, darkPaper = false)

        val out = File("build/outputs/roborazzi").apply { mkdirs() }
        File(out, "web-cards.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        // Rows grew to fit the words that wrap.
        assertThat(table.rowHeights[1]).isGreaterThan(TableElement.minRowHeight(13f))
    }
}
