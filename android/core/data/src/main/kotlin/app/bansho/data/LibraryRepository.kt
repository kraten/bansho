package app.bansho.data

import androidx.room.withTransaction
import app.bansho.data.db.BanshoDatabase
import app.bansho.data.db.FolderRow
import app.bansho.data.db.NotebookRow
import app.bansho.model.Affine
import app.bansho.model.Folder
import app.bansho.model.Ids
import app.bansho.model.ImageCodec
import app.bansho.model.MalformedElementException
import app.bansho.model.Notebook
import app.bansho.model.OrderKey
import app.bansho.model.Page
import app.bansho.model.PageSize
import app.bansho.model.Paper
import app.bansho.model.WebCodec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Everything the library screen does: notebooks, folders, trash. */
class LibraryRepository(
    private val db: BanshoDatabase,
    private val stamps: Stamps,
    private val blobs: BlobStore,
) {
    /** Every live notebook, trashed ones included. Callers filter and sort. */
    fun observeNotebooks(): Flow<List<NotebookSummary>> =
        db.notebooks().observeSummaries().map { rows -> rows.map { it.toModel() } }

    fun observeFolders(): Flow<List<Folder>> =
        db.folders().observeAll().map { rows -> rows.map { it.toModel() } }

    suspend fun createNotebook(
        title: String,
        folderId: String?,
        paper: Paper,
        pageSize: PageSize,
        cover: Int,
    ): Notebook {
        val now = stamps.now()
        val row = NotebookRow(
            id = Ids.next(now),
            folderId = folderId,
            title = cleanTitle(title),
            cover = cover,
            template = paper.template.id,
            tone = paper.tone.id,
            pageWidth = pageSize.width,
            pageHeight = pageSize.height,
            favorite = false,
            createdAt = now,
            openedAt = now,
            contentAt = now,
            trashedAt = null,
            stamp = stamps.next(),
        )
        val firstPage = Page(
            id = Ids.next(now),
            notebookId = row.id,
            orderKey = OrderKey.FIRST,
            size = pageSize,
            paper = paper,
            pdf = null,
        )
        db.withTransaction {
            db.notebooks().upsert(row)
            db.pages().upsert(firstPage.toRow(stamps.next()))
        }
        return row.toModel()
    }

    suspend fun renameNotebook(id: String, title: String) = edit(id) { it.copy(title = cleanTitle(title)) }

    suspend fun setFavorite(id: String, favorite: Boolean) = edit(id) { it.copy(favorite = favorite) }

    suspend fun setCover(id: String, cover: Int) = edit(id) { it.copy(cover = cover) }

    suspend fun moveNotebook(id: String, folderId: String?) = edit(id) { it.copy(folderId = folderId) }

    suspend fun trashNotebook(id: String) = edit(id) { it.copy(trashedAt = stamps.now()) }

    suspend fun restoreNotebook(id: String) = edit(id) { row ->
        // If the folder it lived in has since been deleted, it returns to the top level.
        val folderStillThere = row.folderId?.let { db.folders().find(it) != null } ?: true
        row.copy(trashedAt = null, folderId = if (folderStillThere) row.folderId else null)
    }

    suspend fun markOpened(id: String) = db.notebooks().markOpened(id, stamps.now())

    /** Removes a notebook for good. Its pages and ink go with it. */
    suspend fun deleteNotebookForever(id: String) {
        db.withTransaction {
            val row = db.notebooks().find(id) ?: return@withTransaction
            db.notebooks().upsert(row.copy(deleted = true, dirty = true, stamp = stamps.next()))
            db.pages().markAllDeleted(id, stamps.next())
        }
        purge()
    }

    suspend fun emptyTrash() {
        val trashed = db.notebooks().listTrashed()
        db.withTransaction {
            for (row in trashed) {
                db.notebooks().upsert(row.copy(deleted = true, dirty = true, stamp = stamps.next()))
                db.pages().markAllDeleted(row.id, stamps.next())
            }
        }
        purge()
    }

    /** Deletes notebooks that have sat in the trash longer than [retentionMillis]. */
    suspend fun expireTrash(retentionMillis: Long = TRASH_RETENTION_MILLIS) {
        val cutoff = stamps.now() - retentionMillis
        val expired = db.notebooks().listTrashed().filter { (it.trashedAt ?: Long.MAX_VALUE) < cutoff }
        if (expired.isEmpty()) return
        db.withTransaction {
            for (row in expired) {
                db.notebooks().upsert(row.copy(deleted = true, dirty = true, stamp = stamps.next()))
                db.pages().markAllDeleted(row.id, stamps.next())
            }
        }
        purge()
    }

    /** A full copy: same pages and ink under new ids, placed next to the original. */
    suspend fun duplicateNotebook(id: String, copyTitle: String): Notebook? {
        val source = db.notebooks().find(id) ?: return null
        val now = stamps.now()
        val copy = source.copy(
            id = Ids.next(now),
            title = cleanTitle(copyTitle),
            favorite = false,
            createdAt = now,
            openedAt = now,
            contentAt = now,
            trashedAt = null,
            stamp = stamps.next(),
            dirty = true,
            synced = false,
        )
        db.withTransaction {
            db.notebooks().upsert(copy)
            for (page in db.pages().list(id)) {
                val newPageId = Ids.next()
                db.pages().upsert(
                    page.copy(
                        id = newPageId,
                        notebookId = copy.id,
                        stamp = stamps.next(),
                        dirty = true,
                        synced = false,
                    ),
                )
                val elements = db.elements().list(page.id).map { element ->
                    element.copy(
                        id = Ids.next(),
                        pageId = newPageId,
                        stamp = stamps.next(),
                        dirty = true,
                        synced = false,
                    )
                }
                elements.chunked(WRITE_CHUNK).forEach { db.elements().upsertAll(it) }
            }
        }
        return copy.toModel()
    }

    suspend fun createFolder(name: String, parentId: String?): Folder {
        val now = stamps.now()
        val row = FolderRow(
            id = Ids.next(now),
            parentId = parentId,
            name = cleanTitle(name, fallback = "Folder"),
            createdAt = now,
            stamp = stamps.next(),
        )
        db.folders().upsert(row)
        return row.toModel()
    }

    /**
     * Paints a folder one of the folder colours, or, given [Folder.AUTO_COLOUR],
     * hands the choice back to its id.
     */
    suspend fun setFolderColour(id: String, colour: Int) {
        val row = db.folders().find(id) ?: return
        db.folders().upsert(
            row.copy(colour = colour.coerceAtLeast(Folder.AUTO_COLOUR), stamp = stamps.next(), dirty = true),
        )
    }

    /**
     * Moves a folder, and everything in it, into another folder, or to the top
     * of the library when [parentId] is null. A folder never goes into itself or
     * into a folder inside it, and never into a folder that is not there: such a
     * move is refused, and false returned.
     */
    suspend fun moveFolder(id: String, parentId: String?): Boolean = db.withTransaction {
        val folder = db.folders().find(id) ?: return@withTransaction false
        if (parentId != null) {
            val all = db.folders().listAll().associateBy { it.id }
            if (parentId !in all) return@withTransaction false
            // Walk up from where it would go. Meeting the folder itself on the way means a loop.
            var cursor: String? = parentId
            val seen = HashSet<String>()
            while (cursor != null && seen.add(cursor)) {
                if (cursor == id) return@withTransaction false
                cursor = all[cursor]?.parentId
            }
        }
        if (folder.parentId != parentId) {
            db.folders().upsert(folder.copy(parentId = parentId, stamp = stamps.next(), dirty = true))
        }
        true
    }

    suspend fun renameFolder(id: String, name: String) {
        val row = db.folders().find(id) ?: return
        db.folders().upsert(
            row.copy(name = cleanTitle(name, fallback = "Folder"), stamp = stamps.next(), dirty = true),
        )
    }

    /**
     * Deletes a folder without deleting anything inside it: its notebooks and
     * sub-folders move up to the folder's parent.
     */
    suspend fun deleteFolder(id: String) {
        db.withTransaction {
            val folder = db.folders().find(id) ?: return@withTransaction
            for (notebook in db.notebooks().listInFolder(id)) {
                db.notebooks().upsert(
                    notebook.copy(folderId = folder.parentId, stamp = stamps.next(), dirty = true),
                )
            }
            for (child in db.folders().listAll().filter { it.parentId == id }) {
                db.folders().upsert(
                    child.copy(parentId = folder.parentId, stamp = stamps.next(), dirty = true),
                )
            }
            db.folders().upsert(folder.copy(deleted = true, stamp = stamps.next(), dirty = true))
        }
    }

    /**
     * Housekeeping. Removes deletions nobody else needs to hear about, the
     * pages and ink they leave behind, and imported files no page uses any more.
     */
    suspend fun purge() {
        db.withTransaction {
            db.notebooks().purgeTombstones()
            db.folders().purgeTombstones()
            db.pages().purgeTombstones()
            db.pages().purgeOrphans()
            db.elements().purgeTombstones()
            db.elements().purgeOrphans()
        }
        // A file stays while a page uses it: as its PDF background, or as a picture placed on it.
        val pictures = db.elements().picturePayloads().mapNotNull { payload ->
            try {
                ImageCodec.decode(payload).blob
            } catch (damaged: MalformedElementException) {
                null
            }
        }
        // And while a web card shows it as its preview's picture.
        val previews = db.elements().webPayloads().mapNotNull { payload ->
            try {
                WebCodec.decode(payload, "x", "x", 0L, Affine.IDENTITY, null).image
            } catch (damaged: MalformedElementException) {
                null
            }
        }
        val referenced = db.pages().referencedBlobs().toSet() + pictures + previews
        for (hash in db.blobs().allHashes()) {
            if (hash !in referenced) {
                blobs.delete(hash)
                db.blobs().delete(hash)
            }
        }
        blobs.clearIncoming()
    }

    private suspend fun edit(id: String, change: suspend (NotebookRow) -> NotebookRow) {
        db.withTransaction {
            val row = db.notebooks().find(id) ?: return@withTransaction
            db.notebooks().upsert(change(row).copy(stamp = stamps.next(), dirty = true))
        }
    }

    companion object {
        const val MAX_TITLE_LENGTH = 120
        const val TRASH_RETENTION_MILLIS = 30L * 24 * 60 * 60 * 1000
        internal const val WRITE_CHUNK = 400

        /** Trims, strips control characters and caps the length of a name. */
        fun cleanTitle(raw: String, fallback: String = "Untitled"): String {
            val cleaned = raw.filterNot { it.isISOControl() }.trim().take(MAX_TITLE_LENGTH).trim()
            return cleaned.ifEmpty { fallback }
        }
    }
}
