package app.bansho.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert

/** A PDF some page has as its background, and the notebook that page is in. */
data class PlacedPdf(
    @ColumnInfo(name = "pdf_blob") val hash: String,
    @ColumnInfo(name = "notebook_id") val notebookId: String,
)

/**
 * What sync needs from the database: the rows changed here and not yet sent,
 * a way to mark them sent without losing a change made in between, every row
 * in pages for a snapshot, and the settings that sync.
 *
 * Marking sent compares the stamp: a row changed again after it was read
 * keeps its mark and goes with the next set.
 */
@Dao
interface SyncDao {
    // ---- Changed here, not sent ----------------------------------------------------------

    @Query("SELECT * FROM folders WHERE dirty = 1 ORDER BY id LIMIT :limit")
    suspend fun dirtyFolders(limit: Int): List<FolderRow>

    @Query("SELECT * FROM notebooks WHERE dirty = 1 ORDER BY id LIMIT :limit")
    suspend fun dirtyNotebooks(limit: Int): List<NotebookRow>

    @Query("SELECT * FROM pages WHERE dirty = 1 ORDER BY id LIMIT :limit")
    suspend fun dirtyPages(limit: Int): List<PageRow>

    @Query("SELECT * FROM elements WHERE dirty = 1 AND id > :after ORDER BY id LIMIT :limit")
    suspend fun dirtyElements(after: String, limit: Int): List<ElementRow>

    @Query("SELECT * FROM settings WHERE dirty = 1 ORDER BY name LIMIT :limit")
    suspend fun dirtySettings(limit: Int): List<SettingRow>

    @Query(
        """
        SELECT (SELECT COUNT(*) FROM folders WHERE dirty = 1) + (SELECT COUNT(*) FROM notebooks WHERE dirty = 1)
            + (SELECT COUNT(*) FROM pages WHERE dirty = 1) + (SELECT COUNT(*) FROM elements WHERE dirty = 1)
            + (SELECT COUNT(*) FROM settings WHERE dirty = 1)
        """,
    )
    suspend fun dirtyCount(): Int

    @Query("UPDATE folders SET dirty = 0, synced = 1, origin = CASE WHEN origin = '' THEN :device ELSE origin END WHERE id = :id AND stamp = :stamp")
    suspend fun sentFolder(id: String, stamp: Long, device: String)

    @Query("UPDATE notebooks SET dirty = 0, synced = 1, origin = CASE WHEN origin = '' THEN :device ELSE origin END WHERE id = :id AND stamp = :stamp")
    suspend fun sentNotebook(id: String, stamp: Long, device: String)

    @Query("UPDATE pages SET dirty = 0, synced = 1, origin = CASE WHEN origin = '' THEN :device ELSE origin END WHERE id = :id AND stamp = :stamp")
    suspend fun sentPage(id: String, stamp: Long, device: String)

    @Query("UPDATE elements SET dirty = 0, synced = 1, origin = CASE WHEN origin = '' THEN :device ELSE origin END WHERE id = :id AND stamp = :stamp")
    suspend fun sentElement(id: String, stamp: Long, device: String)

    @Query("UPDATE settings SET dirty = 0, synced = 1, origin = CASE WHEN origin = '' THEN :device ELSE origin END WHERE name = :name AND stamp = :stamp")
    suspend fun sentSetting(name: String, stamp: Long, device: String)

    /** Everything is news to a store this device has not written to before. Stamps stay as they are. */
    @Query("UPDATE folders SET dirty = 1")
    suspend fun resendFolders()

    @Query("UPDATE notebooks SET dirty = 1")
    suspend fun resendNotebooks()

    @Query("UPDATE pages SET dirty = 1")
    suspend fun resendPages()

    @Query("UPDATE elements SET dirty = 1")
    suspend fun resendElements()

    @Query("UPDATE settings SET dirty = 1")
    suspend fun resendSettings()

    // ---- Every row, for a snapshot -------------------------------------------------------

    @Query("SELECT * FROM folders ORDER BY id")
    suspend fun allFolders(): List<FolderRow>

    @Query("SELECT * FROM notebooks ORDER BY id")
    suspend fun allNotebooks(): List<NotebookRow>

    @Query("SELECT * FROM pages WHERE id > :after ORDER BY id LIMIT :limit")
    suspend fun pagesAfter(after: String, limit: Int): List<PageRow>

    @Query("SELECT * FROM elements WHERE id > :after ORDER BY id LIMIT :limit")
    suspend fun elementsAfter(after: String, limit: Int): List<ElementRow>

    @Query("SELECT * FROM settings ORDER BY name")
    suspend fun allSettings(): List<SettingRow>

    // ---- Bringing rows in ----------------------------------------------------------------

    @Query("SELECT * FROM pages WHERE id IN (:ids)")
    suspend fun pages(ids: List<String>): List<PageRow>

    @Query("SELECT * FROM notebooks WHERE id IN (:ids)")
    suspend fun notebooks(ids: List<String>): List<NotebookRow>

    @Query("SELECT * FROM folders WHERE id IN (:ids)")
    suspend fun folders(ids: List<String>): List<FolderRow>

    /** A notebook's content changed on another device at [time]: it moves up the recent list, never down. */
    @Query("UPDATE notebooks SET content_at = MAX(content_at, :time) WHERE id = :id")
    suspend fun contentChangedAt(id: String, time: Long)

    // ---- Settings ------------------------------------------------------------------------

    @Upsert
    suspend fun upsertSetting(row: SettingRow)

    @Upsert
    suspend fun upsertSettings(rows: List<SettingRow>)

    @Query("SELECT * FROM settings WHERE name = :name")
    suspend fun setting(name: String): SettingRow?

    @Query("SELECT * FROM settings WHERE name IN (:names)")
    suspend fun settings(names: List<String>): List<SettingRow>

    @Query("SELECT MAX(stamp) FROM settings")
    suspend fun maxSettingStamp(): Long?

    // ---- Stored files --------------------------------------------------------------------

    /** Every file a live page uses as its background, with each notebook that has such a page. */
    @Query("SELECT DISTINCT pdf_blob, notebook_id FROM pages WHERE pdf_blob IS NOT NULL AND deleted = 0")
    suspend fun livePdfs(): List<PlacedPdf>
}
