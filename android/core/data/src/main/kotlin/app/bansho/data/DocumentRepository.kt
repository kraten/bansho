package app.bansho.data

import androidx.room.withTransaction
import app.bansho.data.db.BanshoDatabase
import app.bansho.model.Element
import app.bansho.model.Notebook
import app.bansho.model.Page

/** Reads and writes the contents of one notebook: its pages and their ink. */
class DocumentRepository(
    private val db: BanshoDatabase,
    private val stamps: Stamps,
) {
    suspend fun notebook(id: String): Notebook? = db.notebooks().find(id)?.toModel()

    suspend fun pages(notebookId: String): List<Page> = db.pages().list(notebookId).map { it.toModel() }

    /** Elements of a page in stacking order. Rows that cannot be read are skipped. */
    suspend fun elements(pageId: String): List<Element> =
        db.elements().list(pageId).mapNotNull { it.toModel() }

    /** The pictures and web cards on all of a notebook's pages. Rows that cannot be read are skipped. */
    suspend fun picturesIn(notebookId: String): List<Element> =
        db.elements().picturesIn(notebookId).mapNotNull { it.toModel() }

    /** Adds a page, or brings back one that had been deleted (undo). */
    suspend fun savePage(page: Page) {
        db.pages().upsert(page.toRow(stamps.next()))
        contentChanged(page.notebookId)
    }

    suspend fun savePages(notebookId: String, pages: List<Page>) {
        if (pages.isEmpty()) return
        db.withTransaction {
            db.pages().upsertAll(pages.map { it.toRow(stamps.next()) })
        }
        contentChanged(notebookId)
    }

    /** Deletes a page. Its ink is kept until housekeeping so the delete can be undone. */
    suspend fun deletePage(page: Page) {
        db.pages().upsert(page.toRow(stamps.next(), deleted = true))
        contentChanged(page.notebookId)
    }

    /**
     * Applies one edit to a notebook's ink atomically: [removed] ids disappear
     * and [saved] elements are inserted or updated. Erasing part of a stroke,
     * for example, removes one element and saves the pieces left over, and the
     * page must never be stored half way through that.
     */
    suspend fun applyEdit(notebookId: String, removed: List<String>, saved: List<Element>) {
        if (removed.isEmpty() && saved.isEmpty()) return
        db.withTransaction {
            removed.chunked(LibraryRepository.WRITE_CHUNK).forEach { ids ->
                db.elements().markDeleted(ids, stamps.next())
            }
            saved.chunked(LibraryRepository.WRITE_CHUNK).forEach { chunk ->
                db.elements().upsertAll(chunk.map { it.toRow(stamps.next()) })
            }
        }
        contentChanged(notebookId)
    }

    private suspend fun contentChanged(notebookId: String) {
        db.notebooks().markContentChanged(notebookId, stamps.now())
    }
}
