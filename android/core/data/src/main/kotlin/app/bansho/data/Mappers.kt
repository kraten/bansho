package app.bansho.data

import android.util.Log
import app.bansho.data.db.ElementKinds
import app.bansho.data.db.ElementRow
import app.bansho.data.db.FolderRow
import app.bansho.data.db.NotebookRow
import app.bansho.data.db.NotebookSummaryRow
import app.bansho.data.db.PageRow
import app.bansho.model.Affine
import app.bansho.model.BrushKind
import app.bansho.model.BrushSpec
import app.bansho.model.Element
import app.bansho.model.Folder
import app.bansho.model.HlcClock
import app.bansho.model.ImageCodec
import app.bansho.model.ImageElement
import app.bansho.model.Links
import app.bansho.model.MalformedElementException
import app.bansho.model.MalformedStickerException
import app.bansho.model.MalformedStrokeException
import app.bansho.model.Notebook
import app.bansho.model.Page
import app.bansho.model.PageSize
import app.bansho.model.Paper
import app.bansho.model.PaperTemplate
import app.bansho.model.PaperTone
import app.bansho.model.PdfRef
import app.bansho.model.ShapeKind
import app.bansho.model.StickerCodec
import app.bansho.model.StickerElement
import app.bansho.model.StrokeCodec
import app.bansho.model.StrokeElement
import app.bansho.model.TableCodec
import app.bansho.model.TableElement
import app.bansho.model.TextCodec
import app.bansho.model.TextElement
import app.bansho.model.TextFonts
import app.bansho.model.VectorCodec
import app.bansho.model.VectorElement
import app.bansho.model.WebCodec
import app.bansho.model.WebElement
import app.bansho.model.withLink

/** A notebook as the library lists it. */
data class NotebookSummary(
    val notebook: Notebook,
    val pageCount: Int,
    val firstPageId: String?,
    /** When ink or pages last changed. Also the cache key for the cover image. */
    val contentAt: Long,
)

internal fun FolderRow.toModel() = Folder(
    id = id,
    name = name,
    parentId = parentId,
    createdAt = createdAt,
    updatedAt = HlcClock.millisOf(stamp),
    colour = colour,
)

internal fun NotebookRow.toModel() = Notebook(
    id = id,
    title = title,
    folderId = folderId,
    cover = cover,
    paper = Paper(PaperTemplate.fromId(template), PaperTone.fromId(tone)),
    pageSize = safePageSize(pageWidth, pageHeight),
    favorite = favorite,
    createdAt = createdAt,
    updatedAt = HlcClock.millisOf(stamp),
    openedAt = openedAt,
    trashedAt = trashedAt,
)

internal fun NotebookSummaryRow.toModel() = NotebookSummary(
    notebook = notebook.toModel(),
    pageCount = pageCount,
    firstPageId = firstPageId,
    contentAt = notebook.contentAt,
)

internal fun PageRow.toModel() = Page(
    id = id,
    notebookId = notebookId,
    orderKey = orderKey,
    size = safePageSize(width, height),
    paper = Paper(PaperTemplate.fromId(template), PaperTone.fromId(tone)),
    pdf = if (pdfBlob != null && pdfPage != null && pdfPage >= 0 && BlobStore.isValidHash(pdfBlob)) {
        PdfRef(pdfBlob, pdfPage)
    } else {
        null
    },
)

internal fun Page.toRow(stamp: Long, deleted: Boolean = false) = PageRow(
    id = id,
    notebookId = notebookId,
    orderKey = orderKey,
    width = size.width,
    height = size.height,
    template = paper.template.id,
    tone = paper.tone.id,
    pdfBlob = pdf?.blobHash,
    pdfPage = pdf?.pageIndex,
    stamp = stamp,
    deleted = deleted,
)

/**
 * Stored page sizes are clamped on the way in. A bad row (from a damaged file
 * or, later, another device) must never produce a zero or absurd page.
 */
private fun safePageSize(width: Float, height: Float): PageSize {
    val w = if (width.isFinite()) width.coerceIn(PageSize.MIN_SIDE, PageSize.MAX_SIDE) else PageSize.A4.width
    val h = if (height.isFinite()) height.coerceIn(PageSize.MIN_SIDE, PageSize.MAX_SIDE) else PageSize.A4.height
    return PageSize(w, h)
}

