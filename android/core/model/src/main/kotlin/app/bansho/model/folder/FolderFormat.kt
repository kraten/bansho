package app.bansho.model.folder

import app.bansho.model.Affine
import app.bansho.model.BrushKind
import app.bansho.model.BrushSpec
import app.bansho.model.Element
import app.bansho.model.FillStyle
import app.bansho.model.Ids
import app.bansho.model.Erasure
import app.bansho.model.ImageElement
import app.bansho.model.LineHead
import app.bansho.model.LineType
import app.bansho.model.Links
import app.bansho.model.MalformedStrokeException
import app.bansho.model.Page
import app.bansho.model.PageSize
import app.bansho.model.Paper
import app.bansho.model.PaperTemplate
import app.bansho.model.PaperTone
import app.bansho.model.PdfRef
import app.bansho.model.ShapeKind
import app.bansho.model.StickerElement
import app.bansho.model.StrokeCodec
import app.bansho.model.StrokeElement
import app.bansho.model.StrokeStyle
import app.bansho.model.TableElement
import app.bansho.model.TextAlign
import app.bansho.model.TextElement
import app.bansho.model.TextFonts
import app.bansho.model.TextLook
import app.bansho.model.VectorElement
import app.bansho.model.VectorKind
import app.bansho.model.VectorStyle
import app.bansho.model.WebElement
import app.bansho.model.WebKind
import app.bansho.model.withLink
import java.util.Base64
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** A file in a linked folder that cannot be read as what it claims to be. */
open class MalformedFolderFileException(message: String) : IllegalArgumentException(message)

/** A file written by a newer Bansho, in a version of the format this one does not know. */
class NewerFormatException(val version: Int) : MalformedFolderFileException("written by a newer Bansho (version $version)")

/**
 * The files of a linked folder, as JSON. See `docs/spec/folder-format.md`.
 *
 * Every file opens with the same three fields, so a reader can tell what it
 * is holding before it reads anything else:
 *
 * ```
 * { "format": "bansho", "kind": "notebook", "version": 1, ... }
 * ```
 *
 * Reading is forgiving below the file: one record that cannot be understood
 * is skipped, the way a damaged row is skipped in the database, and never
 * takes the rest of the file with it.
 */
object FolderFormat {
    const val FORMAT = "bansho"
    const val VERSION = 1

    const val KIND_LIBRARY = "library"
    const val KIND_NOTEBOOK = "notebook"
    const val KIND_PAGE = "page"
    const val KIND_CHANGES = "changes"

    private val json = Json { prettyPrint = true }

    /** Without the spaces: for files only programs read, such as a sync store's. */
    private val compactJson = Json { prettyPrint = false }

    /** A notebook's file: its own row and the rows of its pages, deleted ones included. */
    class NotebookFile(val notebook: NotebookRecord, val pages: List<PageRecord>)

    /** A page's file: everything that is or was on it. */
    class PageFile(val pageId: String, val elements: List<ElementRecord>)

    /**
     * A set of changes written by something other than the app, for the app
     * to bring in. Each set is a file of its own that is never changed after
     * it is written, so two writers never touch the same file.
     *
     * The same kind of file carries a device's changes in a sync store, with
     * [device] and [settings] filled in: see `docs/spec/sync-format.md`.
     *
     * @property author who made the changes, in words, for anyone looking at the folder.
     * @property device in a sync store, the id of the device that wrote the set; empty elsewhere.
     */
    class Changes(
        val author: String,
        val folders: List<FolderRecord> = emptyList(),
        val notebooks: List<NotebookRecord> = emptyList(),
        val pages: List<PageRecord> = emptyList(),
        val elements: List<ElementRecord> = emptyList(),
        val settings: List<SettingRecord> = emptyList(),
        val device: String = "",
    ) {
        val isEmpty: Boolean
            get() = folders.isEmpty() && notebooks.isEmpty() && pages.isEmpty() && elements.isEmpty() && settings.isEmpty()

        /** How many records the set holds. */
        val size: Int get() = folders.size + notebooks.size + pages.size + elements.size + settings.size

        /** The largest stamp in the set, or 0 when it is empty. */
        val latestStamp: Long
            get() = (folders + notebooks + pages + elements + settings).maxOfOrNull { it.stamp } ?: 0L
    }

