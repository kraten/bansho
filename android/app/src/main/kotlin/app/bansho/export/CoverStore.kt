package app.bansho.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import androidx.compose.runtime.mutableStateMapOf
import app.bansho.data.BlobStore
import app.bansho.data.DocumentRepository
import app.bansho.ink.PageItems
import app.bansho.ink.pictureFile
import app.bansho.ui.library.CoverSource
import java.io.File
import java.io.IOException
import kotlinx.coroutines.withContext

/**
 * Cover images for the library: a picture of each notebook's first page.
 *
 * A cover is made the first time it is asked for and whenever the notebook has
 * changed since, then kept as a small file in the cache directory. If the
 * system clears the cache the covers simply get made again. A cover made while
 * a picture or PDF on it has yet to arrive from another device is not kept as
 * a file, and is made again when that arrives.
 */
internal class CoverStore(
    private val context: Context,
    private val documents: DocumentRepository,
    private val rasterizer: PageRasterizer,
    private val items: PageItems,
    private val blobs: BlobStore,
) : CoverSource {
    /** Found on first use, off the main thread. */
    private val directory by lazy { File(context.cacheDir, "covers") }
    private val memory = object : LruCache<String, Bitmap>(MEMORY_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    /** The files each cover was last made without. Touched only on the rasterizer's thread. */
    private val lacking = HashMap<String, Set<String>>()
    private val versions = mutableStateMapOf<String, Int>()

    override fun version(notebookId: String): Int = versions[notebookId] ?: 0

    /** Pictures and PDFs have arrived from another device: covers made without them are to be made again. */
    suspend fun filesArrived(hashes: Set<String>) {
        val stale = withContext(rasterizer.context) {
            val ids = lacking.filterValues { files -> files.any(hashes::contains) }.keys.toSet()
            lacking -= ids
            memory.snapshot().keys.filter { it.substringBefore('@') in ids }.forEach(memory::remove)
            ids
        }
        for (id in stale) versions[id] = version(id) + 1
    }

    /** A cover already in memory, without doing any work. Main thread safe. */
    override fun cached(notebookId: String, contentAt: Long): Bitmap? = memory.get(key(notebookId, contentAt))

    /**
     * The cover for a notebook as of [contentAt], or null when the notebook
     * has no page to show.
     */
    override suspend fun load(notebookId: String, contentAt: Long): Bitmap? {
        val key = key(notebookId, contentAt)
        memory.get(key)?.let { return it }
        return withContext(rasterizer.context) {
            memory.get(key)?.let { return@withContext it }
            val file = File(directory, "$notebookId.jpg")
            val fresh = file.isFile && file.lastModified() >= contentAt
            val bitmap = (if (fresh) BitmapFactory.decodeFile(file.path) else null) ?: render(notebookId, file)
            if (bitmap != null) memory.put(key, bitmap)
            bitmap
        }
    }

    private suspend fun render(notebookId: String, file: File): Bitmap? {
        val page = documents.pages(notebookId).firstOrNull() ?: return null
        val elements = documents.elements(page.id)
        // Looked for before drawing: a file that lands meanwhile costs one drawing too many, never one too few.
        val missing = (elements.mapNotNull { it.pictureFile } + listOfNotNull(page.pdf?.blobHash))
            .filterNotTo(HashSet(), blobs::exists)
        val bitmap = rasterizer.renderNow(page, elements.mapNotNull(items::create), COVER_WIDTH)
        if (missing.isNotEmpty()) {
            lacking[notebookId] = missing
            return bitmap
        }
        lacking -= notebookId
        try {
            directory.mkdirs()
            val temp = File(directory, "$notebookId.tmp")
            temp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
            if (!temp.renameTo(file)) temp.delete()
        } catch (failure: IOException) {
            // The cover is still shown from memory; it just is not kept.
            Log.w(TAG, "Could not store cover", failure)
        }
        return bitmap
    }

    /** Removes the stored cover of a notebook that no longer exists. */
    fun forget(notebookId: String) {
        File(directory, "$notebookId.jpg").delete()
    }

    private fun key(notebookId: String, contentAt: Long) = "$notebookId@$contentAt"

    private companion object {
        const val TAG = "BanshoCovers"
        const val COVER_WIDTH = 420
        const val JPEG_QUALITY = 88
        const val MEMORY_BYTES = 24 * 1024 * 1024
    }
}
