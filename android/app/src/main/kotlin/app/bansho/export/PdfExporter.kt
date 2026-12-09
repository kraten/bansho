package app.bansho.export

import android.content.Context
import android.content.Intent
import android.graphics.Matrix
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import app.bansho.data.DocumentRepository
import app.bansho.ink.PageItems
import app.bansho.ink.PagePainter
import app.bansho.ink.PdfPageCache
import app.bansho.model.Notebook
import app.bansho.model.Page
import java.io.File
import java.io.IOException
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Writes a notebook out as a PDF.
 *
 * Handwriting, shapes, stickers and paper ruling are written as vectors, so they stay
 * sharp at any zoom and the file stays small. Pages that sit on an imported
 * PDF are a known limit of this first version: their background is written as
 * an image, because the platform cannot yet copy original PDF pages across.
 * The image resolution is chosen so that a long document still fits in memory.
 */
internal class PdfExporter(
    private val context: Context,
    private val documents: DocumentRepository,
    private val pdfPages: PdfPageCache,
    private val items: PageItems,
) {
    sealed interface Result {
        /** @property reducedQuality true when imported pages had to be written below full resolution. */
        data class Done(val file: File, val pages: Int, val reducedQuality: Boolean) : Result

        /** The document has too many imported pages to export in this version. */
        data object TooLarge : Result

        data object Failed : Result
    }

    suspend fun export(notebook: Notebook, onProgress: (done: Int, total: Int) -> Unit): Result =
        withContext(Dispatchers.IO) {
            val pages = documents.pages(notebook.id)
            if (pages.isEmpty()) return@withContext Result.Failed

            val imageScale = imageScaleFor(pages) ?: return@withContext Result.TooLarge
            val painter = PagePainter()
            val identity = Matrix()
            val document = PdfDocument()
            try {
                pages.forEachIndexed { index, page ->
                    ensureActive()
                    val info = PdfDocument.PageInfo.Builder(
                        ceil(page.size.width).toInt(),
                        ceil(page.size.height).toInt(),
                        index + 1,
                    ).create()
                    val sheet = document.startPage(info)
                    val canvas = sheet.canvas
                    val background = page.pdf?.let { ref ->
                        pdfPages.renderBlocking(ref, max(1, (page.size.width * imageScale).toInt()))
                    }
                    val ink = documents.elements(page.id).mapNotNull(items::create)
                    painter.drawBackground(canvas, page, background, PagePainter.RULE_WIDTH)
                    painter.drawInk(canvas, page, ink, 0, ink.size, identity)
                    document.finishPage(sheet)
                    withContext(Dispatchers.Main) { onProgress(index + 1, pages.size) }
                }
                val directory = File(context.cacheDir, EXPORT_DIRECTORY).apply { mkdirs() }
                // One export at a time is kept; older ones have been handed off already.
                directory.listFiles()?.forEach { it.delete() }
                val file = File(directory, fileName(notebook.title))
                file.outputStream().use(document::writeTo)
                Result.Done(file, pages.size, reducedQuality = imageScale < FULL_IMAGE_SCALE)
            } catch (failure: IOException) {
                Result.Failed
            } catch (failure: OutOfMemoryError) {
                Result.TooLarge
            } finally {
                document.close()
            }
        }

    /** An intent that offers the exported file to other apps. Looking the file up reads the disk. */
    suspend fun shareIntent(file: File): Intent = withContext(Dispatchers.IO) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = android.content.ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        Intent.createChooser(send, null)
    }

    /**
     * The resolution, in pixels per point, at which imported pages are written.
     * All their bitmaps are alive until the file is written, so the scale is
     * lowered until they fit the memory budget. Null when even the lowest
     * acceptable scale does not fit.
     */
    private fun imageScaleFor(pages: List<Page>): Float? {
        val area = pages.filter { it.pdf != null }.sumOf { (it.size.width * it.size.height).toDouble() }
        if (area <= 0.0) return FULL_IMAGE_SCALE
        val fitting = sqrt(IMAGE_BUDGET_BYTES / (area * BYTES_PER_PIXEL)).toFloat()
        if (fitting < MIN_IMAGE_SCALE) return null
        return min(FULL_IMAGE_SCALE, fitting)
    }

    private fun fileName(title: String): String {
        val safe = title
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ")
            .trim()
            .take(MAX_NAME_LENGTH)
            .trim('.', ' ')
            .ifEmpty { "Notebook" }
        return "$safe.pdf"
    }

    private companion object {
        const val EXPORT_DIRECTORY = "exports"
        const val MAX_NAME_LENGTH = 80

        /** 2 pixels per point is 144 dpi: clean on screen and in print. */
        const val FULL_IMAGE_SCALE = 2f

        /** Below about 100 dpi text in an imported page stops being pleasant to read. */
        const val MIN_IMAGE_SCALE = 1.4f
        const val IMAGE_BUDGET_BYTES = 420.0 * 1024 * 1024
        const val BYTES_PER_PIXEL = 4
    }
}