    // ---- Files ----------------------------------------------------------------------

    fun encodeLibrary(folders: List<FolderRecord>): ByteArray = document(KIND_LIBRARY) {
        put("folders", JsonArray(folders.map(::folderJson)))
    }

    fun decodeLibrary(bytes: ByteArray): List<FolderRecord> =
        open(bytes, KIND_LIBRARY).array("folders").mapNotNull(::readFolder)

    fun encodeNotebook(file: NotebookFile): ByteArray = document(KIND_NOTEBOOK) {
        put("notebook", notebookJson(file.notebook))
        put("pages", JsonArray(file.pages.map(::pageJson)))
    }

    fun decodeNotebook(bytes: ByteArray): NotebookFile {
        val root = open(bytes, KIND_NOTEBOOK)
        val notebook = (root["notebook"] as? JsonObject)?.let(::readNotebook)
            ?: throw MalformedFolderFileException("the notebook file has no notebook in it")
        val pages = root.array("pages").mapNotNull(::readPage).filter { it.page.notebookId == notebook.id }
        return NotebookFile(notebook, pages)
    }

    fun encodePage(file: PageFile): ByteArray = document(KIND_PAGE) {
        put("page", file.pageId)
        put("elements", JsonArray(file.elements.map(::elementJson)))
    }

    fun decodePage(bytes: ByteArray): PageFile {
        val root = open(bytes, KIND_PAGE)
        val pageId = root.string("page")?.takeIf(Ids::isValid)
            ?: throw MalformedFolderFileException("the page file does not say which page it is")
        val elements = root.array("elements").mapNotNull { readElement(it, defaultPage = pageId) }
            .filter { it.pageId == pageId }
        return PageFile(pageId, elements)
    }

    /** A set of changes. [compact] leaves out the spaces that make it easy to read by eye. */
    fun encodeChanges(changes: Changes, compact: Boolean = false): ByteArray = document(KIND_CHANGES, compact) {
        put("author", changes.author)
        if (changes.device.isNotEmpty()) put("device", changes.device)
        put("folders", JsonArray(changes.folders.map(::folderJson)))
        put("notebooks", JsonArray(changes.notebooks.map(::notebookJson)))
        put("pages", JsonArray(changes.pages.map(::pageJson)))
        put("elements", JsonArray(changes.elements.map(::elementJson)))
        if (changes.settings.isNotEmpty()) put("settings", JsonArray(changes.settings.map(::settingJson)))
    }

    fun decodeChanges(bytes: ByteArray): Changes {
        val root = open(bytes, KIND_CHANGES)
        return Changes(
            author = root.string("author").orEmpty(),
            folders = root.array("folders").mapNotNull(::readFolder),
            notebooks = root.array("notebooks").mapNotNull(::readNotebook),
            pages = root.array("pages").mapNotNull(::readPage),
            elements = root.array("elements").mapNotNull { readElement(it, defaultPage = null) },
            settings = root.array("settings").mapNotNull(::readSetting),
            device = root.string("device")?.takeIf(Ids::isValid).orEmpty(),
        )
    }

    /** A Bansho file of [kind]: the three fields every file opens with, then [body]. */
    internal fun document(kind: String, compact: Boolean = false, body: JsonObjectBuilder.() -> Unit): ByteArray {
        val root = buildJsonObject {
            put("format", FORMAT)
            put("kind", kind)
            put("version", VERSION)
            body()
        }
        val text = (if (compact) compactJson else json).encodeToString(JsonElement.serializer(), root)
        return (text + "\n").toByteArray(Charsets.UTF_8)
    }

    /** Opens a Bansho file, refusing one that is not of [kind] or is of a newer version. */
    internal fun open(bytes: ByteArray, kind: String): JsonObject {
        val root = try {
            Json.parseToJsonElement(bytes.toString(Charsets.UTF_8))
        } catch (broken: SerializationException) {
            throw MalformedFolderFileException("not JSON: ${broken.message}")
        } catch (broken: IllegalArgumentException) {
            throw MalformedFolderFileException("not JSON: ${broken.message}")
        } as? JsonObject ?: throw MalformedFolderFileException("not a JSON object")
        if (root.string("format") != FORMAT) throw MalformedFolderFileException("not a Bansho file")
        val found = root.string("kind")
        if (found != kind) throw MalformedFolderFileException("expected a $kind file, found ${found ?: "nothing"}")
        val version = root.int("version") ?: throw MalformedFolderFileException("no version")
        if (version > VERSION) throw NewerFormatException(version)
        return root
    }

