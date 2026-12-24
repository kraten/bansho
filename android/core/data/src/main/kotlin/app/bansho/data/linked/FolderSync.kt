package app.bansho.data.linked

import androidx.room.withTransaction
import app.bansho.data.BlobStore
import app.bansho.data.Stamps
import app.bansho.data.db.BanshoDatabase
import app.bansho.data.db.BlobRow
import app.bansho.model.HlcClock
import app.bansho.model.ImageElement
import app.bansho.model.WebElement
import app.bansho.model.folder.ElementRecord
import app.bansho.model.folder.FolderFormat
import app.bansho.model.folder.FolderLayout
import app.bansho.model.folder.FolderRecord
import app.bansho.model.folder.FolderTree
import app.bansho.model.folder.FolderView
import app.bansho.model.folder.NotebookRecord
import app.bansho.model.folder.PageRecord
import java.io.ByteArrayInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What arrived from elsewhere, a linked folder or another device: which
 * notebooks and pages it touched, so the copy in a linked folder can be
 * brought up to date and an open notebook can show it.
 *
 * @property pageLists notebooks whose list of pages changed.
 * @property settings the names of settings that changed, from another device.
 * @property files the pictures and PDFs that arrived from another device, by the notebooks that use them. A file
 *   often comes long after the page it is on, since files wait for an unmetered connection: its notebook is then
 *   here and not in [notebooks].
 */
data class Incoming(
    val notebooks: Set<String> = emptySet(),
    val pages: Set<String> = emptySet(),
    val pageLists: Set<String> = emptySet(),
    val settings: Set<String> = emptySet(),
    val files: Map<String, Set<String>> = emptyMap(),
) {
    val isEmpty: Boolean
        get() = notebooks.isEmpty() && pages.isEmpty() && pageLists.isEmpty() && settings.isEmpty() && files.isEmpty()

    /** Every file that arrived, whichever notebook it is for. */
    val allFiles: Set<String> get() = files.values.flatten().toSet()

    operator fun plus(other: Incoming) = Incoming(
        notebooks + other.notebooks,
        pages + other.pages,
        pageLists + other.pageLists,
        settings + other.settings,
        files + other.files.mapValues { (notebook, hashes) -> files[notebook].orEmpty() + hashes },
    )
}

/**
 * Where the app's copy in a linked folder stands. Kept on the device.
 *
 * @property watermark every row with a stamp up to this has been copied.
 * @property dirs for each copied notebook, the directory its copy is in.
 */
data class SyncState(
    val watermark: Long = 0L,
    val dirs: Map<String, String> = emptyMap(),
)

/**
 * Keeps a linked folder and the database in step.
 *
 * The app is the only writer of its copy in the folder. Anything else that
 * wants to change a notebook writes a set of changes to the inbox, which
 * [bringIn] applies, row by row, the newest stamp winning, and then removes.
 * Two writers therefore never touch the same file, which is what makes the
 * folder safe to pass through any sync tool.
 *
 * Every call does input and output: call from a background coroutine, one at a time.
 */
