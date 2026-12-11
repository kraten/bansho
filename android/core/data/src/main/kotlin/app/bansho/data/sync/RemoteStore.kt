package app.bansho.data.sync

import app.bansho.data.sync.drive.DriveSpace
import java.io.File
import java.io.IOException

/** One file in a [RemoteStore]. */
data class RemoteFile(val name: String, val size: Long)

/** The file asked for is not in the store, or no longer. */
class RemoteMissingException(name: String) : IOException("$name is not in the store")

/** The store refused because the person's storage is full. */
class RemoteFullException(message: String) : IOException(message)

/** The store needs the person to sign in again, or to grant access again. */
class RemoteAuthException(message: String) : IOException(message)

/**
 * Where a library syncs: a flat set of named files, as
 * `docs/spec/sync-format.md` describes. Google Drive's app data folder is
 * one; a test keeps one in memory.
 *
 * Every call does its own input and output and may throw an [IOException].
 */
interface RemoteStore {
    /** Every file in the store. It may lag behind a file written a moment ago. */
    suspend fun list(): List<RemoteFile>

    /** The bytes of the file named [name]. Throws [RemoteMissingException] when there is none. */
    suspend fun read(name: String): ByteArray

    /** Writes the file named [name], replacing the one of that name if there is one. */
    suspend fun write(name: String, bytes: ByteArray)

    /** Writes a copy of [source] as [name]. Large files are streamed, not held in memory. */
    suspend fun upload(name: String, source: File)

    /** Copies the file named [name] into [target]. Throws [RemoteMissingException] when there is none. */
    suspend fun download(name: String, target: File)

    /** Removes the file named [name]. Nothing happens when there is none. */
    suspend fun delete(name: String)
}

/** A store that can say how full the person's storage is. */
interface SpaceReporter {
    suspend fun space(): DriveSpace?
}