/**
 * Turns a stored row back into an element, or null when the row cannot be
 * understood. One damaged element is skipped; it never takes the page down.
 * A kind this version does not know is skipped the same way and stays in
 * storage for a version that does.
 */
internal fun ElementRow.toModel(): Element? {
    val transform = Affine(ta, tb, tc, td, te, tf)
    if (transform.toFloatArray().any { !it.isFinite() } || transform.inverse() == null) return null
    val element = when (kind) {
        ElementKinds.STROKE -> toStroke(transform)
        ElementKinds.STICKER -> toSticker(transform)
        ElementKinds.TEXT -> toText(transform)
        ElementKinds.IMAGE -> toImage(transform)
        ElementKinds.VECTOR -> toVector(transform)
        ElementKinds.WEB -> toWeb(transform)
        ElementKinds.TABLE -> toTable(transform)
        else -> null
    } ?: return null
    // A link that is not a web address or a page is dropped, never followed.
    val leads = Links.sanitize(link) ?: return element
    return element.withLink(leads)
}

private fun ElementRow.toWeb(transform: Affine): WebElement? = try {
    WebCodec.decode(payload, id, pageId, z, transform, null)
} catch (damaged: MalformedElementException) {
    Log.w("BanshoData", "Skipping unreadable web card $id: ${damaged.message}")
    null
}

private fun ElementRow.toTable(transform: Affine): TableElement? = try {
    TableCodec.decode(payload, id, pageId, z, color, transform, null)
} catch (damaged: MalformedElementException) {
    Log.w("BanshoData", "Skipping unreadable table $id: ${damaged.message}")
    null
}

private fun ElementRow.toText(transform: Affine): TextElement? {
    val stored = try {
        TextCodec.decode(payload)
    } catch (damaged: MalformedElementException) {
        Log.w("BanshoData", "Skipping unreadable text $id: ${damaged.message}")
        return null
    }
    return TextElement(
        id = id,
        pageId = pageId,
        z = z,
        text = stored.text,
        width = stored.width.coerceIn(TextElement.MIN_SIDE, TextElement.MAX_SIDE),
        height = stored.height.coerceIn(TextElement.MIN_SIDE, TextElement.MAX_SIDE),
        fontSize = stored.fontSize.coerceIn(TextElement.MIN_FONT_SIZE, TextElement.MAX_FONT_SIZE),
        // Letters are never drawn invisible: a colour stored without any opacity is read as black.
        color = if (color ushr 24 == 0) 0xFF000000.toInt() else color,
        transform = transform,
        // A font this app does not carry, from a newer one, is read as the plain sans: the words stay.
        font = TextFonts.known(stored.font),
        look = stored.look,
        autoWidth = stored.autoWidth,
    )
}

private fun ElementRow.toImage(transform: Affine): ImageElement? {
    val stored = try {
        ImageCodec.decode(payload)
    } catch (damaged: MalformedElementException) {
        Log.w("BanshoData", "Skipping unreadable picture $id: ${damaged.message}")
        return null
    }
    return ImageElement(
        id = id,
        pageId = pageId,
        z = z,
        blob = stored.blob,
        width = stored.width.coerceIn(ImageElement.MIN_SIDE, ImageElement.MAX_SIDE),
        height = stored.height.coerceIn(ImageElement.MIN_SIDE, ImageElement.MAX_SIDE),
        transform = transform,
        erased = stored.erased,
    )
}

private fun ElementRow.toVector(transform: Affine): VectorElement? = try {
    VectorCodec.decode(payload, id, pageId, z, transform)
} catch (damaged: MalformedElementException) {
    Log.w("BanshoData", "Skipping unreadable shape $id: ${damaged.message}")
    null
}

private fun ElementRow.toStroke(transform: Affine): StrokeElement? {
    val brushKind = BrushKind.fromId(brushKind) ?: return null
    if (!size.isFinite() || size <= 0f) return null
    val points = try {
        StrokeCodec.decode(payload)
    } catch (damaged: MalformedStrokeException) {
        Log.w("BanshoData", "Skipping unreadable stroke $id: ${damaged.message}")
        return null
    }
    if (points.size == 0) return null
    return StrokeElement(
        id = id,
        pageId = pageId,
        z = z,
        brush = BrushSpec(brushKind, color, size.coerceIn(BrushSpec.MIN_SIZE, BrushSpec.MAX_SIZE)),
        points = points,
        transform = transform,
        shape = shape?.let(ShapeKind::fromId),
    )
}

