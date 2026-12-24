package app.bansho.data.linked

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.core.net.toUri
import app.bansho.data.db.BanshoDatabase
import app.bansho.model.folder.FolderLayout
import app.bansho.model.folder.FolderTree
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The folder the user linked, if any, kept in step with the library.
 *
 * Whenever the library changes, the copy in the folder is brought up to date
 * a moment later. While the app is on screen, the folder's inbox is looked at
 * every few seconds, and what has arrived there is brought in. Nothing here
 * runs when no folder is linked.
 *
 * @param open reaches a linked folder; tests hand in a folder on disk.
 * @param hasAccess whether the app may still write to the folder.
 */
class LinkedFolder(
    private val context: Context,
    private val db: BanshoDatabase,
    private val sync: FolderSync,
    private val scope: CoroutineScope,
    private val stateFile: File = File(context.filesDir, STATE_FILE),
    private val open: (Uri) -> FolderTree = { DocumentTree(context.contentResolver, it) },
    private val hasAccess: (Uri) -> Boolean = { uri ->
        context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
    },
    private val wallClock: () -> Long = System::currentTimeMillis,
) {
    enum class Activity { IDLE, COPYING, BRINGING_IN }

    enum class Problem {
        /** The folder is gone, or the app may no longer write to it. */
        NO_ACCESS,

        /** Writing or reading failed. It is tried again with the next change. */
        FAILED,
    }

    data class Status(
        val folderName: String? = null,
        val activity: Activity = Activity.IDLE,
        /** When the folder was last brought fully up to date. */
        val lastSync: Long? = null,
        val problem: Problem? = null,
    ) {
        val linked: Boolean get() = folderName != null
    }

    private class Link(val uri: Uri, val name: String, val state: SyncState)

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    private val _incoming = MutableSharedFlow<Incoming>(extraBufferCapacity = 16)

    /** What arrived from the folder, as it is brought in, so an open notebook can show it. */
    val incoming: SharedFlow<Incoming> = _incoming.asSharedFlow()

    private val mutex = Mutex()
    private var link: Link? = null
    private var tree: FolderTree? = null

    /** Reads which folder is linked and starts following the library. Call once. */
    @OptIn(FlowPreview::class)
    fun start() {
        scope.launch(Dispatchers.IO) {
            mutex.withLock { link = readState() }
            link?.let { _status.value = Status(folderName = it.name) }
            db.invalidationTracker.createFlow(*TABLES, emitInitialState = true)
                .debounce(SETTLE_MILLIS)
                .collect { if (link != null) cycle() }
        }
    }

    /**
     * Links the folder at [uri], which the user has just picked, in place of any
     * other. What is already in it, from an earlier install for instance, is
     * brought in, and then the whole library is copied there.
     */
    fun link(uri: Uri) {
        scope.launch(Dispatchers.IO) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            } catch (refused: SecurityException) {
                Log.w(TAG, "The folder cannot be kept", refused)
                _status.update { it.copy(problem = Problem.NO_ACCESS) }
                return@launch
            }
            mutex.withLock {
                val previous = link
                link = Link(uri, displayName(uri), SyncState())
                tree = null
                writeState()
                if (previous != null && previous.uri != uri) release(previous.uri)
            }
            _status.value = Status(folderName = link?.name, activity = Activity.COPYING)
            cycle(restore = true)
        }
    }

    /** Stops keeping the folder in step. What is in it stays there. */
    fun unlink() {
        scope.launch(Dispatchers.IO) {
            mutex.withLock {
                val previous = link ?: return@withLock
                link = null
                tree = null
                stateFile.delete()
                release(previous.uri)
            }
            _status.value = Status()
        }
    }

    /**
     * Looks in the inbox every few seconds for as long as the caller keeps this
     * running: while the app is on screen.
     */
    suspend fun watch() {
        while (true) {
            if (link != null && inboxHasChanges()) cycle()
            delay(POLL_MILLIS)
        }
    }

    /** Brings the folder up to date now. */
    suspend fun syncNow() = cycle()

    /** What came from another device and has yet to reach the copy. */
    private var pending = Incoming()

    /**
     * Copies what another device sent at once. Its rows can carry stamps older
     * than any this copy has seen, so they are named, not found by their stamps.
     */
    fun include(incoming: Incoming) {
        if (incoming.isEmpty) return
        synchronized(this) { pending += incoming }
        scope.launch(Dispatchers.IO) {
            // Files come one after another: a pass that has just run may have copied this one with the rest.
            val waiting = synchronized(this@LinkedFolder) { !pending.isEmpty }
            if (link != null && waiting) cycle()
        }
    }

    private suspend fun inboxHasChanges(): Boolean = withContext(Dispatchers.IO) {
        if (mutex.isLocked) return@withContext false
        mutex.withLock {
            val current = link ?: return@withLock false
            try {
                treeFor(current).list(listOf(FolderLayout.INBOX)).any { !it.directory && it.name.endsWith(".json") }
            } catch (failure: Exception) {
                // Reported by the next full pass, which runs with the next change.
                false
            }
        }
    }

    /** Brings in the inbox, then writes what changed: one full pass, one at a time. */
    private suspend fun cycle(restore: Boolean = false) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = link ?: return@withLock
            if (!hasAccess(current.uri)) {
                _status.update { it.copy(problem = Problem.NO_ACCESS, activity = Activity.IDLE) }
                return@withLock
            }
            val first = current.state.watermark == 0L
            try {
                val folder = treeFor(current)
                val (incoming, applied) = if (restore) sync.restore(folder) else sync.bringIn(folder)
                if (!incoming.isEmpty && !first) _status.update { it.copy(activity = Activity.BRINGING_IN) }
                val also = synchronized(this@LinkedFolder) { pending.also { pending = Incoming() } }
                val state = try {
                    sync.push(folder, current.state, incoming + also)
                } catch (failure: Exception) {
                    synchronized(this@LinkedFolder) { pending += also }
                    throw failure
                }
                sync.clearInbox(folder, applied)
                link = Link(current.uri, current.name, state)
                writeState()
                _status.value = Status(folderName = current.name, lastSync = wallClock())
                if (!incoming.isEmpty) _incoming.emit(incoming)
            } catch (refused: SecurityException) {
                Log.w(TAG, "The linked folder refused access", refused)
                tree = null
                _status.update { it.copy(problem = Problem.NO_ACCESS, activity = Activity.IDLE) }
            } catch (failure: IOException) {
                Log.w(TAG, "Keeping the linked folder in step failed", failure)
                tree = null
                _status.update { it.copy(problem = Problem.FAILED, activity = Activity.IDLE) }
            } catch (failure: IllegalStateException) {
                Log.w(TAG, "Keeping the linked folder in step failed", failure)
                tree = null
                _status.update { it.copy(problem = Problem.FAILED, activity = Activity.IDLE) }
            } catch (failure: IllegalArgumentException) {
                Log.w(TAG, "Keeping the linked folder in step failed", failure)
                tree = null
                _status.update { it.copy(problem = Problem.FAILED, activity = Activity.IDLE) }
            }
        }
    }

    private fun treeFor(current: Link): FolderTree = tree ?: open(current.uri).also { tree = it }

    private fun release(uri: Uri) {
        try {
            context.contentResolver.releasePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (notHeld: SecurityException) {
            // Already gone: nothing to give back.
        }
    }

    /** The folder's name as the user sees it in the picker. */
    private fun displayName(uri: Uri): String {
        val fallback = uri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')?.ifEmpty { null } ?: "Folder"
        return try {
            val document = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
            context.contentResolver.query(document, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null } ?: fallback
        } catch (failure: Exception) {
            fallback
        }
    }

    // ---- What is kept on the device -----------------------------------------------------

    private fun writeState() {
        val current = link ?: return
        val json = buildJsonObject {
            put("uri", current.uri.toString())
            put("name", current.name)
            put("watermark", current.state.watermark.toString())
            put("dirs", JsonObject(current.state.dirs.mapValues { JsonPrimitive(it.value) }))
        }
        val temp = File(stateFile.parentFile, "${stateFile.name}.part")
        temp.writeText(json.toString())
        if (!temp.renameTo(stateFile)) {
            stateFile.writeText(json.toString())
            temp.delete()
        }
    }

    private fun readState(): Link? {
        if (!stateFile.isFile) return null
        return try {
            val json = Json.parseToJsonElement(stateFile.readText()) as? JsonObject ?: return null
            val uri = json["uri"]?.jsonPrimitive?.content ?: return null
            val name = json["name"]?.jsonPrimitive?.content ?: "Folder"
            val watermark = json["watermark"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
            val dirs = (json["dirs"] as? JsonObject)?.mapValues { it.value.jsonPrimitive.content }.orEmpty()
            Link(uri.toUri(), name, SyncState(watermark, dirs))
        } catch (damaged: SerializationException) {
            null
        } catch (damaged: IllegalArgumentException) {
            null
        }
    }

    private companion object {
        const val TAG = "BanshoLinked"
        const val STATE_FILE = "linked-folder.json"
        val TABLES = arrayOf("folders", "notebooks", "pages", "elements")

        /** How long the library must be still before its copy is written. */
        const val SETTLE_MILLIS = 1_500L

        /** How often the inbox is looked at while the app is on screen. */
        const val POLL_MILLIS = 3_000L
    }
}
