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
) : Record

data class PageRecord(
    val page: Page,
    override val stamp: Long,
    override val deleted: Boolean = false,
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
) : Record {
    override val deleted: Boolean get() = element == null
}

/**
 * The newer of two copies of a row: [incoming] wins only with a larger stamp,
 * so a copy that comes round again changes nothing.
 */
fun <T : Record> newer(existing: T?, incoming: T): T =
    if (existing == null || incoming.stamp > existing.stamp) incoming else existing

/** Folds copies of rows into one map, keeping the newest copy of each. */
fun <T : Record> MutableMap<String, T>.fold(records: Iterable<T>) {
    for (record in records) this[record.id] = newer(this[record.id], record)
}
