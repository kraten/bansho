package app.bansho.data.sync

import android.util.Log
import app.bansho.data.db.BanshoDatabase
import app.bansho.data.linked.Incoming
import app.bansho.data.sync.drive.DriveSpace
import app.bansho.model.Ids
import app.bansho.model.sync.UnsupportedStoreException
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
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
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * Where the library syncs to, if anywhere, and how that is going.
 *
 * Nothing here goes online until the person connects an account. Once they
 * have, it syncs a few seconds after each change, every minute while the app
 * is on screen, when asked, and from the background now and then (see
 * [syncInBackground]). Pictures and PDFs move only on an unmetered connection
 * unless the person asked for the sync.
 *
 * @param open the store of an account: the app hands in Google Drive's.
 * @param seed settings this device had chosen before it synced, recorded before each first sync of a run.
 * @param metered whether the connection now costs the person by the byte.
 */
class CloudSync(
    private val db: BanshoDatabase,
    private val engine: SyncEngine,
    private val settings: SyncedSettings,
    private val scope: CoroutineScope,
    private val stateFile: File,
    private val open: (account: String) -> RemoteStore,
    private val seed: suspend () -> Map<String, String> = { emptyMap() },
    private val metered: () -> Boolean = { false },
    private val wallClock: () -> Long = System::currentTimeMillis,
) {
    enum class Problem {
        /** Google wants the person to sign in again, or Bansho lost its access. */
        SIGN_IN,

        /** No connection. Tried again later. */
        OFFLINE,

        /** The person's Google storage is full. */
        FULL,

        /** Another device synced with a newer Bansho, which this one must be updated to read. */
        UPDATE,

        /** Something else failed. Tried again later. */
        FAILED,
    }

    /**
     * @property account the connected account, null when none is.
     * @property waitingFiles pictures and PDFs waiting for an unmetered connection.
     * @property space how full the account's storage is, when known.
     */
    data class Status(
        val account: String? = null,
        val syncing: Boolean = false,
        val progress: Progress? = null,
        val lastSync: Long? = null,
        val problem: Problem? = null,
        val waitingFiles: Int = 0,
        val space: DriveSpace? = null,
    ) {
        val connected: Boolean get() = account != null
    }

    /** What is kept on the device between runs. */
    private data class Saved(
        val cloud: CloudState,
        val connected: Boolean,
        val lastSync: Long?,
    )

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    private val _incoming = MutableSharedFlow<Incoming>(extraBufferCapacity = 16)

    /**
     * What arrived from other devices, as it is brought in, for an open notebook, the library's covers, the linked
     * folder and the settings: more than once in a sync that fetches files, and from a sync that then fails too.
     */
    val incoming: SharedFlow<Incoming> = _incoming.asSharedFlow()

    private val mutex = Mutex()
    private val stateLock = Any()
    private var saved: Saved = Saved(CloudState(Ids.next()), connected = false, lastSync = null)
    private var store: RemoteStore? = null
    private var seeded = false

    @Volatile
    private var shared: Boolean = false
    private val loaded = CompletableDeferred<Unit>()

    /** True once some account has ever been connected: deletions must then be kept for other devices. */
    suspend fun isShared(): Boolean {
        loaded.await()
        return shared
    }

    /**
     * Reads what is kept and follows the library. Call once, early: before
     * anything purges, since [shared] decides what housekeeping may remove.
     */
    @OptIn(FlowPreview::class)
    fun start() {
        scope.launch(Dispatchers.IO) {
            try {
                readState()?.let { saved = it }
            } catch (unreadable: IOException) {
                Log.w(TAG, "The sync state could not be read", unreadable)
            } finally {
                shared = saved.cloud.account != null
                loaded.complete(Unit)
            }
            if (saved.connected) _status.value = Status(account = saved.cloud.account, lastSync = saved.lastSync)
            if (saved.connected) cycle(manual = false)
            db.invalidationTracker.createFlow(*TABLES, emitInitialState = false)
                .debounce(SETTLE_MILLIS)
                .collect { if (saved.connected && db.sync().dirtyCount() > 0) cycle(manual = false) }
        }
    }

    /**
     * Connects [account], which the person has just granted access to. A
     * different account from the last one is a different store: everything
     * this device holds is sent to it, merged with what is already there.
     */
    fun connect(account: String) {
        scope.launch(Dispatchers.IO) {
            mutex.withLock {
                val previous = saved.cloud
                val cloud = if (previous.account == account) {
                    previous
                } else {
                    db.sync().apply {
                        resendFolders()
                        resendNotebooks()
                        resendPages()
                        resendElements()
                        resendSettings()
                    }
                    CloudState(previous.device, account)
                }
                store = null
                update(Saved(cloud, connected = true, lastSync = saved.lastSync))
                shared = true
                _status.value = Status(account = account, lastSync = saved.lastSync)
            }
            cycle(manual = true)
        }
    }

    /** Stops syncing. What is in the store stays there, and so does everything on this device. */
    fun disconnect() {
        scope.launch(Dispatchers.IO) {
            mutex.withLock {
                store = null
                update(saved.copy(connected = false))
                _status.value = Status()
            }
        }
    }

    /** Syncs now, pictures and PDFs included whatever the connection. */
    fun syncNow() {
        scope.launch(Dispatchers.IO) { cycle(manual = true) }
    }

    /** Syncs every minute for as long as the caller keeps this running: while the app is on screen. */
    suspend fun watch() {
        while (true) {
            val last = saved.lastSync ?: 0L
            if (saved.connected && wallClock() - last > FRESH_MILLIS) cycle(manual = false)
            delay(POLL_MILLIS)
        }
    }

    /** Whether there are changes here that have not been sent. */
    suspend fun hasUnsent(): Boolean = saved.connected && db.sync().dirtyCount() > 0

    /** One sync from the background. False when it failed in a way worth trying again. */
    suspend fun syncInBackground(): Boolean {
        if (!saved.connected) return true
        cycle(manual = false)
        val problem = _status.value.problem
        return problem == null || problem == Problem.SIGN_IN || problem == Problem.UPDATE
    }

    private suspend fun cycle(manual: Boolean) = withContext(Dispatchers.IO) {
        if (!manual && mutex.isLocked) return@withContext
        mutex.withLock {
            val current = saved
            val account = current.cloud.account
            if (!current.connected || account == null) return@withLock
            _status.update { it.copy(syncing = true, progress = null) }
            try {
                if (!seeded) {
                    settings.seed(seed())
                    seeded = true
                }
                val remote = store ?: open(account).also { store = it }
                val outcome = engine.sync(
                    remote,
                    current.cloud,
                    files = manual || !metered(),
                    progress = { progress -> _status.update { it.copy(progress = progress) } },
                    save = { cloud -> update(saved.copy(cloud = cloud)) },
                    arrived = _incoming::emit,
                )
                val now = wallClock()
                update(saved.copy(cloud = outcome.state, lastSync = now))
                val space = (remote as? SpaceReporter)?.let { reporter ->
                    try {
                        reporter.space()
                    } catch (failure: IOException) {
                        null
                    }
                } ?: _status.value.space
                _status.value = Status(account = account, lastSync = now, waitingFiles = outcome.waitingFiles, space = space)
            } catch (failure: UnsupportedStoreException) {
                fail(Problem.UPDATE, failure)
            } catch (failure: RemoteAuthException) {
                store = null
                fail(Problem.SIGN_IN, failure)
            } catch (failure: RemoteFullException) {
                fail(Problem.FULL, failure)
            } catch (failure: java.net.UnknownHostException) {
                fail(Problem.OFFLINE, failure)
            } catch (failure: java.net.ConnectException) {
                fail(Problem.OFFLINE, failure)
            } catch (failure: java.net.SocketTimeoutException) {
                fail(Problem.OFFLINE, failure)
            } catch (failure: IOException) {
                fail(Problem.FAILED, failure)
            } catch (failure: IllegalStateException) {
                fail(Problem.FAILED, failure)
            } catch (failure: IllegalArgumentException) {
                fail(Problem.FAILED, failure)
            } catch (failure: android.database.SQLException) {
                fail(Problem.FAILED, failure)
            }
        }
    }

    private fun fail(problem: Problem, failure: Exception) {
        Log.w(TAG, "Sync stopped: $problem", failure)
        _status.update { it.copy(syncing = false, progress = null, problem = problem) }
    }

    // ---- What is kept on the device ------------------------------------------------------------

    private fun update(next: Saved) {
        synchronized(stateLock) {
            saved = next
            try {
                writeState(next)
            } catch (failure: IOException) {
                // Kept in memory; written with the next change.
                Log.w(TAG, "The sync state could not be written", failure)
            }
        }
    }

    private fun writeState(state: Saved) {
        val json = buildJsonObject {
            put("device", state.cloud.device)
            state.cloud.account?.let { put("account", it) }
            put("connected", state.connected)
            put("wrote", state.cloud.wrote)
            put("noteAt", state.cloud.noteAt)
            state.lastSync?.let { put("lastSync", it) }
            put("read", JsonObject(state.cloud.read.mapValues { JsonPrimitive(it.value) }))
        }
        stateFile.parentFile?.mkdirs()
        val temp = File(stateFile.parentFile, "${stateFile.name}.part")
        temp.writeText(json.toString())
        if (!temp.renameTo(stateFile)) {
            stateFile.writeText(json.toString())
            temp.delete()
        }
    }

    private fun readState(): Saved? {
        if (!stateFile.isFile) return null
        return try {
            val json = Json.parseToJsonElement(stateFile.readText()) as? JsonObject ?: return null
            val device = json["device"]?.jsonPrimitive?.content?.takeIf(Ids::isValid) ?: return null
            val read = (json["read"] as? JsonObject).orEmpty().mapNotNull { (id, value) ->
                val sequence = (value as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
                if (Ids.isValid(id)) id to sequence else null
            }.toMap()
            Saved(
                cloud = CloudState(
                    device = device,
                    account = (json["account"] as? JsonPrimitive)?.content,
                    read = read,
                    wrote = (json["wrote"] as? JsonPrimitive)?.longOrNull ?: 0L,
                    noteAt = (json["noteAt"] as? JsonPrimitive)?.longOrNull ?: 0L,
                ),
                connected = (json["connected"] as? JsonPrimitive)?.booleanOrNull ?: false,
                lastSync = (json["lastSync"] as? JsonPrimitive)?.longOrNull,
            )
        } catch (damaged: SerializationException) {
            null
        } catch (damaged: IllegalArgumentException) {
            null
        }
    }

    companion object {
        private const val TAG = "BanshoSync"

        /** Also named in the backup rules, which leave it out: a device id must never reach another device. */
        const val STATE_FILE = "cloud-sync.json"

        private val TABLES = arrayOf("folders", "notebooks", "pages", "elements", "settings")

        /** How long the library must be still before what changed is sent. */
        private const val SETTLE_MILLIS = 4_000L

        /** How often other devices' changes are looked for while the app is on screen. */
        private const val POLL_MILLIS = 60_000L

        /** A sync this recent makes coming back to the app need no other. */
        private const val FRESH_MILLIS = 20_000L
    }
}