    // ---- Rows -----------------------------------------------------------------------

    private fun JsonObjectBuilder.stamp(record: Record) {
        put("id", record.id)
        // As text: stamps are larger than a JavaScript number holds exactly.
        put("stamp", record.stamp.toString())
        if (record.deleted) put("deleted", true)
        if (record.origin.isNotEmpty()) put("by", record.origin)
    }

    private fun settingJson(record: SettingRecord): JsonObject = buildJsonObject {
        put("key", record.key)
        put("stamp", record.stamp.toString())
        if (record.origin.isNotEmpty()) put("by", record.origin)
        val value = record.value
        if (value == null) put("deleted", true) else put("value", value)
    }

    private fun readSetting(element: JsonElement): SettingRecord? {
        val obj = element as? JsonObject ?: return null
        val key = obj.string("key")?.takeIf { it.isNotEmpty() && it.length <= MAX_SETTING_KEY } ?: return null
        val stamp = stampOf(obj["stamp"]) ?: return null
        val value = if (obj.boolean("deleted") == true) null else obj.string("value")?.take(MAX_SETTING_VALUE) ?: return null
        return SettingRecord(key, value, stamp, obj.origin())
    }

    private fun folderJson(record: FolderRecord): JsonObject = buildJsonObject {
        stamp(record)
        put("name", record.name)
        put("parent", record.parentId)
        put("colour", record.colour)
        put("created", record.createdAt)
    }

    private fun readFolder(element: JsonElement): FolderRecord? {
        val obj = element as? JsonObject ?: return null
        val (id, stamp, deleted, origin) = obj.stamped() ?: return null
        return FolderRecord(
            id = id,
            name = obj.string("name")?.take(MAX_NAME) ?: return null,
            parentId = (obj.optionalId("parent") ?: return null).value,
            colour = obj.int("colour") ?: -1,
            createdAt = obj.long("created") ?: 0L,
            stamp = stamp,
            deleted = deleted,
            origin = origin,
        )
    }

    private fun notebookJson(record: NotebookRecord): JsonObject = buildJsonObject {
        stamp(record)
        put("title", record.title)
        put("folder", record.folderId)
        put("cover", record.cover)
        put("paper", record.paper.template.id)
        put("tone", record.paper.tone.id)
        put("width", record.pageSize.width)
        put("height", record.pageSize.height)
        put("favorite", record.favorite)
        put("created", record.createdAt)
        put("changed", record.contentAt)
        put("trashed", record.trashedAt)
    }

    private fun readNotebook(element: JsonElement): NotebookRecord? {
        val obj = element as? JsonObject ?: return null
        val (id, stamp, deleted, origin) = obj.stamped() ?: return null
        return NotebookRecord(
            id = id,
            title = obj.string("title")?.take(MAX_NAME) ?: return null,
            folderId = (obj.optionalId("folder") ?: return null).value,
            cover = obj.int("cover") ?: 0,
            paper = obj.paper(),
            pageSize = obj.pageSize() ?: return null,
            favorite = obj.boolean("favorite") ?: false,
            createdAt = obj.long("created") ?: 0L,
            contentAt = obj.long("changed") ?: 0L,
            trashedAt = obj.long("trashed"),
            stamp = stamp,
            deleted = deleted,
            origin = origin,
        )
    }

    private fun pageJson(record: PageRecord): JsonObject = buildJsonObject {
        stamp(record)
        val page = record.page
        put("notebook", page.notebookId)
        put("order", page.orderKey)
        put("width", page.size.width)
        put("height", page.size.height)
        put("paper", page.paper.template.id)
        put("tone", page.paper.tone.id)
        val pdf = page.pdf
        if (pdf != null) {
            put(
                "pdf",
                buildJsonObject {
                    put("file", pdf.blobHash)
                    put("page", pdf.pageIndex)
                },
            )
        }
    }

