package app.bansho.ink

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.Log
import android.util.LruCache
import androidx.core.graphics.createBitmap
import app.bansho.data.BlobStore
import app.bansho.model.PdfRef
import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Renders pages of imported PDFs into bitmaps, off the main thread.
 *
 * The platform PDF renderer may only be used from one thread and with one page
 * open at a time, so all rendering goes through a single worker. Bitmaps are
 * produced in a few fixed size steps so that small zoom changes reuse what is
 * already there, and the sharpest bitmap on hand is shown while a better one is
 * being made.
 */
internal class PdfPageCache(
    private val blobs: BlobStore,
    private val worker: ExecutorService = Executors.newSingleThreadExecutor { task ->
        Thread(task, "bansho-pdf").apply { isDaemon = true }
    },
) {
    private data class Key(val hash: String, val page: Int, val step: Int)

    private val main = Handler(Looper.getMainLooper())
    private val pending = HashSet<Key>()

    /** Asked for again while being worked on. */
    private val askedAgain = HashSet<Key>()

    /** Pages whose file is here and cannot be drawn. One whose file has yet to arrive is never among them. */
    private val failed = HashSet<Key>()

    private val bitmaps = object : LruCache<Key, Bitmap>(memoryBudget()) {
        override fun sizeOf(key: Key, value: Bitmap): Int = value.allocationByteCount
    }

    /** Open documents. Touched only on the worker thread. */
    private val open = LinkedHashMap<String, OpenPdf>(4, 0.75f, true)

    private class OpenPdf(val descriptor: ParcelFileDescriptor, val renderer: PdfRenderer) {
        fun close() {
            closeQuietly(renderer)
            closeQuietly(descriptor)
        }
    }

    /**
     * Returns the sharpest bitmap available right now for [ref], or null when
     * none exists yet. If a sharper one is needed for [widthPx] it is rendered
     * in the background and [onReady] is called on the main thread when done.
     * A page whose file is not here is looked for afresh each time it is asked
     * for, so once the file has arrived, asking again is all it takes.
     * Main thread only.
     */
    fun get(ref: PdfRef, widthPx: Float, onReady: () -> Unit): Bitmap? {
        val wanted = stepFor(widthPx)
        val exact = Key(ref.blobHash, ref.pageIndex, wanted)
        bitmaps.get(exact)?.let { return it }
        if (exact in pending) {
            askedAgain += exact
        } else if (exact !in failed) {
            pending += exact
            worker.execute {
                // Looked for first: if the file lands meanwhile, the page is tried once more, not given up on.
                val here = blobs.exists(ref.blobHash)
                val bitmap = render(ref, wanted)
                main.post {
                    pending -= exact
                    val again = askedAgain.remove(exact)
                    if (bitmap != null) {
                        bitmaps.put(exact, bitmap)
                        onReady()
                    } else if (here) {
                        failed += exact
                    } else if (again) {
                        // Whoever asked meanwhile may have done so because the file came.
                        onReady()
                    }
                }
            }
        }
        // Meanwhile show the closest step that exists: sharper first, then softer.
        for (step in wanted + 1..MAX_STEP) {
            bitmaps.get(Key(ref.blobHash, ref.pageIndex, step))?.let { return it }
        }
        for (step in wanted - 1 downTo 0) {
            bitmaps.get(Key(ref.blobHash, ref.pageIndex, step))?.let { return it }
        }
        return null
    }

    /**
     * Renders a page and waits for it. For export and thumbnails, which already
     * run on a background thread. Never call on the main thread.
     */
    fun renderBlocking(ref: PdfRef, widthPx: Int): Bitmap? = try {
        worker.submit(Callable { renderAtWidth(ref, widthPx) }).get(BLOCKING_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    } catch (failure: Exception) {
        Log.w(TAG, "PDF page render failed", failure)
        null
    }

    fun close() {
        worker.execute {
            open.values.forEach { it.close() }
            open.clear()
        }
        worker.shutdown()
    }

    private fun render(ref: PdfRef, step: Int): Bitmap? = renderAtWidth(ref, widthOf(step))

    private fun renderAtWidth(ref: PdfRef, widthPx: Int): Bitmap? = try {
        val pdf = open(ref.blobHash) ?: return null
        if (ref.pageIndex !in 0 until pdf.renderer.pageCount) return null
        pdf.renderer.openPage(ref.pageIndex).use { page ->
            val aspect = page.height.toFloat() / max(1, page.width)
            var width = widthPx.coerceIn(MIN_WIDTH, MAX_SIDE)
            var height = (width * aspect).roundToInt().coerceAtLeast(1)
            // Keep within the per-bitmap pixel budget and the texture size limit.
            val shrink = min(
                1.0,
                min(
                    kotlin.math.sqrt(MAX_PIXELS.toDouble() / (width.toDouble() * height)),
                    MAX_SIDE.toDouble() / height,
                ),
            )
            if (shrink < 1.0) {
                width = max(1, (width * shrink).toInt())
                height = max(1, (height * shrink).toInt())
            }
            val bitmap = createBitmap(width, height)
            // PDF pages are transparent where nothing is drawn; paper is white.
            bitmap.eraseColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bitmap.prepareToDraw()
            bitmap
        }
    } catch (failure: Exception) {
        // Covers damaged files, files removed underneath us and renderer bugs.
        Log.w(TAG, "Could not render PDF page ${ref.pageIndex}", failure)
        null
    } catch (failure: OutOfMemoryError) {
        Log.w(TAG, "Out of memory rendering PDF page ${ref.pageIndex}")
        bitmaps.trimToSize(bitmaps.maxSize() / 2)
        null
    }

    private fun open(hash: String): OpenPdf? {
        open[hash]?.let { return it }
        if (!blobs.exists(hash)) return null
        val descriptor = ParcelFileDescriptor.open(blobs.file(hash), ParcelFileDescriptor.MODE_READ_ONLY)
        val pdf = try {
            OpenPdf(descriptor, PdfRenderer(descriptor))
        } catch (failure: Exception) {
            closeQuietly(descriptor)
            throw failure
        }
        open[hash] = pdf
        while (open.size > MAX_OPEN) {
            val eldest = open.entries.first()
            open.remove(eldest.key)
            eldest.value.close()
        }
        return pdf
    }

    companion object {
        private const val TAG = "BanshoPdf"
        private const val MIN_WIDTH = 64
        private const val BASE_WIDTH = 512f
        private const val STEP_RATIO = 1.5
        private const val MAX_STEP = 6
        private const val MAX_SIDE = 4096
        private const val MAX_PIXELS = 12_000_000L
        private const val MAX_OPEN = 2
        private const val BLOCKING_TIMEOUT_SECONDS = 60L

        /** Closing can throw when the file vanished underneath us. Nothing useful can be done then. */
        private fun closeQuietly(resource: AutoCloseable) {
            try {
                resource.close()
            } catch (ignored: Exception) {
                Log.d(TAG, "close failed: ${ignored.message}")
            }
        }

        private fun stepFor(widthPx: Float): Int {
            if (widthPx <= BASE_WIDTH) return 0
            return ceil(ln(widthPx / BASE_WIDTH) / ln(STEP_RATIO)).toInt().coerceIn(0, MAX_STEP)
        }

        private fun widthOf(step: Int): Int = (BASE_WIDTH * STEP_RATIO.pow(step)).roundToInt()

        /** A fifth of the app's heap, between 32 MB and 160 MB. */
        private fun memoryBudget(): Int {
            val fifth = Runtime.getRuntime().maxMemory() / 5
            return fifth.coerceIn(32L * 1024 * 1024, 160L * 1024 * 1024).toInt()
        }
    }
}
