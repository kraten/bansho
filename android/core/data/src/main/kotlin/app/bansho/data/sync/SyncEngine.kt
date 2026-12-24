package app.bansho.data.sync

import androidx.room.withTransaction
import app.bansho.data.BlobStore
import app.bansho.data.Stamps
import app.bansho.data.db.BanshoDatabase
import app.bansho.data.db.BlobRow
import app.bansho.data.db.ElementRow
import app.bansho.data.db.SettingRow
import app.bansho.data.linked.Incoming
import app.bansho.data.linked.toRecord
import app.bansho.data.linked.toRow
import app.bansho.data.liveFiles
import app.bansho.data.sniffMime
import app.bansho.model.HlcClock
import app.bansho.model.folder.ElementRecord
import app.bansho.model.folder.FolderFormat
import app.bansho.model.folder.FolderRecord
import app.bansho.model.folder.MalformedFolderFileException
import app.bansho.model.folder.NewerFormatException
import app.bansho.model.folder.NotebookRecord
import app.bansho.model.folder.PageRecord
import app.bansho.model.folder.SettingRecord
import app.bansho.model.folder.wins
import app.bansho.model.sync.SyncFormat
import app.bansho.model.sync.SyncLayout
import app.bansho.model.sync.UnsupportedStoreException
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.TreeSet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Where this device stands with one store. Kept on the device, never copied
 * to another: a copy would make two devices write under one id.
 *
 * @property device this device's id.
 * @property account which store [read] and [wrote] are about, as the person knows it; null before the first connection.
 * @property read for each other device, the last of its sets of changes brought in.
 * @property wrote the last set of changes this device wrote.
 * @property noteAt when this device last wrote its note, in Unix milliseconds.
 */
data class CloudState(
    val device: String,
    val account: String? = null,
    val read: Map<String, Long> = emptyMap(),
    val wrote: Long = 0L,
    val noteAt: Long = 0L,
)

/**
 * What the engine says about this device in its note.
 *
 * @property appCode the app's version code, which decides whose snapshots it may trust.
 */
data class DeviceInfo(val name: String, val platform: String, val app: String, val appCode: Int)

/** How far a sync has got, for whoever is watching. */
data class Progress(val phase: Phase, val done: Int = 0, val total: Int = 0) {
    enum class Phase { LOOKING, BRINGING_IN, FETCHING_FILES, SENDING_FILES, SENDING, TIDYING }
}

/**
 * What one sync did.
 *
 * @property received records brought in from other devices.
 * @property sent records this device sent.
 * @property waitingFiles pictures and PDFs left to send or fetch, because files were not to be moved this time.
 */
data class SyncOutcome(
    val state: CloudState,
    val incoming: Incoming,
    val received: Int,
    val sent: Int,
    val waitingFiles: Int,
)

/**
 * Syncs the library with a [RemoteStore], as `docs/spec/sync-format.md`
 * describes: brings in every other device's sets of changes, fetches and
 * sends pictures and PDFs, sends what changed here, and keeps the store
 * compact. Every row is merged by its stamp, the newest winning, so any two
 * devices that have seen the same changes hold the same library.
 *
 * One sync at a time per database: the caller serialises them.
 *
 * @param scratch where files being fetched wait until they are checked.
 */
