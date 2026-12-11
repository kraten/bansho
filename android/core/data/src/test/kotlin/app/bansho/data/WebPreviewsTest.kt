package app.bansho.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.bansho.data.db.BanshoDatabase
import app.bansho.data.web.WebPreviews
import app.bansho.model.WebKind
import com.google.common.truth.Truth.assertThat
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WebPreviewsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = BanshoDatabase.inMemory(context)
    private val blobDir = File(context.cacheDir, "web-blobs-${System.nanoTime()}")
    private val blobs = BlobStore(blobDir)
    private val asked = ArrayList<String>()

    @After
    fun tearDown() {
        db.close()
        blobDir.deleteRecursively()
    }

    private fun previews(answers: Map<String, WebPreviews.Fetched?>) = WebPreviews(db, blobs, { url, _ ->
        asked += url
        answers.entries.firstOrNull { url.startsWith(it.key) }?.value
    })

    @Test
    fun aPageDescribesItselfInItsHead() {
        val html = """
            <html><head><meta charset="utf-8">
            <title>Fallback title</title>
            <meta property="og:title" content="Mitochondrion &ndash; Wikipedia">
            <meta name="description" content='The powerhouse &amp; more.'>
            <meta property="og:site_name" content="Wikipedia">
            <meta property="og:image" content="/static/cell.png">
            </head><body><meta property="og:title" content="not this"></body></html>
        """.trimIndent()
        val meta = WebPreviews.parse(html, "https://en.wikipedia.org/wiki/Mitochondrion")
        assertThat(meta.title).isEqualTo("Mitochondrion – Wikipedia")
        assertThat(meta.description).isEqualTo("The powerhouse & more.")
        assertThat(meta.site).isEqualTo("Wikipedia")
        assertThat(meta.image).isEqualTo("https://en.wikipedia.org/static/cell.png")
        // With no Open Graph title, the page's own title.
        assertThat(WebPreviews.parse("<title> Plain  page </title>", "https://a.com").title).isEqualTo("Plain page")
    }

    @Test
    fun aCardKeepsItsPictureInTheBlobStore() = runTest {
        val page = "<head><meta property=\"og:title\" content=\"Cells\"><meta property=\"og:image\" content=\"https://img.example.com/a.png\"></head>"
        val preview = previews(
            mapOf(
                "https://example.com/cells" to WebPreviews.Fetched(page.toByteArray(), "https://example.com/cells", "text/html; charset=utf-8"),
                "https://img.example.com/a.png" to WebPreviews.Fetched(byteArrayOf(1, 2, 3), "https://img.example.com/a.png", "image/png"),
            ),
        ).preview("https://example.com/cells")
        assertThat(preview.kind).isEqualTo(WebKind.CARD)
        assertThat(preview.title).isEqualTo("Cells")
        assertThat(preview.site).isEqualTo("example.com")
        assertThat(blobs.exists(preview.image!!)).isTrue()
        assertThat(db.blobs().find(preview.image!!)?.mime).isEqualTo("image/png")
    }

    @Test
    fun aYouTubeAddressBecomesAVideoWithItsTitleAndThumbnail() = runTest {
        val json = """{"title":"The cell, a tour","author_name":"Biology Channel","thumbnail_url":"x"}"""
        val preview = previews(
            mapOf(
                "https://www.youtube.com/oembed" to WebPreviews.Fetched(json.toByteArray(), "x", "application/json"),
                "https://i.ytimg.com/vi/dQw4w9WgXcQ/" to WebPreviews.Fetched(byteArrayOf(9, 9), "x", "image/jpeg"),
            ),
        ).preview("https://youtu.be/dQw4w9WgXcQ")
        assertThat(preview.kind).isEqualTo(WebKind.VIDEO)
        assertThat(preview.title).isEqualTo("The cell, a tour")
        assertThat(preview.description).isEqualTo("Biology Channel")
        assertThat(preview.image).isNotNull()
    }

    @Test
    fun aPageThatCannotBeReachedStillGivesACard() = runTest {
        val preview = previews(emptyMap()).preview("https://unreachable.example/notes")
        assertThat(preview.kind).isEqualTo(WebKind.CARD)
        assertThat(preview.title).isEmpty()
        assertThat(preview.site).isEqualTo("unreachable.example")
        assertThat(preview.image).isNull()
        assertThat(asked).containsExactly("https://unreachable.example/notes")
    }
}
