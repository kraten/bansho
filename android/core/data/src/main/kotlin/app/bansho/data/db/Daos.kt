package app.bansho.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** What an element that shows a stored file stores, and the notebook it is in, when its page is here. */
class PlacedPayload(
    val payload: ByteArray,
    @ColumnInfo(name = "notebook_id") val notebookId: String?,
)

@Dao
interface FolderDao {
    @Upsert
    suspend fun upsert(row: FolderRow)

    @Query("SELECT * FROM folders WHERE deleted = 0 ORDER BY name COLLATE NOCASE, id")
    fun observeAll(): Flow<List<FolderRow>>

    @Query("SELECT * FROM folders WHERE deleted = 0")
    suspend fun listAll(): List<FolderRow>

    @Query("SELECT * FROM folders WHERE id = :id AND deleted = 0")
    suspend fun find(id: String): FolderRow?

    @Query("SELECT MAX(stamp) FROM folders")
    suspend fun maxStamp(): Long?

    @Query("DELETE FROM folders WHERE deleted = 1 AND synced = 0")
    suspend fun purgeTombstones(): Int
}

@Dao
interface NotebookDao {
    @Upsert
    suspend fun upsert(row: NotebookRow)

    @Query("SELECT * FROM notebooks WHERE id = :id AND deleted = 0")
    suspend fun find(id: String): NotebookRow?

    @Query(
        """
        SELECT n.*,
            (SELECT COUNT(*) FROM pages p WHERE p.notebook_id = n.id AND p.deleted = 0) AS page_count,
            (SELECT p.id FROM pages p WHERE p.notebook_id = n.id AND p.deleted = 0
                ORDER BY p.order_key, p.id LIMIT 1) AS first_page_id
        FROM notebooks n
        WHERE n.deleted = 0
        """,
    )
    fun observeSummaries(): Flow<List<NotebookSummaryRow>>

    @Query("SELECT * FROM notebooks WHERE deleted = 0 AND folder_id = :folderId")
    suspend fun listInFolder(folderId: String): List<NotebookRow>

    @Query("SELECT * FROM notebooks WHERE deleted = 0 AND trashed_at IS NOT NULL")
    suspend fun listTrashed(): List<NotebookRow>

    @Query("UPDATE notebooks SET opened_at = :time WHERE id = :id")
    suspend fun markOpened(id: String, time: Long)

    @Query("UPDATE notebooks SET content_at = :time WHERE id = :id")
    suspend fun markContentChanged(id: String, time: Long)

    @Query("SELECT MAX(stamp) FROM notebooks")
    suspend fun maxStamp(): Long?

    @Query("DELETE FROM notebooks WHERE deleted = 1 AND synced = 0")
    suspend fun purgeTombstones(): Int
}

@Dao
interface PageDao {
    @Upsert
    suspend fun upsert(row: PageRow)

    @Upsert
    suspend fun upsertAll(rows: List<PageRow>)

    @Query("SELECT * FROM pages WHERE notebook_id = :notebookId AND deleted = 0 ORDER BY order_key, id")
    suspend fun list(notebookId: String): List<PageRow>

    @Query("SELECT * FROM pages WHERE id = :id")
    suspend fun find(id: String): PageRow?

    @Query("SELECT COUNT(*) FROM pages WHERE notebook_id = :notebookId AND deleted = 0")
    suspend fun count(notebookId: String): Int

    @Query("UPDATE pages SET deleted = 1, dirty = 1, stamp = :stamp WHERE notebook_id = :notebookId AND deleted = 0")
    suspend fun markAllDeleted(notebookId: String, stamp: Long)

    @Query("SELECT DISTINCT pdf_blob FROM pages WHERE pdf_blob IS NOT NULL")
    suspend fun referencedBlobs(): List<String>

    @Query("SELECT MAX(stamp) FROM pages")
    suspend fun maxStamp(): Long?

    @Query("DELETE FROM pages WHERE deleted = 1 AND synced = 0")
    suspend fun purgeTombstones(): Int

    /** Pages whose notebook row is gone: left behind by a purge of that notebook. */
    @Query("DELETE FROM pages WHERE synced = 0 AND notebook_id NOT IN (SELECT id FROM notebooks)")
    suspend fun purgeOrphans(): Int
}

@Dao
interface ElementDao {
    @Upsert
    suspend fun upsertAll(rows: List<ElementRow>)

    @Query("SELECT * FROM elements WHERE page_id = :pageId AND deleted = 0 ORDER BY z, id")
    suspend fun list(pageId: String): List<ElementRow>

    @Query("UPDATE elements SET deleted = 1, dirty = 1, stamp = :stamp WHERE id IN (:ids)")
    suspend fun markDeleted(ids: List<String>, stamp: Long)

    /**
     * Deletes everything on a notebook's pages, for a notebook deleted for good.
     * What it was is dropped too: nothing can bring it back, and a synced
     * deletion needs only the row's id.
     */
    @Query(
        "UPDATE elements SET deleted = 1, dirty = 1, stamp = :stamp, payload = X'' " +
            "WHERE deleted = 0 AND page_id IN (SELECT id FROM pages WHERE notebook_id = :notebookId)",
    )
    suspend fun markNotebookDeleted(notebookId: String, stamp: Long)

    @Query("SELECT COUNT(*) FROM elements WHERE page_id = :pageId AND deleted = 0")
    suspend fun count(pageId: String): Int

    @Query("SELECT MAX(stamp) FROM elements")
    suspend fun maxStamp(): Long?

    @Query("DELETE FROM elements WHERE deleted = 1 AND synced = 0")
    suspend fun purgeTombstones(): Int

    /** What every picture on a page stores: each names the file its pixels are in. */
    @Query(
        "SELECT e.payload, p.notebook_id FROM elements e LEFT JOIN pages p ON p.id = e.page_id " +
            "WHERE e.kind = 4 AND e.deleted = 0",
    )
    suspend fun picturePayloads(): List<PlacedPayload>

    /** What every web card stores: each may name the file its preview's picture is in. */
    @Query(
        "SELECT e.payload, p.notebook_id FROM elements e LEFT JOIN pages p ON p.id = e.page_id " +
            "WHERE e.kind = 6 AND e.deleted = 0",
    )
    suspend fun webPayloads(): List<PlacedPayload>

    /** The pictures and web cards on a notebook's pages: everything that may show a stored file. */
    @Query(
        "SELECT * FROM elements WHERE kind IN (4, 6) AND deleted = 0 " +
            "AND page_id IN (SELECT id FROM pages WHERE notebook_id = :notebookId AND deleted = 0)",
    )
    suspend fun picturesIn(notebookId: String): List<ElementRow>

    /** Elements whose page row is gone: left behind by a purge of that page. */
    @Query("DELETE FROM elements WHERE synced = 0 AND page_id NOT IN (SELECT id FROM pages)")
    suspend fun purgeOrphans(): Int
}

@Dao
interface BlobDao {
    @Upsert
    suspend fun upsert(row: BlobRow)

    @Query("SELECT * FROM blobs WHERE hash = :hash")
    suspend fun find(hash: String): BlobRow?

    @Query("SELECT hash FROM blobs")
    suspend fun allHashes(): List<String>

    @Query("DELETE FROM blobs WHERE hash = :hash")
    suspend fun delete(hash: String)
}
