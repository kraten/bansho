package app.bansho.data.linked

import app.bansho.data.db.ElementRow
import app.bansho.data.db.FolderRow
import app.bansho.data.db.NotebookRow
import app.bansho.data.db.PageRow
import app.bansho.data.toModel
import app.bansho.data.toRow
import app.bansho.model.PageSize
import app.bansho.model.Paper
import app.bansho.model.PaperTemplate
import app.bansho.model.PaperTone
import app.bansho.model.folder.ElementRecord
import app.bansho.model.folder.FolderRecord
import app.bansho.model.folder.NotebookRecord
import app.bansho.model.folder.PageRecord

/*
 * Rows of the database and records of a linked folder, each way.
 *
 * A row that arrives from the folder is marked dirty and unsynced, like any
 * row changed on this device: to a sync service, if one comes, it is news.
 */

internal fun FolderRow.toRecord() = FolderRecord(id, name, parentId, colour, createdAt, stamp, deleted)

internal fun FolderRecord.toRow() = FolderRow(
    id = id,
    parentId = parentId,
    name = name,
    createdAt = createdAt,
    colour = colour,
    stamp = stamp,
    deleted = deleted,
)

internal fun NotebookRow.toRecord() = NotebookRecord(
    id = id,
    title = title,
    folderId = folderId,
    cover = cover,
    paper = Paper(PaperTemplate.fromId(template), PaperTone.fromId(tone)),
    pageSize = PageSize(
        pageWidth.takeIf { it.isFinite() }?.coerceIn(PageSize.MIN_SIDE, PageSize.MAX_SIDE) ?: PageSize.A4.width,
        pageHeight.takeIf { it.isFinite() }?.coerceIn(PageSize.MIN_SIDE, PageSize.MAX_SIDE) ?: PageSize.A4.height,
    ),
    favorite = favorite,
    createdAt = createdAt,
    contentAt = contentAt,
    trashedAt = trashedAt,
    stamp = stamp,
    deleted = deleted,
)

/** The record as a row. What only this device knows, when the notebook was last opened, is kept from [existing]. */
internal fun NotebookRecord.toRow(existing: NotebookRow?, now: Long) = NotebookRow(
    id = id,
    folderId = folderId,
    title = title,
    cover = cover,
    template = paper.template.id,
    tone = paper.tone.id,
    pageWidth = pageSize.width,
    pageHeight = pageSize.height,
    favorite = favorite,
    createdAt = createdAt,
    openedAt = existing?.openedAt ?: 0L,
    contentAt = maxOf(existing?.contentAt ?: 0L, contentAt, now),
    trashedAt = trashedAt,
    stamp = stamp,
    deleted = deleted,
)

internal fun PageRow.toRecord() = PageRecord(toModel(), stamp, deleted)

internal fun PageRecord.toRow() = page.toRow(stamp, deleted)

/** The row as a record, or null when the row cannot be read: then it is not copied at all. */
internal fun ElementRow.toRecord(): ElementRecord? =
    if (deleted) {
        ElementRecord(id, pageId, stamp, null)
    } else {
        toModel()?.let { ElementRecord(id, pageId, stamp, it) }
    }

/**
 * The record as a row. A deletion needs the row it deletes, since a row keeps
 * its last contents beside the mark; with nothing to delete it gives null.
 */
internal fun ElementRecord.toRow(existing: ElementRow?): ElementRow? {
    val element = element
    return when {
        element != null -> element.toRow(stamp)
        existing != null -> existing.copy(stamp = stamp, deleted = true, dirty = true)
        else -> null
    }
}
