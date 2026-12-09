package app.bansho.data

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Thrown when an incoming file is larger than the store accepts. */
class BlobTooLargeException(val limitBytes: Long) :
    IOException("file is larger than the $limitBytes byte limit")

/**
 * Content-addressed file storage for imported PDFs and images.
 *
 * A file is stored once under the SHA-256 of its bytes, so importing the same
 * textbook into two notebooks costs no extra space, and a file can later be
 * uploaded or fetched by hash with nothing else to keep in step.
 */
class BlobStore(root: () -> File) {

    constructor(root: File) : this({ root })

    /** Found on first use, which is always off the main thread, so that asking for it never stalls a frame. */
    private val root: File by lazy(root)

    data class Stored(val hash: String, val size: Long)

    /**
     * Copies [input] into the store and returns its hash. The stream is read
     * once; it is hashed and size-checked while it is being written to a
     * temporary file, which is only moved into place when complete.
     */
    suspend fun put(input: InputStream, maxBytes: Long = DEFAULT_MAX_BYTES): Stored =
        withContext(Dispatchers.IO) {
            val incoming = File(root, "incoming").apply { mkdirs() }
            val temp = File.createTempFile("blob", ".part", incoming)
            try {
                val digest = MessageDigest.getInstance("SHA-256")
                var total = 0L
                temp.outputStream().use { out ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > maxBytes) throw BlobTooLargeException(maxBytes)
                        digest.update(buffer, 0, read)
                        out.write(buffer, 0, read)
                    }
                    out.fd.sync()
                }
                val hash = digest.digest().joinToString("") { "%02x".format(it) }
                val target = file(hash)
                if (target.exists()) {
                    temp.delete()
                } else {
                    target.parentFile?.mkdirs()
                    if (!temp.renameTo(target)) throw IOException("could not store blob $hash")
                }
                Stored(hash, total)
            } catch (failure: Throwable) {
                temp.delete()
                throw failure
            }
        }

    /** Where the bytes for [hash] live. The file may not exist. */
    fun file(hash: String): File {
        require(isValidHash(hash)) { "not a blob hash" }
        return File(File(root, hash.substring(0, 2)), hash)
    }

    fun exists(hash: String): Boolean = isValidHash(hash) && file(hash).isFile

    suspend fun delete(hash: String): Boolean = withContext(Dispatchers.IO) {
        isValidHash(hash) && file(hash).delete()
    }

    /** Removes half-written files left by an import that was interrupted. */
    suspend fun clearIncoming() = withContext(Dispatchers.IO) {
        File(root, "incoming").listFiles()?.forEach { it.delete() }
    }

    companion object {
        /** Largest single file accepted: 512 MB. */
        const val DEFAULT_MAX_BYTES = 512L * 1024 * 1024
        private const val BUFFER_SIZE = 64 * 1024

        /**
         * Hashes become file names, so anything that is not exactly 64 lower
         * case hex digits is refused before it can touch the file system.
         */
        fun isValidHash(hash: String): Boolean =
            hash.length == 64 && hash.all { it in '0'..'9' || it in 'a'..'f' }
    }
}
