package app.bansho.ink

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import app.bansho.data.BlobStore
import app.bansho.model.PdfRef
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Pages of PDFs whose files are not here yet, or never can be read. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, shadows = [PaintedPdf::class, PaintedPdf.Page::class])
class PdfPageCacheTest {
    /** Runs what it is given only when told to, so a test decides what happens in between. */
    private class ByHand : AbstractExecutorService() {
        val waiting = ArrayDeque<Runnable>()

        /** How many pages have been worked on. */
        var worked = 0

        override fun execute(command: Runnable) {
            waiting += command
        }

        fun work() {
            while (waiting.isNotEmpty()) {
                waiting.removeFirst().run()
                worked++
            }
        }

        override fun shutdown() = Unit
        override fun shutdownNow(): List<Runnable> = emptyList()
        override fun isShutdown() = false
        override fun isTerminated() = false
        override fun awaitTermination(timeout: Long, unit: TimeUnit) = true
    }

    private val root = File(ApplicationProvider.getApplicationContext<Application>().cacheDir, "pdf-${System.nanoTime()}")
    private val blobs = BlobStore(root)
    private val worker = ByHand()
    private val cache = PdfPageCache(blobs, worker)
    private var redraws = 0

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun page(bytes: ByteArray, index: Int = 0): PdfRef {
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        return PdfRef(hash, index)
    }

    private fun store(bytes: ByteArray) = runBlocking { blobs.put(bytes.inputStream()) }

    private fun draw(ref: PdfRef): Bitmap? = cache.get(ref, 500f) { redraws++ }

    private fun handOver() = shadowOf(Looper.getMainLooper()).idle()

    private fun work() {
        worker.work()
        handOver()
    }

    @Test
    fun `a page seen before its file arrives is drawn once it has`() {
        val pdf = PaintedPdf.bytes(Color.RED)
        val ref = page(pdf)
        assertThat(draw(ref)).isNull()
        work()
        assertThat(redraws).isEqualTo(0)

        store(pdf)
        draw(ref)
        work()

        assertThat(redraws).isEqualTo(1)
        assertThat(draw(ref)?.getPixel(10, 10)).isEqualTo(Color.RED)
    }

    @Test
    fun `a page asked for again while its missing file is looked for is not forgotten`() {
        val pdf = PaintedPdf.bytes(Color.RED)
        val ref = page(pdf)
        draw(ref)
        // Looked for, and not there; the file comes, and the screen draws again, before that is known here.
        worker.work()
        store(pdf)
        draw(ref)
        handOver()

        // Told to draw once more, which asks again, and now finds it.
        assertThat(redraws).isEqualTo(1)
        draw(ref)
        work()
        assertThat(draw(ref)?.getPixel(10, 10)).isEqualTo(Color.RED)
    }

    @Test
    fun `a missing file does not keep the screen drawing`() {
        val ref = page(PaintedPdf.bytes(Color.RED))
        repeat(3) {
            draw(ref)
            work()
        }
        assertThat(redraws).isEqualTo(0)
    }

    @Test
    fun `a damaged file is read once and left alone`() {
        val damaged = "not a PDF".toByteArray()
        val ref = page(damaged)
        store(damaged)
        repeat(3) {
            assertThat(draw(ref)).isNull()
            work()
        }
        assertThat(worker.worked).isEqualTo(1)
        assertThat(redraws).isEqualTo(0)
    }
}
