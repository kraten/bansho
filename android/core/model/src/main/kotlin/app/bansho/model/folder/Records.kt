package app.bansho.model.folder

import app.bansho.model.Element
import app.bansho.model.Page
import app.bansho.model.PageSize
import app.bansho.model.Paper

/**
 * One row of a library, as a linked folder keeps it: what it is, plus the
 * clock stamp that decides which copy is newest when two copies meet.
 *
 * A record with [deleted] set is a deletion, kept so that an older copy of
 * the row arriving later cannot bring it back.
 */
sealed interface Record {
    val id: String
    val stamp: Long
    val deleted: Boolean

    /**
     * The id of the device that made this version, or empty when it is not
     * known. It only matters when two versions carry the same stamp: see [newer].
     */
    val origin: String
}

data class FolderRecord(
    override val id: String,
    val name: String,
    val parentId: String?,
    /** Index into the folder colours, or -1 for the colour the folder's id picks. */
    val colour: Int,
    val createdAt: Long,
    override val stamp: Long,
    override val deleted: Boolean = false,
    override val origin: String = "",
) : Record

/**
 * A notebook's own row. Its pages and their ink are records of their own.
 *
 * @property contentAt when ink or pages last changed, in wall-clock milliseconds.
 * @property trashedAt when the notebook was put in the trash, or null.
 */
data class NotebookRecord(
    override val id: String,
    val title: String,
    val folderId: String?,
    val cover: Int,
    val paper: Paper,
    val pageSize: PageSize,
    val favorite: Boolean,
    val createdAt: Long,
    val contentAt: Long,
    val trashedAt: Long?,
    override val stamp: Long,
    override val deleted: Boolean = false,
    override val origin: String = "",
) : Record

data class PageRecord(
    val page: Page,
    override val stamp: Long,
    override val deleted: Boolean = false,
    override val origin: String = "",
) : Record {
    override val id: String get() = page.id
}

/**
 * Something on a page, or the deletion of it.
 *
 * @property element what is on the page, or null when this records that it was removed.
 */
data class ElementRecord(
    override val id: String,
    val pageId: String,
    override val stamp: Long,
    val element: Element?,
    override val origin: String = "",
) : Record {
    override val deleted: Boolean get() = element == null
}

/**
 * One setting the person wants the same on every device, keyed by name. See
 * `docs/spec/sync-format.md` for the keys.
 *
 * @property value the setting as text, or null when it went back to its default.
 */
data class SettingRecord(
    val key: String,
    val value: String?,
    override val stamp: Long,
    override val origin: String = "",
) : Record {
    override val id: String get() = key
    override val deleted: Boolean get() = value == null
}

/**
 * Whether a version stamped [stamp] by [origin] replaces one stamped
 * [currentStamp] by [currentOrigin]: the larger stamp wins, and of two equal
 * stamps, made by two devices in the same millisecond, the larger origin as
 * text. Every device that sees both versions keeps the same one, whichever
 * arrives first; a version that comes round again changes nothing.
 */
fun wins(stamp: Long, origin: String, currentStamp: Long, currentOrigin: String): Boolean =
    stamp > currentStamp || (stamp == currentStamp && origin > currentOrigin)

/** The newer of two copies of a row, by [wins]. */
fun <T : Record> newer(existing: T?, incoming: T): T =
    if (existing == null || wins(incoming.stamp, incoming.origin, existing.stamp, existing.origin)) incoming else existing

/** Folds copies of rows into one map, keeping the newest copy of each. */
fun <T : Record> MutableMap<String, T>.fold(records: Iterable<T>) {
    for (record in records) this[record.id] = newer(this[record.id], record)
}