    private fun readPage(element: JsonElement): PageRecord? {
        val obj = element as? JsonObject ?: return null
        val (id, stamp, deleted, origin) = obj.stamped() ?: return null
        val notebook = obj.string("notebook")?.takeIf(Ids::isValid) ?: return null
        val order = obj.string("order")?.takeIf { it.isNotEmpty() && it.length <= MAX_ORDER_KEY } ?: return null
        val pdf = (obj["pdf"] as? JsonObject)?.let { ref ->
            val hash = ref.string("file")?.takeIf(ImageElement::isValidHash)
            val index = ref.int("page")?.takeIf { it >= 0 }
            if (hash != null && index != null) PdfRef(hash, index) else null
        }
        val page = Page(id, notebook, order, obj.pageSize() ?: return null, obj.paper(), pdf)
        return PageRecord(page, stamp, deleted, origin)
    }

    private fun elementJson(record: ElementRecord): JsonObject = buildJsonObject {
        stamp(record)
        put("page", record.pageId)
        val element = record.element ?: return@buildJsonObject
        put("z", element.z)
        if (element.transform != Affine.IDENTITY) {
            put("transform", JsonArray(element.transform.toFloatArray().map { JsonPrimitive(it) }))
        }
        element.link?.let { put("link", it) }
        when (element) {
            is StrokeElement -> {
                put("type", TYPE_STROKE)
                put("brush", element.brush.kind.name.lowercase())
                put("color", colour(element.brush.colorArgb))
                put("size", element.brush.size)
                element.shape?.let { put("shape", it.name.lowercase()) }
                put("samples", Base64.getEncoder().encodeToString(StrokeCodec.encode(element.points)))
            }
            is TextElement -> {
                put("type", TYPE_TEXT)
                put("text", element.text)
                put("width", element.width)
                put("height", element.height)
                put("fontSize", element.fontSize)
                put("color", colour(element.color))
                if (element.font != TextFonts.DEFAULT) put("font", element.font)
                if (element.autoWidth) put("autoWidth", true)
                if (element.look.bold) put("bold", true)
                if (element.look.italic) put("italic", true)
                if (element.look.underline) put("underline", true)
                if (element.look.strike) put("strike", true)
                if (element.look.align != TextAlign.START) put("align", element.look.align.name.lowercase())
            }
            is StickerElement -> {
                put("type", TYPE_STICKER)
                put("sticker", element.sticker)
                put("width", element.width)
                put("height", element.height)
                if (element.tint != StickerElement.NO_TINT) put("tint", colour(element.tint))
            }
            is ImageElement -> {
                put("type", TYPE_IMAGE)
                put("file", element.blob)
                put("width", element.width)
                put("height", element.height)
                if (element.erased.isNotEmpty()) {
                    put(
                        "erased",
                        JsonArray(
                            element.erased.map { erasure ->
                                JsonObject(
                                    mapOf(
                                        "radius" to JsonPrimitive(erasure.radius),
                                        "points" to JsonArray(
                                            List(erasure.pointCount) { i ->
                                                JsonArray(listOf(JsonPrimitive(erasure.points[2 * i]), JsonPrimitive(erasure.points[2 * i + 1])))
                                            },
                                        ),
                                    ),
                                )
                            },
                        ),
                    )
                }
            }
            is WebElement -> {
                put("type", TYPE_WEB)
                put("kind", element.kind.name.lowercase())
                put("url", element.url)
                put("title", element.title)
                if (element.description.isNotEmpty()) put("description", element.description)
                if (element.site.isNotEmpty()) put("site", element.site)
                element.image?.let { put("image", it) }
                put("width", element.width)
                put("height", element.height)
            }
            is TableElement -> {
                put("type", TYPE_TABLE)
                put("rows", element.rows)
                put("columns", element.columns)
                put("columnWidths", JsonArray(element.columnWidths.map { JsonPrimitive(it) }))
                put("rowHeights", JsonArray(element.rowHeights.map { JsonPrimitive(it) }))
                put(
                    "cells",
                    JsonArray(List(element.rows) { r -> JsonArray(List(element.columns) { c -> JsonPrimitive(element.cell(r, c)) }) }),
                )
                put("fontSize", element.fontSize)
                put("header", element.header)
                put("color", colour(element.color))
            }
            is VectorElement -> {
                put("type", TYPE_SHAPE)
                put("kind", element.kind.name.lowercase())
                if (element.kind.isBox) {
                    put("width", element.width)
                    put("height", element.height)
                } else {
                    put(
                        "points",
                        JsonArray(
                            List(element.pointCount) { i ->
                                JsonArray(listOf(JsonPrimitive(element.points[2 * i]), JsonPrimitive(element.points[2 * i + 1])))
                            },
                        ),
                    )
                    put("lineType", element.lineType.name.lowercase())
                    put("startHead", element.startHead.name.lowercase())
                    put("endHead", element.endHead.name.lowercase())
                }
                val style = element.style
                put("stroke", colour(style.strokeColor))
                if (style.hasFill) {
                    put("fill", colour(style.fillColor))
                    put("fillStyle", style.fillStyle.name.lowercase().replace('_', '-'))
                }
                put("strokeWidth", style.strokeWidth)
                put("strokeStyle", style.strokeStyle.name.lowercase())
                put("roughness", style.roughness)
                if (style.roundEdges) put("roundEdges", true)
                put("opacity", style.opacity)
                put("seed", element.seed)
            }
        }
    }