class FolderSync(
    private val db: BanshoDatabase,
    private val stamps: Stamps,
    private val blobs: BlobStore,
    private val wallClock: () -> Long = System::currentTimeMillis,
) {
    private val dao get() = db.linked()

    // ---- The app's copy ---------------------------------------------------------------

    /**
     * Writes to the folder whatever changed since [state] was saved, plus the
     * notebooks, pages and files in [also], and returns the state to save next.
     * With a fresh state the whole library is written.
     */
    suspend fun push(tree: FolderTree, state: SyncState, also: Incoming = Incoming()): SyncState =
        withContext(Dispatchers.IO) {
            val everything = state.watermark == 0L
            // A write can take its stamp before this pass and land after it: look back a little.
            val since = if (everything) Long.MIN_VALUE else state.watermark - LOOK_BACK
            val top = listOfNotNull(
                db.folders().maxStamp(),
                db.notebooks().maxStamp(),
                db.pages().maxStamp(),
                db.elements().maxStamp(),
            ).maxOrNull() ?: 0L

            val changedPages = dao.pagesWithElementsChangedSince(since).toHashSet() + also.pages
            val owners = changedPages.chunked(QUERY_CHUNK).flatMap { dao.owners(it) }
            val inkByNotebook = owners.groupBy({ it.notebookId }, { it.id })
            val notebooks = LinkedHashSet<String>()
            if (everything) notebooks += dao.notebookIds()
            notebooks += dao.notebooksChangedSince(since)
            notebooks += dao.notebooksWithPagesChangedSince(since)
            notebooks += inkByNotebook.keys
            notebooks += also.notebooks
            notebooks += also.pageLists
            notebooks += also.files.keys

            val dirs = HashMap(state.dirs)
            val names = tree.list(emptyList()).mapTo(HashSet()) { it.name }

            // Notebooks that left the database entirely, through the trash and a purge, leave the folder too.
            val known = dao.notebookIds().toHashSet()
            for ((id, dir) in dirs.entries.toList()) {
                if (id !in known) {
                    tree.delete(listOf(dir))
                    dirs -= id
                    names -= dir
                }
            }

            for (id in notebooks) {
                val row = dao.notebook(id)
                if (row == null || row.deleted) {
                    dirs.remove(id)?.let { dir ->
                        tree.delete(listOf(dir))
                        names -= dir
                    }
                    continue
                }
                val (dir, fresh) = place(tree, id, row.title, dirs, names)
                val pages = dao.allPages(id)
                tree.write(
                    FolderLayout.notebookPath(dir),
                    FolderFormat.encodeNotebook(FolderFormat.NotebookFile(row.toRecord(), pages.map { it.toRecord() })),
                )
                val write = if (everything || fresh) pages.map { it.id } else inkByNotebook[id].orEmpty()
                // Files of deleted pages stay out: nothing on show uses them.
                val files = pages.filter { !it.deleted }.mapNotNullTo(HashSet()) { it.pdfBlob }
                files += also.files[id].orEmpty()
                for (pageId in write) {
                    val records = dao.allElements(pageId).mapNotNull { it.toRecord() }
                    tree.write(FolderLayout.pagePath(dir, pageId), FolderFormat.encodePage(FolderFormat.PageFile(pageId, records)))
                    records.mapNotNullTo(files) { (it.element as? ImageElement)?.blob ?: (it.element as? WebElement)?.image }
                }
                copyFiles(tree, dir, files)
            }

            if (everything || dao.foldersChangedSince(since) > 0) {
                tree.write(listOf(FolderLayout.LIBRARY), FolderFormat.encodeLibrary(dao.allFolders().map { it.toRecord() }))
            }
            if (FolderLayout.README !in names) tree.write(listOf(FolderLayout.README), README.toByteArray())

            SyncState(watermark = maxOf(state.watermark, top), dirs = dirs)
        }

    /**
     * The directory for a notebook's copy: the one it has, renamed if the title
     * moved on, or a new one. True beside it when nothing of the copy is there yet.
     */
    private fun place(
        tree: FolderTree,
        id: String,
        title: String,
        dirs: MutableMap<String, String>,
        names: MutableSet<String>,
    ): Pair<String, Boolean> {
        val current = dirs[id]
        if (current != null && current in names) {
            if (FolderLayout.dirFitsTitle(current, title)) return current to false
            val wanted = FolderLayout.notebookDirName(title, names - current)
            if (tree.rename(listOf(current), wanted)) {
                names -= current
                names += wanted
                dirs[id] = wanted
                return wanted to false
            }
            return current to false
        }
        val made = FolderLayout.notebookDirName(title, names + dirs.values)
        names += made
        dirs[id] = made
        return made to true
    }

    /** Copies the stored files a notebook's pages use into its directory, once each. */
    private suspend fun copyFiles(tree: FolderTree, dir: String, hashes: Set<String>) {
        if (hashes.isEmpty()) return
        val present = tree.list(listOf(dir, FolderLayout.FILES)).mapNotNullTo(HashSet()) { FolderLayout.hashOfFileName(it.name) }
        for (hash in hashes) {
            if (hash in present || !blobs.exists(hash)) continue
            val mime = db.blobs().find(hash)?.mime
            tree.copyFrom(listOf(dir, FolderLayout.FILES, FolderLayout.fileName(hash, mime)), blobs.file(hash))
        }
    }

    // ---- Bringing changes in ------------------------------------------------------------

    /**
     * Applies every set of changes in the inbox, newest stamp winning, and
     * returns what they touched together with the names of the files applied.
     * The files are left where they are: remove them with [clearInbox] once the
     * app's copy has been written with the changes in it, so a change is never
     * in neither place.
     */
    suspend fun bringIn(tree: FolderTree): Pair<Incoming, List<String>> = withContext(Dispatchers.IO) {
        val sets = FolderView.readInbox(tree)
        var incoming = Incoming()
        for (set in sets) {
            val changes = set.changes
            incoming += apply(changes.folders, changes.notebooks, changes.pages, changes.elements)
        }
        incoming to sets.map { it.name }
    }

    /** Removes sets of changes that have been brought in. */
    suspend fun clearInbox(tree: FolderTree, names: List<String>) = withContext(Dispatchers.IO) {
        for (name in names) tree.delete(listOf(FolderLayout.INBOX, name))
    }

    /**
     * Brings in everything in the folder that is newer than what the database
     * holds: a library copied there by an earlier install, or by this one before
     * the folder was unlinked. Rows the database holds newer are left alone.
     */
    suspend fun restore(tree: FolderTree): Pair<Incoming, List<String>> = withContext(Dispatchers.IO) {
        val view = FolderView.read(tree)
        var incoming = apply(view.folders.values.toList(), view.notebooks.values.toList(), emptyList(), emptyList())
        for ((notebookId, _) in view.notebooks) {
            val pages = view.pages.values.filter { it.page.notebookId == notebookId }
            val elements = pages.flatMap { view.elementRecords(it.id).values }
            incoming += apply(emptyList(), emptyList(), pages, elements)
            fetchFiles(tree, view, notebookId, pages, elements)
        }
        incoming to view.inbox.map { it.name }
    }

    /** Copies into the blob store the files the restored pages use and the device lacks. */
    private suspend fun fetchFiles(
        tree: FolderTree,
        view: FolderView,
        notebookId: String,
        pages: List<PageRecord>,
        elements: List<ElementRecord>,
    ) {
        val wanted = pages.mapNotNullTo(HashSet()) { it.page.pdf?.blobHash } +
            elements.mapNotNull { (it.element as? ImageElement)?.blob ?: (it.element as? WebElement)?.image }
        for (hash in wanted) {
            if (blobs.exists(hash)) continue
            val path = view.filePath(notebookId, hash) ?: continue
            val bytes = tree.read(path) ?: continue
            val stored = blobs.put(ByteArrayInputStream(bytes))
            if (stored.hash != hash) {
                // Not the file its name claims: keep nothing.
                blobs.delete(stored.hash)
                continue
            }
            db.blobs().upsert(BlobRow(hash, stored.size, mimeOf(path.last()), wallClock()))
        }
    }

    private fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "pdf" -> "application/pdf"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        else -> "application/octet-stream"
    }

    /** Writes the rows that are newer than the database's, all at once. */
    private suspend fun apply(
        folders: List<FolderRecord>,
        notebooks: List<NotebookRecord>,
        pages: List<PageRecord>,
        elements: List<ElementRecord>,
    ): Incoming {
        if (folders.isEmpty() && notebooks.isEmpty() && pages.isEmpty() && elements.isEmpty()) return Incoming()
        val now = wallClock()
        val touchedNotebooks = HashSet<String>()
        val touchedPages = HashSet<String>()
        val pageLists = HashSet<String>()
        var latest = 0L
        db.withTransaction {
            for (record in folders) {
                val existing = dao.folder(record.id)
                if (existing != null && record.stamp <= existing.stamp) continue
                db.folders().upsert(record.toRow())
                latest = maxOf(latest, record.stamp)
            }
            for (record in notebooks) {
                val existing = dao.notebook(record.id)
                if (existing != null && record.stamp <= existing.stamp) continue
                db.notebooks().upsert(record.toRow(existing, now))
                touchedNotebooks += record.id
                latest = maxOf(latest, record.stamp)
            }
            for (record in pages) {
                val existing = dao.page(record.id)
                if (existing != null && record.stamp <= existing.stamp) continue
                db.pages().upsert(record.toRow())
                touchedNotebooks += record.page.notebookId
                pageLists += record.page.notebookId
                latest = maxOf(latest, record.stamp)
            }
            for (chunk in elements.chunked(QUERY_CHUNK)) {
                val existing = dao.elements(chunk.map { it.id }).associateBy { it.id }
                val rows = chunk.mapNotNull { record ->
                    val current = existing[record.id]
                    if (current != null && record.stamp <= current.stamp) return@mapNotNull null
                    record.toRow(current)?.also {
                        touchedPages += record.pageId
                        latest = maxOf(latest, record.stamp)
                    }
                }
                if (rows.isNotEmpty()) db.elements().upsertAll(rows)
            }
            if (touchedPages.isNotEmpty()) {
                touchedPages.chunked(QUERY_CHUNK).flatMap { dao.owners(it) }.mapTo(touchedNotebooks) { it.notebookId }
            }
            for (id in touchedNotebooks) db.notebooks().markContentChanged(id, now)
        }
        if (latest > 0L) stamps.observe(latest)
        return Incoming(touchedNotebooks, touchedPages, pageLists)
    }

    private companion object {
        /** How far back each pass looks for changes, in stamp units: five seconds. */
        val LOOK_BACK = HlcClock.pack(5_000L, 0)

        /** SQLite caps the parameters of one statement; stay well under. */
        const val QUERY_CHUNK = 500

        val README = """
            This folder holds a copy of your notebooks from Bansho, in an open format.

            Each notebook is a directory ending in .bansho. Bansho writes these and
            keeps them up to date: please do not edit them by hand.

            Other tools, such as the Bansho connector for Claude, can read the
            notebooks here and add to them. They write their changes to the inbox
            directory, and Bansho brings them in the next time it is open.

            The format is described at https://github.com/kraten/bansho/blob/main/docs/spec/folder-format.md
        """.trimIndent() + "\n"
    }
}
