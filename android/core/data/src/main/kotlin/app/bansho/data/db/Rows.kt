package app.bansho.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/*
 * Database rows.
 *
 * Every synced table carries the same three bookkeeping columns, so that
 * turning sync on later needs no data migration:
 *
 *   stamp    hybrid logical clock value of the last change; the larger stamp
 *            wins when two devices changed the same row.
 *   deleted  tombstone. A deleted row stays until every device has seen the
 *            deletion, otherwise it would come back from a device that had not.
 *   dirty    the row has changes the server has not confirmed.
 *   synced   the server has seen this row at least once. A tombstone that was
 *            never synced is known to nobody else and can simply be removed.
 *            Once set it stays set: a trigger puts it back if a write clears it.
 *   origin   the device that made this version, for the rare tie of two equal
 *            stamps; empty for a change made on this device. A trigger empties
 *            it whenever this device changes the row. Added in version 4.
 *
 * There are no foreign key constraints on purpose: rows from another device
 * can arrive child-first, and a constraint would reject them.
 */

@Entity(tableName = "folders", indices = [Index("parent_id")])
data class FolderRow(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "parent_id") val parentId: String?,
    val name: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** Index into the folder colours, or -1 for the colour the folder's id picks. Added in version 2. */
    @ColumnInfo(defaultValue = "-1") val colour: Int = -1,
    val stamp: Long,
    val deleted: Boolean = false,
    val dirty: Boolean = true,
    val synced: Boolean = false,
    @ColumnInfo(defaultValue = "") val origin: String = "",
)

@Entity(tableName = "notebooks", indices = [Index("folder_id")])
data class NotebookRow(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "folder_id") val folderId: String?,
    val title: String,
    val cover: Int,
    val template: String,
    val tone: String,
    @ColumnInfo(name = "page_width") val pageWidth: Float,
    @ColumnInfo(name = "page_height") val pageHeight: Float,
    val favorite: Boolean,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    /** Local only: when this device last opened the notebook. */
    @ColumnInfo(name = "opened_at") val openedAt: Long,
    /** Local only: when ink or pages last changed. Drives "recent" and covers. */
    @ColumnInfo(name = "content_at") val contentAt: Long,
    @ColumnInfo(name = "trashed_at") val trashedAt: Long?,
    val stamp: Long,
    val deleted: Boolean = false,
    val dirty: Boolean = true,
    val synced: Boolean = false,
    @ColumnInfo(defaultValue = "") val origin: String = "",
)

@Entity(
    tableName = "pages",
    indices = [Index(value = ["notebook_id", "order_key"])],
)
data class PageRow(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "notebook_id") val notebookId: String,
    @ColumnInfo(name = "order_key") val orderKey: String,
    val width: Float,
    val height: Float,
    val template: String,
    val tone: String,
    @ColumnInfo(name = "pdf_blob") val pdfBlob: String?,
    @ColumnInfo(name = "pdf_page") val pdfPage: Int?,
    val stamp: Long,
    val deleted: Boolean = false,
    val dirty: Boolean = true,
    val synced: Boolean = false,
    @ColumnInfo(defaultValue = "") val origin: String = "",
)

@Entity(tableName = "elements", indices = [Index("page_id")])
data class ElementRow(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "page_id") val pageId: String,
    /** What the element is. See [ElementKinds]. */
    val kind: Int,
    val z: Long,
    @ColumnInfo(name = "brush_kind") val brushKind: Int,
    val color: Int,
    val size: Float,
    val shape: Int?,
    @ColumnInfo(name = "ta") val ta: Float,
    @ColumnInfo(name = "tb") val tb: Float,
    @ColumnInfo(name = "tc") val tc: Float,
    @ColumnInfo(name = "td") val td: Float,
    @ColumnInfo(name = "te") val te: Float,
    @ColumnInfo(name = "tf") val tf: Float,
    /** Kind-specific bytes. For a stroke: the samples in StrokeCodec format. For a sticker: StickerCodec format. */
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val payload: ByteArray,
    /** Where touching the element leads: a web address or `bansho://page/<id>`. Added in version 3. */
    val link: String? = null,
    val stamp: Long,
    val deleted: Boolean = false,
    val dirty: Boolean = true,
    val synced: Boolean = false,
    @ColumnInfo(defaultValue = "") val origin: String = "",
) {
    // Arrays compare by reference in a data class; rows are compared by id and stamp.
    override fun equals(other: Any?): Boolean =
        other is ElementRow && other.id == id && other.stamp == stamp && other.deleted == deleted

    override fun hashCode(): Int = 31 * id.hashCode() + stamp.hashCode()
}

/** Stored values of [ElementRow.kind]. Never renumber. */
object ElementKinds {
    const val STROKE = 1

    /** A picture from the sticker shelf. Its payload is in StickerCodec format; `color` holds its tint, 0 for none. */
    const val STICKER = 2

    /** Typed text. Its payload is in TextCodec format; `color` holds the colour of the letters. */
    const val TEXT = 3

    /** A picture brought in from outside, kept in the blob store. Its payload is in ImageCodec format. */
    const val IMAGE = 4

    /** A shape or a line drawn with a style. Its payload is in VectorCodec format; `color` holds its outline colour. */
    const val VECTOR = 5

    /** A web address shown as a link, a preview card or a video. Its payload is in WebCodec format. */
    const val WEB = 6

    /** A table of typed words. Its payload is in TableCodec format; `color` holds the colour of its words and rules. */
    const val TABLE = 7
}

/**
 * One setting that syncs between devices, as the sync engine keeps it. The
 * app's own settings store holds the value the app reads; this keeps the
 * value's stamp, so the newest change wins here as everywhere. Added in version 4.
 *
 * @property value the setting as text, or null when it went back to its default.
 */
@Entity(tableName = "settings")
data class SettingRow(
    @PrimaryKey val name: String,
    val value: String?,
    val stamp: Long,
    val deleted: Boolean = false,
    val dirty: Boolean = true,
    val synced: Boolean = false,
    @ColumnInfo(defaultValue = "") val origin: String = "",
)

/** A file in the blob store: an imported PDF or image, addressed by content hash. */
@Entity(tableName = "blobs")
data class BlobRow(
    @PrimaryKey val hash: String,
    val size: Long,
    val mime: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/** A notebook plus the numbers the library shows next to it. */
data class NotebookSummaryRow(
    @androidx.room.Embedded val notebook: NotebookRow,
    @ColumnInfo(name = "page_count") val pageCount: Int,
    @ColumnInfo(name = "first_page_id") val firstPageId: String?,
)