    private fun readElement(element: JsonElement, defaultPage: String?): ElementRecord? {
        val obj = element as? JsonObject ?: return null
        val (id, stamp, deleted, origin) = obj.stamped() ?: return null
        val pageId = obj.string("page")?.takeIf(Ids::isValid) ?: defaultPage ?: return null
        if (deleted) return ElementRecord(id, pageId, stamp, null, origin)
        val z = obj.long("z") ?: 0L
        val transform = obj.transform() ?: return null
        val model: Element = when (obj.string("type")) {
            TYPE_STROKE -> {
                val kind = obj.string("brush")?.let { name -> BrushKind.entries.firstOrNull { it.name.lowercase() == name } }
                    ?: return null
                val size = obj.float("size")?.takeIf { it > 0f }?.coerceIn(BrushSpec.MIN_SIZE, BrushSpec.MAX_SIZE)
                    ?: return null
                val colour = obj.colour("color") ?: return null
                val points = try {
                    StrokeCodec.decode(Base64.getDecoder().decode(obj.string("samples") ?: return null))
                } catch (damaged: MalformedStrokeException) {
                    return null
                } catch (damaged: IllegalArgumentException) {
                    return null
                }
                if (points.size == 0) return null
                val shape = obj.string("shape")?.let { name -> ShapeKind.entries.firstOrNull { it.name.lowercase() == name } }
                StrokeElement(id, pageId, z, BrushSpec(kind, colour, size), points, transform, shape)
            }
            TYPE_TEXT -> {
                val text = obj.string("text") ?: return null
                if (text.toByteArray(Charsets.UTF_8).size > TextElement.MAX_TEXT_BYTES) return null
                TextElement(
                    id = id,
                    pageId = pageId,
                    z = z,
                    text = text,
                    width = obj.float("width")?.coerceIn(TextElement.MIN_SIDE, TextElement.MAX_SIDE) ?: return null,
                    height = obj.float("height")?.coerceIn(TextElement.MIN_SIDE, TextElement.MAX_SIDE)
                        ?: TextElement.MIN_SIDE,
                    fontSize = obj.float("fontSize")?.coerceIn(TextElement.MIN_FONT_SIZE, TextElement.MAX_FONT_SIZE)
                        ?: return null,
                    // Letters are never drawn invisible.
                    color = obj.colour("color")?.takeIf { it ushr 24 != 0 } ?: OPAQUE_BLACK,
                    transform = transform,
                    // A font not carried here, or none, is the plain sans.
                    font = obj.string("font")?.let(TextFonts::known) ?: TextFonts.DEFAULT,
                    look = TextLook(
                        bold = obj.boolean("bold") == true,
                        italic = obj.boolean("italic") == true,
                        underline = obj.boolean("underline") == true,
                        strike = obj.boolean("strike") == true,
                        align = TextAlign.entries.firstOrNull { it.name.lowercase() == obj.string("align") } ?: TextAlign.START,
                    ),
                    autoWidth = obj.boolean("autoWidth") == true,
                )
            }
            TYPE_STICKER -> StickerElement(
                id = id,
                pageId = pageId,
                z = z,
                sticker = obj.string("sticker")?.takeIf(StickerElement::isValidKey) ?: return null,
                width = obj.float("width")?.coerceIn(StickerElement.MIN_SIDE, StickerElement.MAX_SIDE) ?: return null,
                height = obj.float("height")?.coerceIn(StickerElement.MIN_SIDE, StickerElement.MAX_SIDE) ?: return null,
                transform = transform,
                tint = obj.colour("tint") ?: StickerElement.NO_TINT,
            )
            TYPE_IMAGE -> ImageElement(
                id = id,
                pageId = pageId,
                z = z,
                blob = obj.string("file")?.takeIf(ImageElement::isValidHash) ?: return null,
                width = obj.float("width")?.coerceIn(ImageElement.MIN_SIDE, ImageElement.MAX_SIDE) ?: return null,
                height = obj.float("height")?.coerceIn(ImageElement.MIN_SIDE, ImageElement.MAX_SIDE) ?: return null,
                transform = transform,
                erased = readErased(obj),
            )
            TYPE_SHAPE -> readShape(obj, id, pageId, z, transform) ?: return null
            TYPE_WEB -> readWeb(obj, id, pageId, z, transform) ?: return null
            TYPE_TABLE -> readTable(obj, id, pageId, z, transform) ?: return null
            // A kind this version does not know.
            else -> return null
        }.let { built -> Links.sanitize(obj.string("link"))?.let { built.withLink(it) } ?: built }
        return ElementRecord(id, pageId, stamp, model, origin)
    }

