package app.bansho.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import androidx.core.graphics.createBitmap
import app.bansho.ink.PageItem
import app.bansho.ink.PagePainter
import app.bansho.ink.PdfPageCache
import app.bansho.model.Page
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Draws pages into bitmaps for notebook covers and page thumbnails.
 *
 * All drawing happens on one background thread, with its own painter, so it
 * never competes with the screen for the main thread.
 */
internal class PageRasterizer(private val pdfPages: PdfPageCache) {
    private val thread = Executors.newSingleThreadExecutor { task ->
        Thread(task, "bansho-thumbs").apply {
            isDaemon = true
            priority = Thread.NORM_PRIORITY - 1
        }
    }

    /** The thread pages are drawn on. Work that prepares a page should run here too. */
    val context: CoroutineContext = thread.asCoroutineDispatcher()

    private val painter by lazy { PagePainter() }
    private val matrix = Matrix()

    /**
     * Renders [page] with [elements] at [widthPx] wide. The element list must
     * not be modified while this runs: pass a copy.
     */
    suspend fun render(page: Page, elements: List<PageItem>, widthPx: Int): Bitmap =
        withContext(context) { renderNow(page, elements, widthPx) }

    /** As [render], for callers already on [context]. */
    fun renderNow(page: Page, elements: List<PageItem>, widthPx: Int): Bitmap {
        val width = max(1, widthPx)
        val scale = width / page.size.width
        val height = max(1, (page.size.height * scale).roundToInt())
        val bitmap = createBitmap(width, height)
        val canvas = Canvas(bitmap)
        canvas.scale(scale, scale)
        val background = page.pdf?.let { pdfPages.renderBlocking(it, width) }
        painter.drawBackground(canvas, page, background, max(PagePainter.RULE_WIDTH, 1f / scale))
        matrix.setScale(scale, scale)
        painter.drawInk(canvas, page, elements, 0, elements.size, matrix)
        return bitmap
    }
}
