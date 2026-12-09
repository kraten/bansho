package app.bansho.pictures

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.util.Log
import android.util.LruCache
import androidx.core.graphics.scale
import app.bansho.data.BlobStore
import app.bansho.data.PictureImporter
import app.bansho.model.ImageElement

/** Where pictures placed on pages come from. An interface so tests can stand in for the real files. */
interface PictureSource {
    /**
     * The picture stored under [hash], decoded small enough to keep in memory,
     * or null when there is no such picture or it cannot be read. Reads
     * storage the first time; call it off the main thread.
     */
    fun bitmap(hash: String): Bitmap?

    /** The picture if it has been decoded already, without reading storage. */
    fun cached(hash: String): Bitmap?

    companion object {
        /** No pictures at all. */
        val NONE = object : PictureSource {
            override fun bitmap(hash: String): Bitmap? = null

            override fun cached(hash: String): Bitmap? = null
        }
    }
}

/**
 * The pictures on pages, read from the blob store and kept decoded while
 * there is room. A picture is decoded at most [MAX_SIDE] pixels along its
 * longer side: sharp on any tablet screen and in an exported PDF, and never
 * the hundred megabytes a camera photograph would take in full.
 */
class PictureShelf(private val blobs: BlobStore) : PictureSource {
    private val decoded = object : LruCache<String, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    override fun cached(hash: String): Bitmap? = decoded.get(hash)

    override fun bitmap(hash: String): Bitmap? {
        decoded.get(hash)?.let { return it }
        // A hash comes out of a stored note. Only a well-formed one is ever turned into a file name.
        if (!ImageElement.isValidHash(hash)) return null
        val file = blobs.file(hash)
        if (!file.isFile) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val options = BitmapFactory.Options().apply {
                inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight)
            }
            val bitmap = BitmapFactory.decodeFile(file.path, options) ?: return null
            val fitted = upright(fit(bitmap), PictureImporter.quarterTurns(file))
            decoded.put(hash, fitted)
            fitted
        } catch (failure: OutOfMemoryError) {
            Log.w(TAG, "Picture $hash is too large to show", failure)
            null
        }
    }

    private fun upright(bitmap: Bitmap, quarterTurns: Int): Bitmap {
        if (quarterTurns == 0) return bitmap
        val turn = Matrix().apply { setRotate(90f * quarterTurns) }
        val turned = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, turn, true)
        if (turned !== bitmap) bitmap.recycle()
        return turned
    }

    private fun fit(bitmap: Bitmap): Bitmap {
        val longer = maxOf(bitmap.width, bitmap.height)
        if (longer <= MAX_SIDE) return bitmap
        val scale = MAX_SIDE.toFloat() / longer
        val fitted = bitmap.scale(
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
        )
        if (fitted !== bitmap) bitmap.recycle()
        return fitted
    }

    companion object {
        /** Longest side, in pixels, a picture is kept at. */
        const val MAX_SIDE = 2048
        private const val CACHE_BYTES = 96 * 1024 * 1024
        private const val TAG = "BanshoPictures"

        /** The largest power of two that still leaves the picture at least [MAX_SIDE] along its longer side. */
        fun sampleSize(width: Int, height: Int): Int {
            var sample = 1
            while (maxOf(width, height) / (sample * 2) >= MAX_SIDE) sample *= 2
            return sample
        }
    }
}