    private fun readShape(obj: JsonObject, id: String, pageId: String, z: Long, transform: Affine): VectorElement? {
        val kind = obj.string("kind")?.let { name -> VectorKind.entries.firstOrNull { it.name.lowercase() == name } } ?: return null
        fun <T : Enum<T>> named(key: String, values: Array<T>, fallback: T): T =
            obj.string(key)?.let { name -> values.firstOrNull { it.name.lowercase().replace('_', '-') == name } } ?: fallback
        val style = VectorStyle(
            strokeColor = obj.colour("stroke") ?: return null,
            fillColor = obj.colour("fill") ?: 0,
            fillStyle = named("fillStyle", FillStyle.entries.toTypedArray(), FillStyle.SOLID),
            strokeWidth = obj.float("strokeWidth") ?: VectorStyle.DEFAULT_WIDTH,
            strokeStyle = named("strokeStyle", StrokeStyle.entries.toTypedArray(), StrokeStyle.SOLID),
            roughness = obj.int("roughness") ?: 1,
            roundEdges = obj.boolean("roundEdges") ?: false,
            opacity = obj.int("opacity") ?: 100,
        ).sane()
        val seed = obj.int("seed") ?: 1
        if (kind.isBox) {
            val width = obj.float("width")?.coerceIn(VectorElement.MIN_SIDE, VectorElement.MAX_SIDE) ?: return null
            val height = obj.float("height")?.coerceIn(VectorElement.MIN_SIDE, VectorElement.MAX_SIDE) ?: return null
            return VectorElement(id, pageId, z, kind, style, seed, width = width, height = height, transform = transform)
        }
        val points = (obj["points"] as? JsonArray)?.flatMap { point ->
            val pair = point as? JsonArray ?: return null
            val x = (pair.getOrNull(0) as? JsonPrimitive)?.floatOrNull?.takeIf { it.isFinite() } ?: return null
            val y = (pair.getOrNull(1) as? JsonPrimitive)?.floatOrNull?.takeIf { it.isFinite() } ?: return null
            listOf(x, y)
        } ?: return null
        if (points.size < 4 || points.size > VectorElement.MAX_POINTS * 2) return null
        return VectorElement(
            id = id,
            pageId = pageId,
            z = z,
            kind = kind,
            style = style,
            seed = seed,
            points = points.toFloatArray(),
            lineType = named("lineType", LineType.entries.toTypedArray(), LineType.STRAIGHT),
            startHead = named("startHead", LineHead.entries.toTypedArray(), LineHead.NONE),
            endHead = named("endHead", LineHead.entries.toTypedArray(), LineHead.NONE),
            transform = transform,
        )
    }