class SyncEngine(
    private val db: BanshoDatabase,
    private val stamps: Stamps,
    private val blobs: BlobStore,
    private val info: DeviceInfo,
    private val scratch: () -> File,
    private val wallClock: () -> Long = System::currentTimeMillis,
) {
    private val dao get() = db.sync()
    private val linked get() = db.linked()

    /** Manifests already read: a finished snapshot never changes. */
    private val manifests = HashMap<String, SyncFormat.Manifest?>()

    /** Stores already checked in this run of the app. */
    private var checkedStore = false

    /**
     * Syncs once.
     *
     * @param files whether to move pictures and PDFs this time; records go either way.
     * @param save called with the state as it moves, so a sync cut short keeps what it did.
     * @param arrived called with what came from other devices once it is written: the rows before any file is
     *   fetched, then each file as it lands, so nothing waits behind a large PDF. A sync that fails or is
     *   stopped has still told all it brought in, which the next one will not bring in again.
     */
    suspend fun sync(
        store: RemoteStore,
        start: CloudState,
        files: Boolean = true,
        progress: (Progress) -> Unit = {},
        save: (CloudState) -> Unit = {},
        arrived: suspend (Incoming) -> Unit = {},
    ): SyncOutcome = withContext(Dispatchers.IO) {
        val arrivals = Arrivals(arrived)
        try {
            bringInAndSend(store, start, files, progress, save, arrivals)
        } finally {
            arrivals.tell()
        }
    }

    /** What a sync has brought in, and how much of it has not been told yet. */
    private class Arrivals(private val arrived: suspend (Incoming) -> Unit) {
        var all = Incoming()
            private set
        private var untold = Incoming()

        operator fun plusAssign(more: Incoming) {
            all += more
            untold += more
        }

        suspend fun tell() {
            if (untold.isEmpty) return
            val news = untold
            untold = Incoming()
            // A sync stopped here still finishes telling: what is written is not brought in, or told of, again.
            withContext(NonCancellable) { arrived(news) }
        }
    }

    private suspend fun bringInAndSend(
        store: RemoteStore,
        start: CloudState,
        files: Boolean,
        progress: (Progress) -> Unit,
        save: (CloudState) -> Unit,
        arrivals: Arrivals,
    ): SyncOutcome {
        val self = start.device
        progress(Progress(Progress.Phase.LOOKING))
        val view = StoreView(store.list())
        if (!checkedStore) {
            if (SyncLayout.STORE in view.names) {
                SyncFormat.checkStore(store.read(SyncLayout.STORE))
            } else {
                store.write(SyncLayout.STORE, SyncFormat.encodeStore())
            }
            checkedStore = true
        }

        // ---- Bring in ------------------------------------------------------------------
        var state = start
        val read = HashMap(start.read)
        var received = 0
        val newest = view.newestSnapshot
        val manifest = newest?.let { manifest(store, it) }
        val others = (view.logs.keys + manifest?.covers?.keys.orEmpty()) - self
        val fresh = start.read.isEmpty() && start.wrote == 0L
        val behind = others.any { device ->
            val at = read[device] ?: 0L
            val sequences = view.logs[device].orEmpty()
            (at + 1) !in sequences && (manifest?.covers?.get(device) ?: 0L) > at
        }
        if (manifest != null && newest != null && (fresh || behind)) {
            val parts = manifest.parts
            var whole = true
            for ((index, part) in parts.withIndex()) {
                progress(Progress(Progress.Phase.BRINGING_IN, index, parts.size))
                val bytes = try {
                    store.read(SyncLayout.partPath(newest, part))
                } catch (gone: RemoteMissingException) {
                    whole = false
                    break
                }
                val changes = decode(bytes) ?: continue
                arrivals += apply(changes, self, fallback = manifest.device)
                received += changes.size
            }
            if (whole) {
                for ((device, sequence) in manifest.covers) {
                    if (device != self) read[device] = maxOf(read[device] ?: 0L, sequence)
                }
                state = state.copy(read = read.toMap())
                save(state)
            }
        }
        val toRead = others.sumOf { device ->
            val at = read[device] ?: 0L
            view.logs[device].orEmpty().count { it > at }
        }
        var readNow = 0
        for (device in others.sorted()) {
            val sequences = view.logs[device] ?: continue
            var at = read[device] ?: 0L
            while ((at + 1) in sequences) {
                progress(Progress(Progress.Phase.BRINGING_IN, readNow, toRead))
                val bytes = try {
                    store.read(SyncLayout.logPath(device, at + 1))
                } catch (gone: RemoteMissingException) {
                    // Tidied away a moment ago: the newest snapshot holds it, next time.
                    break
                }
                val changes = decode(bytes)
                if (changes != null) {
                    arrivals += apply(changes, self, fallback = device)
                    received += changes.size
                }
                at += 1
                readNow += 1
                read[device] = at
                state = state.copy(read = read.toMap())
                save(state)
            }
        }

        arrivals.tell()

        // ---- Pictures and PDFs -----------------------------------------------------------
        val live = db.liveFiles()
        val lacking = live.keys.filter { !blobs.exists(it) && it in view.blobs }
        val unsent = live.keys.filter { it !in view.blobs && blobs.exists(it) }
        var waiting = 0
        if (files) {
            for ((index, hash) in lacking.withIndex()) {
                progress(Progress(Progress.Phase.FETCHING_FILES, index, lacking.size))
                try {
                    fetch(store, hash)
                } finally {
                    // Looked for even after a failure: a file once kept is not fetched, or told of, again.
                    if (blobs.exists(hash)) arrivals += Incoming(files = live.getValue(hash).associateWith { setOf(hash) })
                }
                arrivals.tell()
            }
            for ((index, hash) in unsent.withIndex()) {
                progress(Progress(Progress.Phase.SENDING_FILES, index, unsent.size))
                store.upload(SyncLayout.blobPath(hash), blobs.file(hash))
            }
        } else {
            waiting = lacking.size + unsent.size
        }

        // ---- Send ----------------------------------------------------------------------
        var sequence = maxOf(start.wrote, view.logs[self]?.lastOrNull() ?: 0L)
        var sent = 0
        val total = dao.dirtyCount()
        var out = Outgoing()

        suspend fun flush() {
            if (out.size == 0) return
            progress(Progress(Progress.Phase.SENDING, sent, total))
            sequence += 1
            store.write(SyncLayout.logPath(self, sequence), SyncFormat.encodeChanges(out.changes(info.name, self)))
            val written = out
            db.withTransaction {
                for (r in written.settings) dao.sentSetting(r.key, r.stamp, self)
                for (r in written.folders) dao.sentFolder(r.id, r.stamp, self)
                for (r in written.notebooks) dao.sentNotebook(r.id, r.stamp, self)
                for (r in written.pages) dao.sentPage(r.id, r.stamp, self)
                for (r in written.elements) dao.sentElement(r.id, r.stamp, self)
            }
            sent += written.size
            out = Outgoing()
            state = state.copy(wrote = sequence)
            save(state)
        }

        for (row in dao.dirtySettings(Int.MAX_VALUE)) {
            out.settings += SettingRecord(row.name, if (row.deleted) null else row.value, row.stamp, row.origin.ifEmpty { self })
            if (out.size >= BATCH) flush()
        }
        for (row in dao.dirtyFolders(Int.MAX_VALUE)) {
            out.folders += row.toRecord().copy(origin = row.origin.ifEmpty { self })
            if (out.size >= BATCH) flush()
        }
        for (row in dao.dirtyNotebooks(Int.MAX_VALUE)) {
            out.notebooks += row.toRecord().copy(origin = row.origin.ifEmpty { self })
            if (out.size >= BATCH) flush()
        }
        for (row in dao.dirtyPages(Int.MAX_VALUE)) {
            out.pages += row.toRecord().copy(origin = row.origin.ifEmpty { self })
            if (out.size >= BATCH) flush()
        }
        var after = ""
        while (true) {
            val rows = dao.dirtyElements(after, BATCH)
            if (rows.isEmpty()) break
            after = rows.last().id
            for (row in rows) {
                val record = row.toRecord()
                if (record == null) {
                    // A row this version cannot read is never sent; it must not stay pending for ever.
                    dao.sentElement(row.id, row.stamp, self)
                    continue
                }
                out.elements += record.copy(origin = row.origin.ifEmpty { self })
                if (out.size >= BATCH) flush()
            }
        }
        flush()

        // ---- This device's note ----------------------------------------------------------
        val now = wallClock()
        if (sent > 0 || received > 0 || now - start.noteAt > NOTE_EVERY_MILLIS) {
            val note = SyncFormat.DeviceNote(self, info.name, info.platform, info.app, now, sequence, read.toMap())
            store.write(SyncLayout.devicePath(self), SyncFormat.encodeDevice(note))
            state = state.copy(noteAt = now)
            save(state)
        }

        // ---- Keep the store compact --------------------------------------------------------
        progress(Progress(Progress.Phase.TIDYING))
        val sinceOthers = others.sumOf { device ->
            val covered = manifest?.covers?.get(device) ?: 0L
            view.logs[device].orEmpty().count { it > covered }
        }
        val sinceOwn = sequence - (manifest?.covers?.get(self) ?: 0L)
        val newestAge = if (manifest == null) Long.MAX_VALUE else now - HlcClock.millisOf(manifest.stamp)
        if ((sinceOthers > SNAPSHOT_AFTER_OTHERS || sinceOwn > SNAPSHOT_AFTER_OWN) && newestAge > HOUR_MILLIS) {
            snapshot(store, self, read + (self to sequence))
        }
        tidy(store, view, self, now)

        return SyncOutcome(state, arrivals.all, received, sent, waiting)
    }

    // ---- Reading -------------------------------------------------------------------------------

    /** The files of a store, sorted out by what they are. */
    private class StoreView(listing: List<RemoteFile>) {
        val names: Set<String> = listing.mapTo(HashSet()) { it.name }
        val logs = HashMap<String, TreeSet<Long>>()
        val snapshots = HashMap<String, MutableSet<String>>()
        val blobs = HashSet<String>()

        init {
            for (name in names) {
                val log = SyncLayout.parseLog(name)
                if (log != null) {
                    logs.getOrPut(log.device) { TreeSet() } += log.sequence
                    continue
                }
                val part = SyncLayout.parseSnapshot(name)
                if (part != null) {
                    snapshots.getOrPut(part.snapshot) { HashSet() } += part.file
                    continue
                }
                SyncLayout.parseBlob(name)?.let { blobs += it }
            }
        }

        /** Snapshots whose manifest is written, oldest first. */
        val finished: List<String> = snapshots.filterValues { SyncLayout.MANIFEST in it }.keys.sorted()

        val newestSnapshot: String? get() = finished.lastOrNull()
    }

    private suspend fun manifest(store: RemoteStore, snapshot: String): SyncFormat.Manifest? {
        if (snapshot in manifests) return manifests[snapshot]
        val found = try {
            SyncFormat.decodeManifest(store.read(SyncLayout.manifestPath(snapshot)))
        } catch (gone: RemoteMissingException) {
            return null
        } catch (newer: NewerFormatException) {
            throw UnsupportedStoreException("a snapshot was written by a newer Bansho")
        } catch (damaged: MalformedFolderFileException) {
            null
        }
        manifests[snapshot] = found
        return found
    }

    /** A set of changes, or null when it is damaged and must be passed over. */
    private fun decode(bytes: ByteArray): FolderFormat.Changes? = try {
        SyncFormat.decodeChanges(bytes)
    } catch (newer: NewerFormatException) {
        throw UnsupportedStoreException("a set of changes was written by a newer Bansho")
    } catch (damaged: MalformedFolderFileException) {
        null
    }

    // ---- Applying ------------------------------------------------------------------------------

    /**
     * Writes every record that wins over the row the database holds, all at
     * once. A row brought in is clean and known to the store; it keeps the
     * device that made it, [fallback] when the record does not say.
     */
    private suspend fun apply(changes: FolderFormat.Changes, self: String, fallback: String): Incoming {
        if (changes.isEmpty) return Incoming()
        val touched = HashSet<String>()
        val touchedPages = HashSet<String>()
        val pageLists = HashSet<String>()
        val settings = HashSet<String>()
        val changedAt = HashMap<String, Long>()
        var latest = 0L

        fun by(origin: String) = origin.ifEmpty { fallback }
        fun beats(stamp: Long, origin: String, currentStamp: Long, currentOrigin: String) =
            wins(stamp, by(origin), currentStamp, currentOrigin.ifEmpty { self })

        db.withTransaction {
            for (r in changes.settings) {
                val existing = dao.setting(r.key)
                if (existing != null && !beats(r.stamp, r.origin, existing.stamp, existing.origin)) continue
                dao.upsertSetting(
                    SettingRow(r.key, r.value, r.stamp, deleted = r.value == null, dirty = false, synced = true, origin = by(r.origin)),
                )
                settings += r.key
                latest = maxOf(latest, r.stamp)
            }
            for (chunk in changes.folders.chunked(CHUNK)) {
                val existing = dao.folders(chunk.map { it.id }).associateBy { it.id }
                for (r in chunk) {
                    val current = existing[r.id]
                    if (current != null && !beats(r.stamp, r.origin, current.stamp, current.origin)) continue
                    db.folders().upsert(r.toRow().copy(dirty = false, synced = true, origin = by(r.origin)))
                    latest = maxOf(latest, r.stamp)
                }
            }
            for (chunk in changes.notebooks.chunked(CHUNK)) {
                val existing = dao.notebooks(chunk.map { it.id }).associateBy { it.id }
                for (r in chunk) {
                    val current = existing[r.id]
                    if (current != null && !beats(r.stamp, r.origin, current.stamp, current.origin)) continue
                    db.notebooks().upsert(r.toRow(current, now = 0L).copy(dirty = false, synced = true, origin = by(r.origin)))
                    touched += r.id
                    latest = maxOf(latest, r.stamp)
                }
            }
            for (chunk in changes.pages.chunked(CHUNK)) {
                val existing = dao.pages(chunk.map { it.id }).associateBy { it.id }
                for (r in chunk) {
                    val current = existing[r.id]
                    if (current != null && !beats(r.stamp, r.origin, current.stamp, current.origin)) continue
                    db.pages().upsert(r.toRow().copy(dirty = false, synced = true, origin = by(r.origin)))
                    val notebook = r.page.notebookId
                    touched += notebook
                    pageLists += notebook
                    changedAt.merge(notebook, HlcClock.millisOf(r.stamp), ::maxOf)
                    latest = maxOf(latest, r.stamp)
                }
            }
            for (chunk in changes.elements.chunked(CHUNK)) {
                val existing = linked.elements(chunk.map { it.id }).associateBy { it.id }
                val rows = ArrayList<ElementRow>(chunk.size)
                for (r in chunk) {
                    val current = existing[r.id]
                    if (current != null && !beats(r.stamp, r.origin, current.stamp, current.origin)) continue
                    rows += r.toSyncedRow(current, by(r.origin))
                    touchedPages += r.pageId
                    latest = maxOf(latest, r.stamp)
                }
                if (rows.isNotEmpty()) db.elements().upsertAll(rows)
            }
            if (touchedPages.isNotEmpty()) {
                val newestOnPage = HashMap<String, Long>()
                for (r in changes.elements) {
                    if (r.pageId in touchedPages) newestOnPage.merge(r.pageId, HlcClock.millisOf(r.stamp), ::maxOf)
                }
                for (owner in touchedPages.chunked(CHUNK).flatMap { linked.owners(it) }) {
                    touched += owner.notebookId
                    newestOnPage[owner.id]?.let { changedAt.merge(owner.notebookId, it, ::maxOf) }
                }
            }
            for ((notebook, time) in changedAt) dao.contentChangedAt(notebook, time)
        }
        if (latest > 0L) stamps.observe(latest)
        return Incoming(touched, touchedPages, pageLists, settings)
    }

    /**
     * The row for an element brought in. A deletion of a row this device
     * never had is kept all the same, so an older copy arriving later cannot
     * bring it back; a deleted row keeps nothing of what it was.
     */
    private fun ElementRecord.toSyncedRow(current: ElementRow?, origin: String): ElementRow {
        val element = element
        val row = when {
            element != null -> toRow(current) ?: error("a live element always makes a row")
            current != null -> current.copy(stamp = stamp, deleted = true, payload = ByteArray(0))
            else -> ElementRow(
                id = id,
                pageId = pageId,
                kind = 0,
                z = 0L,
                brushKind = 0,
                color = 0,
                size = 0f,
                shape = null,
                ta = 1f,
                tb = 0f,
                tc = 0f,
                td = 1f,
                te = 0f,
                tf = 0f,
                payload = ByteArray(0),
                stamp = stamp,
                deleted = true,
            )
        }
        return row.copy(dirty = false, synced = true, origin = origin)
    }

    // ---- Files ---------------------------------------------------------------------------------

    /** Fetches one stored file, keeping it only if its bytes have the hash it is named by. */
    private suspend fun fetch(store: RemoteStore, hash: String) {
        val dir = scratch().apply { mkdirs() }
        val temp = File.createTempFile("fetch", ".part", dir)
        try {
            try {
                store.download(SyncLayout.blobPath(hash), temp)
            } catch (gone: RemoteMissingException) {
                return
            }
            if (sha256(temp) != hash) return
            val head = ByteArray(16)
            val headLength = FileInputStream(temp).use { it.read(head) }.coerceAtLeast(0)
            val stored = FileInputStream(temp).use { blobs.put(it) }
            db.blobs().upsert(BlobRow(stored.hash, stored.size, sniffMime(head.copyOf(headLength)), wallClock()))
        } finally {
            temp.delete()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    // ---- Compaction ----------------------------------------------------------------------------

    /** Writes every row this device holds, deletions included, as a snapshot: parts first, manifest last. */
    private suspend fun snapshot(store: RemoteStore, self: String, covers: Map<String, Long>) {
        val stamp = stamps.next()
        val name = SyncLayout.snapshotName(stamp, self)
        val parts = ArrayList<String>()
        var out = Outgoing()

        suspend fun flush() {
            if (out.size == 0) return
            val part = SyncLayout.partName(parts.size)
            store.write(SyncLayout.partPath(name, part), SyncFormat.encodeChanges(out.changes(info.name, self)))
            parts += part
            out = Outgoing()
        }

        for (row in dao.allSettings()) {
            out.settings += SettingRecord(row.name, if (row.deleted) null else row.value, row.stamp, row.origin.ifEmpty { self })
            if (out.size >= PART) flush()
        }
        for (row in dao.allFolders()) {
            out.folders += row.toRecord().copy(origin = row.origin.ifEmpty { self })
            if (out.size >= PART) flush()
        }
        for (row in dao.allNotebooks()) {
            out.notebooks += row.toRecord().copy(origin = row.origin.ifEmpty { self })
            if (out.size >= PART) flush()
        }
        var after = ""
        while (true) {
            val rows = dao.pagesAfter(after, PART)
            if (rows.isEmpty()) break
            after = rows.last().id
            for (row in rows) {
                out.pages += row.toRecord().copy(origin = row.origin.ifEmpty { self })
                if (out.size >= PART) flush()
            }
        }
        after = ""
        while (true) {
            val rows = dao.elementsAfter(after, PART)
            if (rows.isEmpty()) break
            after = rows.last().id
            for (row in rows) {
                val record = row.toRecord() ?: continue
                out.elements += record.copy(origin = row.origin.ifEmpty { self })
                if (out.size >= PART) flush()
            }
        }
        flush()
        val manifest = SyncFormat.Manifest(self, stamp, info.appCode, covers, parts)
        store.write(SyncLayout.manifestPath(name), SyncFormat.encodeManifest(manifest))
        manifests[name] = manifest
    }

    /**
     * Removes this device's own files that the newest snapshot has made
     * unneeded, once it has been there a day: its sets of changes the snapshot
     * holds, and its older or unfinished snapshots.
     */
    private suspend fun tidy(store: RemoteStore, view: StoreView, self: String, now: Long) {
        var budget = TIDY_BUDGET
        val newest = view.newestSnapshot
        val manifest = newest?.let { manifest(store, it) }
        val settled = manifest != null && now - HlcClock.millisOf(manifest.stamp) > DAY_MILLIS
        if (settled && manifest != null && manifest.app >= info.appCode) {
            val covered = manifest.covers[self] ?: 0L
            for (sequence in view.logs[self].orEmpty()) {
                if (sequence > covered || budget <= 0) break
                store.delete(SyncLayout.logPath(self, sequence))
                budget -= 1
            }
        }
        for ((snapshot, files) in view.snapshots) {
            if (budget <= 0) break
            val parsed = SyncLayout.parseSnapshot(SyncLayout.manifestPath(snapshot)) ?: continue
            if (parsed.device != self || snapshot == newest) continue
            val finished = SyncLayout.MANIFEST in files
            val old = now - HlcClock.millisOf(parsed.stamp) > DAY_MILLIS
            if ((finished && settled) || (!finished && old)) {
                // The manifest goes first, so nobody starts reading a snapshot that is half gone.
                if (finished) store.delete(SyncLayout.manifestPath(snapshot))
                for (file in files) {
                    if (file != SyncLayout.MANIFEST) store.delete(SyncLayout.partPath(snapshot, file))
                }
                budget -= files.size
            }
        }
    }

    /** Records gathered for one set of changes. */
    private class Outgoing {
        val settings = ArrayList<SettingRecord>()
        val folders = ArrayList<FolderRecord>()
        val notebooks = ArrayList<NotebookRecord>()
        val pages = ArrayList<PageRecord>()
        val elements = ArrayList<ElementRecord>()

        val size: Int get() = settings.size + folders.size + notebooks.size + pages.size + elements.size

        fun changes(author: String, device: String) =
            FolderFormat.Changes(author, folders, notebooks, pages, elements, settings, device)
    }

    companion object {
        /** Most records in one set of changes. */
        const val BATCH = 1_000

        /** Most records in one part of a snapshot. */
        const val PART = 2_000

        /** A snapshot is due once other devices have written more sets than this since the newest one... */
        const val SNAPSHOT_AFTER_OTHERS = 200

        /** ...or this device has. */
        const val SNAPSHOT_AFTER_OWN = 50

        /** At most this many files are removed in one sync, so tidying never holds a sync up for long. */
        private const val TIDY_BUDGET = 200

        private const val CHUNK = 500
        private const val HOUR_MILLIS = 60L * 60 * 1000
        private const val DAY_MILLIS = 24 * HOUR_MILLIS

        /** A device writes its note at least this often while it syncs, even with nothing new. */
        private const val NOTE_EVERY_MILLIS = 6 * HOUR_MILLIS
    }
}
