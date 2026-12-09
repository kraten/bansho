// The platform's reader of picture tags is the one the support library mends for systems older than
// Android 10, and this app needs Android 10 or later.
@file:SuppressLint("ExifInterface")

package app.bansho.data

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import app.bansho.data.db.BanshoDatabase
import app.bansho.data.db.BlobRow
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Brings a picture the user picked into the blob store, so it can be placed
 * on a page.
 *
 * A picture is untrusted input. It is size-capped while being copied, and the
 * system decoder only ever reads its header here; one that will not decode
 * is refused and its file removed again.
 */
class PictureImporter(
    private val context: Context,
    private val db: BanshoDatabase,
    private val stamps: Stamps,
    private val blobs: BlobStore,
) {
    enum class Failure { TOO_LARGE, NOT_A_PICTURE, UNREADABLE }

    sealed interface Result {
        /** Stored under [hash]; [width] and [height] are its pixels, as it stands upright. */
        data class Imported(val hash: String, val width: Int, val height: Int) : Result

        data class Failed(val reason: Failure) : Result
    }

    suspend fun import(uri: Uri): Result = withContext(Dispatchers.IO) {
        val stored = try {
            val stream = context.contentResolver.openInputStream(uri)
                ?: return@withContext Result.Failed(Failure.UNREADABLE)
            stream.use { blobs.put(it, MAX_BYTES) }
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
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val mime = bounds.outMimeType
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || mime == null || !mime.startsWith("image/")) {
            if (!alreadyKnown) blobs.delete(stored.hash)
            return@withContext Result.Failed(Failure.NOT_A_PICTURE)
        }
        if (!alreadyKnown) db.blobs().upsert(BlobRow(stored.hash, stored.size, mime, stamps.now()))
        // A camera often stores a photograph on its side and says so in a tag; it stands upright here.
        val turned = quarterTurns(file) % 2 == 1
        Result.Imported(
            hash = stored.hash,
            width = if (turned) bounds.outHeight else bounds.outWidth,
            height = if (turned) bounds.outWidth else bounds.outHeight,
        )
    }

    companion object {
        /** Largest picture accepted: 40 MB, far beyond any photograph. */
        const val MAX_BYTES = 40L * 1024 * 1024

        /**
         * How many quarter turns clockwise a picture's own tag says it must be
         * given to stand upright: 0 to 3. A picture without the tag, or one
         * whose tag cannot be read, needs none.
         */
        fun quarterTurns(file: File): Int = try {
            when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 1
                ExifInterface.ORIENTATION_ROTATE_180, ExifInterface.ORIENTATION_FLIP_VERTICAL -> 2
                ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 3
                else -> 0
            }
        } catch (unreadable: IOException) {
            0
        }
    }
}