    private fun readWeb(obj: JsonObject, id: String, pageId: String, z: Long, transform: Affine): WebElement? {
        val kind = obj.string("kind")?.let { name -> WebKind.entries.firstOrNull { it.name.lowercase() == name } } ?: return null
        val url = obj.string("url")?.takeIf { Links.isWeb(it) && Links.isValid(it) } ?: return null
        return WebElement(
            id = id,
            pageId = pageId,
            z = z,
            kind = kind,
            url = url,
            title = obj.string("title").orEmpty().take(WebElement.MAX_TITLE),
            description = obj.string("description").orEmpty().take(WebElement.MAX_DESCRIPTION),
            site = obj.string("site").orEmpty().take(WebElement.MAX_SITE),
            image = obj.string("image")?.takeIf(ImageElement::isValidHash),
            width = obj.float("width")?.coerceIn(WebElement.MIN_SIDE, WebElement.MAX_SIDE) ?: return null,
            height = obj.float("height")?.coerceIn(WebElement.MIN_SIDE, WebElement.MAX_SIDE) ?: return null,
            transform = transform,
        )
    }

    /**
     * Where a picture has been erased. A damaged erasure is passed over, and
     * erasing past the most a picture keeps is left out: the picture itself
     * is still read.
     */
    private fun readErased(obj: JsonObject): List<Erasure> {
        val erased = ArrayList<Erasure>()
        var total = 0
        for (item in obj.array("erased")) {
            val erasure = item as? JsonObject ?: continue
            val radius = erasure.float("radius")?.takeIf { it.isFinite() && it > 0f } ?: continue
            val points = (erasure["points"] as? JsonArray)?.flatMap { point ->
                val pair = point as? JsonArray ?: return@flatMap emptyList()
                val x = (pair.getOrNull(0) as? JsonPrimitive)?.floatOrNull?.takeIf { it.isFinite() } ?: return@flatMap emptyList()
                val y = (pair.getOrNull(1) as? JsonPrimitive)?.floatOrNull?.takeIf { it.isFinite() } ?: return@flatMap emptyList()
                listOf(x, y)
            } ?: continue
            if (points.isEmpty() || total + points.size / 2 > ImageElement.MAX_ERASED_POINTS) continue
            total += points.size / 2
            erased += Erasure(points.toFloatArray(), radius)
        }
        return erased
    }

