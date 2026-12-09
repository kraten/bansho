package app.bansho.data

import android.content.Context
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.room.withTransaction
import app.bansho.data.db.BanshoDatabase
import app.bansho.data.db.BlobRow
import app.bansho.data.db.NotebookRow
import app.bansho.model.Ids
import app.bansho.model.Notebook
import app.bansho.model.OrderKey
import app.bansho.model.Page
import app.bansho.model.PageSize
import app.bansho.model.Paper
import app.bansho.model.PaperTemplate
import app.bansho.model.PaperTone
import app.bansho.model.PdfRef
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Turns a PDF the user picked into a notebook whose pages use the PDF pages as
 * their background.
 *
 * A PDF is untrusted input. It is size-capped while being copied, checked for
 * the PDF signature before the system parser sees it, and every failure of that
 * parser is caught and reported as a plain reason instead of crashing the app.
 */
class PdfImporter(
    private val context: Context,
    private val db: BanshoDatabase,
    private val stamps: Stamps,
    private val blobs: BlobStore,
) {
    enum class Failure { TOO_LARGE, PROTECTED, NOT_A_PDF, EMPTY, TOO_MANY_PAGES, UNREADABLE }

    sealed interface Result {
        data class Imported(val notebook: Notebook, val pageCount: Int) : Result
        data class Failed(val reason: Failure) : Result
    }

    suspend fun import(uri: Uri, folderId: String?, cover: Int, fallbackTitle: String): Result =
        withContext(Dispatchers.IO) {
            val stored = try {
                val stream = context.contentResolver.openInputStream(uri)
                    ?: return@withContext Result.Failed(Failure.UNREADABLE)
                stream.use { blobs.put(it) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (tooLarge: BlobTooLargeException) {
                return@withContext Result.Failed(Failure.TOO_LARGE)
            } catch (unreadable: IOException) {
                return@withContext Result.Failed(Failure.UNREADABLE)
            } catch (denied: SecurityException) {
                return@withContext Result.Failed(Failure.UNREADABLE)
            }

            val file = blobs.file(stored.hash)
            val alreadyKnown = db.blobs().find(stored.hash) != null
            val sizes = when (val outcome = readPageSizes(file)) {
                is PageSizes.Read -> outcome.sizes
                is PageSizes.Failed -> {
                    if (!alreadyKnown) blobs.delete(stored.hash)
                    return@withContext Result.Failed(outcome.reason)
                }
            }

            val now = stamps.now()
            val title = LibraryRepository.cleanTitle(displayName(uri) ?: fallbackTitle, fallbackTitle)
            val paper = Paper(PaperTemplate.BLANK, PaperTone.WHITE)
            val notebook = NotebookRow(
                id = Ids.next(now),
                folderId = folderId,
                title = title,
                cover = cover,
                template = paper.template.id,
                tone = paper.tone.id,
                pageWidth = sizes.first().width,
                pageHeight = sizes.first().height,
                favorite = false,
                createdAt = now,
                openedAt = now,
                contentAt = now,
                trashedAt = null,
                stamp = stamps.next(),
            )
            var key = OrderKey.FIRST
            val pages = sizes.mapIndexed { index, size ->
                if (index > 0) key = OrderKey.after(key)
                Page(
                    id = Ids.next(now),
                    notebookId = notebook.id,
                    orderKey = key,
                    size = size,
                    paper = paper,
                    pdf = PdfRef(stored.hash, index),
                )
            }
            db.withTransaction {
                db.blobs().upsert(BlobRow(stored.hash, stored.size, PDF_MIME, now))
                db.notebooks().upsert(notebook)
                pages.chunked(LibraryRepository.WRITE_CHUNK).forEach { chunk ->
                    db.pages().upsertAll(chunk.map { it.toRow(stamps.next()) })
                }
            }
            Result.Imported(notebook.toModel(), pages.size)
        }

    private sealed interface PageSizes {
        data class Read(val sizes: List<PageSize>) : PageSizes
        data class Failed(val reason: Failure) : PageSizes
    }

    private fun readPageSizes(file: File): PageSizes {
        if (!hasPdfSignature(file)) return PageSizes.Failed(Failure.NOT_A_PDF)
        return try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    val count = renderer.pageCount
                    when {
                        count <= 0 -> PageSizes.Failed(Failure.EMPTY)
                        count > MAX_PAGES -> PageSizes.Failed(Failure.TOO_MANY_PAGES)
                        else -> PageSizes.Read(
                            List(count) { index ->
                                renderer.openPage(index).use { page ->
                                    PageSize(
                                        page.width.toFloat().coerceIn(PageSize.MIN_SIDE, PageSize.MAX_SIDE),
                                        page.height.toFloat().coerceIn(PageSize.MIN_SIDE, PageSize.MAX_SIDE),
                                    )
                                }
                            },
                        )
                    }
                }
            }
        } catch (protected: SecurityException) {
            // The platform renderer reports password-protected files this way.
            PageSizes.Failed(Failure.PROTECTED)
        } catch (damaged: IOException) {
            PageSizes.Failed(Failure.UNREADABLE)
        } catch (damaged: IllegalStateException) {
            PageSizes.Failed(Failure.UNREADABLE)
        } catch (damaged: IllegalArgumentException) {
            PageSizes.Failed(Failure.UNREADABLE)
        }
    }

    /** The "%PDF-" marker must appear near the start of a real PDF. */
    private fun hasPdfSignature(file: File): Boolean = try {
        val head = ByteArray(SIGNATURE_WINDOW)
        val read = file.inputStream().use { it.read(head) }
        if (read < PDF_SIGNATURE.size) {
            false
        } else {
            (0..read - PDF_SIGNATURE.size).any { start ->
                PDF_SIGNATURE.indices.all { head[start + it] == PDF_SIGNATURE[it] }
            }
        }
    } catch (unreadable: IOException) {
        false
    }

    /** The file's name without its extension, or null when the provider gives none. */
    private fun displayName(uri: Uri): String? {
        val name = try {
            context.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
                }
        } catch (failure: RuntimeException) {
            // Providers are third-party code and may throw anything here.
            null
        } ?: return null
        val withoutExtension = name.substringBeforeLast('.', missingDelimiterValue = name)
        return withoutExtension.ifBlank { name }.takeIf { it.isNotBlank() }
    }

    companion object {
        const val PDF_MIME = "application/pdf"
        const val MAX_PAGES = 3000
        private const val SIGNATURE_WINDOW = 1024
        private val PDF_SIGNATURE = "%PDF-".toByteArray(Charsets.US_ASCII)
    }
}