private fun ElementRow.toSticker(transform: Affine): StickerElement? {
    val stored = try {
        StickerCodec.decode(payload)
    } catch (damaged: MalformedStickerException) {
        Log.w("BanshoData", "Skipping unreadable sticker $id: ${damaged.message}")
        return null
    }
    return StickerElement(
        id = id,
        pageId = pageId,
        z = z,
        sticker = stored.sticker,
        width = stored.width.coerceIn(StickerElement.MIN_SIDE, StickerElement.MAX_SIDE),
        height = stored.height.coerceIn(StickerElement.MIN_SIDE, StickerElement.MAX_SIDE),
        transform = transform,
        tint = color,
    )
}

internal fun Element.toRow(stamp: Long): ElementRow = when (this) {
    is StrokeElement -> ElementRow(
        id = id,
        pageId = pageId,
        kind = ElementKinds.STROKE,
        z = z,
        brushKind = brush.kind.id,
        color = brush.colorArgb,
        size = brush.size,
        shape = shape?.id,
        ta = transform.a,
        tb = transform.b,
        tc = transform.c,
        td = transform.d,
        te = transform.e,
        tf = transform.f,
        payload = StrokeCodec.encode(points),
        link = link,
        stamp = stamp,
    )
    is StickerElement -> ElementRow(
        id = id,
        pageId = pageId,
        kind = ElementKinds.STICKER,
        z = z,
        // A sticker has no brush. Its tint, if it has one, goes where a stroke keeps its colour.
        brushKind = 0,
        color = tint,
        size = 0f,
        shape = null,
        ta = transform.a,
        tb = transform.b,
        tc = transform.c,
        td = transform.d,
        te = transform.e,
        tf = transform.f,
        payload = StickerCodec.encode(sticker, width, height),
        link = link,
        stamp = stamp,
    )
    is TextElement -> ElementRow(
        id = id,
        pageId = pageId,
        kind = ElementKinds.TEXT,
        z = z,
        brushKind = 0,
        color = color,
        size = fontSize,
        shape = null,
        ta = transform.a,
        tb = transform.b,
        tc = transform.c,
        td = transform.d,
        te = transform.e,
        tf = transform.f,
        payload = TextCodec.encode(text, width, height, fontSize, font, look, autoWidth),
        link = link,
        stamp = stamp,
    )
    is ImageElement -> ElementRow(
        id = id,
        pageId = pageId,
        kind = ElementKinds.IMAGE,
        z = z,
        brushKind = 0,
        color = 0,
        size = 0f,
        shape = null,
        ta = transform.a,
        tb = transform.b,
        tc = transform.c,
        td = transform.d,
        te = transform.e,
        tf = transform.f,
        payload = ImageCodec.encode(blob, width, height, erased),
        link = link,
        stamp = stamp,
    )
    is VectorElement -> ElementRow(
        id = id,
        pageId = pageId,
        kind = ElementKinds.VECTOR,
        z = z,
        brushKind = 0,
        color = style.strokeColor,
        size = style.strokeWidth,
        shape = null,
        ta = transform.a,
        tb = transform.b,
        tc = transform.c,
        td = transform.d,
        te = transform.e,
        tf = transform.f,
        payload = VectorCodec.encode(this),
        link = link,
        stamp = stamp,
    )
    is WebElement -> ElementRow(
        id = id,
        pageId = pageId,
        kind = ElementKinds.WEB,
        z = z,
        brushKind = 0,
        color = 0,
        size = 0f,
        shape = null,
        ta = transform.a,
        tb = transform.b,
        tc = transform.c,
        td = transform.d,
        te = transform.e,
        tf = transform.f,
        payload = WebCodec.encode(this),
        link = link,
        stamp = stamp,
    )
    is TableElement -> ElementRow(
        id = id,
        pageId = pageId,
        kind = ElementKinds.TABLE,
        z = z,
        brushKind = 0,
        color = color,
        size = fontSize,
        shape = null,
        ta = transform.a,
        tb = transform.b,
        tc = transform.c,
        td = transform.d,
        te = transform.e,
        tf = transform.f,
        payload = TableCodec.encode(this),
        link = link,
        stamp = stamp,
    )
}