    private fun readTable(obj: JsonObject, id: String, pageId: String, z: Long, transform: Affine): TableElement? {
        val rows = obj.int("rows")?.takeIf { it in 1..TableElement.MAX_ROWS } ?: return null
        val columns = obj.int("columns")?.takeIf { it in 1..TableElement.MAX_COLUMNS } ?: return null
        fun floats(key: String, count: Int): FloatArray? {
            val values = (obj[key] as? JsonArray)?.map { (it as? JsonPrimitive)?.floatOrNull?.takeIf { v -> v.isFinite() && v > 0f } ?: return null }
                ?: return null
            return values.takeIf { it.size == count }?.toFloatArray()
        }
        val widths = floats("columnWidths", columns) ?: return null
        val heights = floats("rowHeights", rows) ?: return null
        val grid = (obj["cells"] as? JsonArray) ?: return null
        if (grid.size != rows) return null
        val cells = ArrayList<String>(rows * columns)
        for (row in grid) {
            val line = row as? JsonArray ?: return null
            if (line.size != columns) return null
            for (cell in line) cells += ((cell as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null)
        }
        val fontSize = obj.float("fontSize")?.coerceIn(TextElement.MIN_FONT_SIZE, TextElement.MAX_FONT_SIZE) ?: return null
        return TableElement(
            id = id,
            pageId = pageId,
            z = z,
            rows = rows,
            columns = columns,
            columnWidths = FloatArray(columns) { widths[it].coerceIn(TableElement.MIN_COLUMN, TableElement.MAX_COLUMN) },
            rowHeights = heights,
            cells = cells,
            fontSize = fontSize,
            header = obj.boolean("header") ?: true,
            color = obj.colour("color")?.takeIf { it ushr 24 != 0 } ?: OPAQUE_BLACK,
            transform = transform,
        )
    }

    // ---- Values ---------------------------------------------------------------------

    /** A colour as `#AARRGGBB`, the way it is stored: alpha first. */
    fun colour(argb: Int): String = "#%08X".format(argb)

    /** Reads `#AARRGGBB`, or `#RRGGBB` as an opaque colour. Null for anything else. */
    fun parseColour(text: String): Int? {
        if (!text.startsWith("#")) return null
        val digits = text.substring(1)
        if (digits.length != 6 && digits.length != 8) return null
        if (!digits.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        val value = digits.toLong(16).toInt()
        return if (digits.length == 6) value or OPAQUE_BLACK else value
    }

    private data class Stamped(val id: String, val stamp: Long, val deleted: Boolean, val origin: String)

    private fun JsonObject.stamped(): Stamped? {
        val id = string("id")?.takeIf(Ids::isValid) ?: return null
        val stamp = stampOf(this["stamp"]) ?: return null
        return Stamped(id, stamp, boolean("deleted") ?: false, origin())
    }

    /** A stamp, written as text or as a number; null unless it is positive. */
    private fun stampOf(value: JsonElement?): Long? =
        (value as? JsonPrimitive)?.let { it.longOrNull ?: it.content.toLongOrNull() }?.takeIf { it > 0L }

    /** The device that made a version: a well-formed id, or empty. */
    private fun JsonObject.origin(): String = string("by")?.takeIf(Ids::isValid).orEmpty()

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull

    private fun JsonObject.boolean(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

    private fun JsonObject.float(key: String): Float? =
        (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.floatOrNull?.takeIf { it.isFinite() }

    private fun JsonObject.array(key: String): List<JsonElement> = (this[key] as? JsonArray).orEmpty()

    private fun JsonObject.colour(key: String): Int? = string(key)?.let(::parseColour)

    /**
     * An id that may be absent: the value itself, null in [Optional] for a JSON null or a
     * missing key, or null overall when something is there that is not an id.
     */
    private fun JsonObject.optionalId(key: String): Optional? = when (val value = this[key]) {
        null, JsonNull -> Optional(null)
        is JsonPrimitive -> value.takeIf { it.isString && Ids.isValid(it.content) }?.let { Optional(it.content) }
        else -> null
    }

    /** A value that may itself be null, told apart from "could not be read". */
    @JvmInline
    private value class Optional(val value: String?)

    private fun JsonObject.paper(): Paper = Paper(
        PaperTemplate.fromId(string("paper") ?: PaperTemplate.BLANK.id),
        PaperTone.fromId(string("tone") ?: PaperTone.WHITE.id),
    )

    private fun JsonObject.pageSize(): PageSize? {
        val width = float("width")?.coerceIn(PageSize.MIN_SIDE, PageSize.MAX_SIDE) ?: return null
        val height = float("height")?.coerceIn(PageSize.MIN_SIDE, PageSize.MAX_SIDE) ?: return null
        return PageSize(width, height)
    }

    private fun JsonObject.transform(): Affine? {
        val values = this["transform"] ?: return Affine.IDENTITY
        val numbers = (values as? JsonArray)?.map { (it as? JsonPrimitive)?.floatOrNull ?: return null } ?: return null
        if (numbers.size != 6 || numbers.any { !it.isFinite() }) return null
        val transform = Affine.fromFloatArray(numbers.toFloatArray())
        return transform.takeIf { it.inverse() != null }
    }

    private const val TYPE_STROKE = "stroke"
    private const val TYPE_TEXT = "text"
    private const val TYPE_STICKER = "sticker"
    private const val TYPE_IMAGE = "image"
    private const val TYPE_SHAPE = "shape"
    private const val TYPE_WEB = "web"
    private const val TYPE_TABLE = "table"

    private const val OPAQUE_BLACK = 0xFF000000.toInt()

    /** Longest title or folder name kept. */
    private const val MAX_NAME = 200
    private const val MAX_ORDER_KEY = 64
    private const val MAX_SETTING_KEY = 120
    private const val MAX_SETTING_VALUE = 4_000
}
