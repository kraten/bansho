package app.bansho.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Query

/** A page and the notebook it is in. */
data class PageOwner(
    val id: String,
    @ColumnInfo(name = "notebook_id") val notebookId: String,
)

/**
 * What the linked folder needs from the database: every row, deleted ones
 * included, since a deletion has to reach the folder too, and which rows
 * changed after a given stamp.
 */
@Dao
interface LinkedDao {
    @Query("SELECT * FROM folders")
    suspend fun allFolders(): List<FolderRow>

    @Query("SELECT * FROM folders WHERE id = :id")
    suspend fun folder(id: String): FolderRow?

    @Query("SELECT COUNT(*) FROM folders WHERE stamp > :since")
    suspend fun foldersChangedSince(since: Long): Int

    @Query("SELECT * FROM notebooks WHERE id = :id")
    suspend fun notebook(id: String): NotebookRow?

    @Query("SELECT id FROM notebooks")
    suspend fun notebookIds(): List<String>

    @Query("SELECT id FROM notebooks WHERE stamp > :since")
    suspend fun notebooksChangedSince(since: Long): List<String>

    @Query("SELECT * FROM pages WHERE notebook_id = :notebookId ORDER BY order_key, id")
    suspend fun allPages(notebookId: String): List<PageRow>

    @Query("SELECT * FROM pages WHERE id = :id")
    suspend fun page(id: String): PageRow?

    @Query("SELECT DISTINCT notebook_id FROM pages WHERE stamp > :since")
    suspend fun notebooksWithPagesChangedSince(since: Long): List<String>

    @Query("SELECT id, notebook_id FROM pages WHERE id IN (:ids)")
    suspend fun owners(ids: List<String>): List<PageOwner>

    @Query("SELECT * FROM elements WHERE page_id = :pageId ORDER BY z, id")
    suspend fun allElements(pageId: String): List<ElementRow>

    @Query("SELECT * FROM elements WHERE id IN (:ids)")
    suspend fun elements(ids: List<String>): List<ElementRow>

    @Query("SELECT DISTINCT page_id FROM elements WHERE stamp > :since")
    suspend fun pagesWithElementsChangedSince(since: Long): List<String>
}
