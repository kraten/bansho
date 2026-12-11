package app.bansho.mcp

import app.bansho.model.Bounds
import app.bansho.model.Element
import app.bansho.model.ImageElement
import app.bansho.model.LineHead
import app.bansho.model.Links
import app.bansho.model.PageSize
import app.bansho.model.Paper
import app.bansho.model.PaperTemplate
import app.bansho.model.PaperTone
import app.bansho.model.StickerElement
import app.bansho.model.StrokeElement
import app.bansho.model.TableElement
import app.bansho.model.TextElement
import app.bansho.model.TextFonts
import app.bansho.model.VectorElement
import app.bansho.model.VectorKind
import app.bansho.model.WebElement
import app.bansho.model.WebKind
import app.bansho.model.folder.FolderFormat
import app.bansho.model.geometry.Arrange
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** What a tool hands back: words, and pictures of pages. */
sealed interface Content {
    data class Text(val text: String) : Content

    class Image(val png: ByteArray) : Content
}

class ToolResult(val content: List<Content>, val isError: Boolean = false) {
    companion object {
        fun text(text: String) = ToolResult(listOf(Content.Text(text)))

        fun error(text: String) = ToolResult(listOf(Content.Text(text)), isError = true)
    }
}

class Tool(
    val name: String,
    val title: String,
    val description: String,
    val schema: JsonObject,
    /** Only reads: changes nothing in the folder. */
    val readOnly: Boolean,
    /** Can remove something the user wrote. */
    val destructive: Boolean = false,
    val run: (JsonObject) -> ToolResult,
)

/** The tools the connector offers Claude. */
class Tools(private val notes: Notes, private val zone: ZoneId = ZoneId.systemDefault()) {

    val all: List<Tool> = listOf(
        Tool(
            name = "list_notebooks",
            title = "List notebooks",
            description = "Lists the notebooks in the user's Bansho library (not those in the trash), most recently " +
                "changed first, with their page counts and folders.",
            schema = schema(optional = listOf("query" to string("Only notebooks whose title contains this."))),
            readOnly = true,
            run = ::listNotebooks,
        ),
        Tool(
            name = "read_notebook",
            title = "Read a notebook",
            description = "An outline of one notebook, page by page: the paper, how much is handwritten, the typed " +
                "text in full, shapes, pictures and PDF pages. Handwriting is not text: to read it, look at the page " +
                "with view_page.",
            schema = schema(required = listOf("notebook" to notebookArg())),
            readOnly = true,
            run = ::readNotebook,
        ),
        Tool(
            name = "view_page",
            title = "View a page",
            description = "Shows one page as a picture, handwriting and all, so it can be read, with rulers along " +
                "the top and left edges counting page points. Also lists the typed text and shapes on it with their " +
                "ids and places. Use the rulers to place anything you draw.",
            schema = schema(
                required = listOf("notebook" to notebookArg(), "page" to pageArg()),
                optional = listOf("scale" to number("Pixels per page point, 0.5 to 3. Default 1.5. Raise it to read small writing.")),
            ),
            readOnly = true,
            run = ::viewPage,
        ),
        Tool(
            name = "search_notes",
            title = "Search notes",
            description = "Finds notebooks, folders and typed text that contain some words. Handwriting is not " +
                "searched: to find something handwritten, view the likely pages.",
            schema = schema(required = listOf("query" to string("The words to look for."))),
            readOnly = true,
            run = ::search,
        ),
        Tool(
            name = "list_elements",
            title = "List what is on a page",
            description = "Everything on a page, one line each: its id, what it is, its box in page points " +
                "(x, y, width, height), its colour and any words. Use the ids with erase, move_elements and edit_text.",
            schema = schema(required = listOf("notebook" to notebookArg(), "page" to pageArg())),
            readOnly = true,
            run = ::listElements,
        ),
        Tool(
            name = "create_notebook",
            title = "Create a notebook",
            description = "Makes a new notebook with one empty page. It appears in the user's library the next " +
                "time Bansho is open on their tablet and the folder has synced.",
            schema = schema(
                required = listOf("title" to string("The notebook's title.")),
                optional = listOf(
                    "paper" to choice("The paper of its pages. Default ruled.", PaperTemplate.entries.map { it.id }),
                    "tone" to choice("The colour of the paper. Default white.", PaperTone.entries.map { it.id }),
                    "size" to choice("The page size. Default a4.", listOf("a4", "letter", "a4-landscape", "letter-landscape")),
                    "folder" to string("The name of a library folder to put it in. Default: the top of the library."),
                ),
            ),
            readOnly = false,
            run = ::createNotebook,
        ),
        Tool(
            name = "add_page",
            title = "Add a page",
            description = "Adds an empty page to a notebook, after a given page or at the end.",
            schema = schema(
                required = listOf("notebook" to notebookArg()),
                optional = listOf(
                    "after" to integer("The page number to add it after; 0 puts it first. Default: at the end."),
                    "paper" to choice("The paper. Default: the same as its neighbour.", PaperTemplate.entries.map { it.id }),
                ),
            ),
            readOnly = false,
            run = ::addPage,
        ),
        Tool(
            name = "draw",
            title = "Draw on a page",
            description = DRAW_HELP,
            schema = schema(
                required = listOf(
                    "notebook" to notebookArg(),
                    "page" to pageArg(),
                    "elements" to buildJsonObject {
                        put("type", "array")
                        put("description", "What to draw, in order: later ones sit on top.")
                        put("minItems", 1)
                        put("items", markSchema())
                    },
                ),
            ),
            readOnly = false,
            run = ::draw,
        ),
        Tool(
            name = "erase",
            title = "Erase",
            description = "Removes things from a page: those with the given ids, and everything lying wholly " +
                "inside the given region. This can remove the user's own handwriting, so erase only what you were " +
                "asked to, or what you drew yourself.",
            schema = schema(
                required = listOf("notebook" to notebookArg(), "page" to pageArg()),
                optional = listOf(
                    "ids" to buildJsonObject {
                        put("type", "array")
                        put("items", buildJsonObject { put("type", "string") })
                        put("description", "Ids from list_elements, view_page or draw.")
                    },
                    "region" to buildJsonObject {
                        put("type", "object")
                        put("description", "A box in page points. Everything wholly inside it is erased.")
                        putJsonObject("properties") {
                            for (key in listOf("x", "y", "width", "height")) put(key, buildJsonObject { put("type", "number") })
                        }
                        putJsonArray("required") { for (key in listOf("x", "y", "width", "height")) add(JsonPrimitive(key)) }
                    },
                ),
            ),
            readOnly = false,
            destructive = true,
            run = ::erase,
        ),
        Tool(
            name = "move_elements",
            title = "Move or turn",
            description = "Moves things on a page by an offset in page points, and can turn them about their middle " +
                "first. Things moved together keep their places relative to each other.",
            schema = schema(
                required = listOf(
                    "notebook" to notebookArg(),
                    "page" to pageArg(),
                    "ids" to buildJsonObject {
                        put("type", "array")
                        put("items", buildJsonObject { put("type", "string") })
                        put("minItems", 1)
                    },
                ),
                optional = listOf(
                    "dx" to number("How far right, in points. Negative moves left. Default 0."),
                    "dy" to number("How far down, in points. Negative moves up. Default 0."),
                    "turn" to number("Degrees to turn them, clockwise, about their middle. Negative turns anticlockwise. Default 0."),
                ),
            ),
            readOnly = false,
            run = ::move,
        ),
        Tool(
            name = "arrange",
            title = "Arrange",
            description = "Moves things back or forth in the stack of what is on a page: to the front, one step " +
                "forward past the next thing they overlap, one step backward, or to the back. Highlighter ink keeps " +
                "its place in the stack like anything else, so a highlight sent to the front tints what it covers.",
            schema = schema(
                required = listOf(
                    "notebook" to notebookArg(),
                    "page" to pageArg(),
                    "ids" to buildJsonObject {
                        put("type", "array")
                        put("items", buildJsonObject { put("type", "string") })
                        put("minItems", 1)
                    },
                    "to" to choice("Where they go.", listOf("front", "forward", "backward", "back")),
                ),
            ),
            readOnly = false,
            run = ::arrange,
        ),
        Tool(
            name = "edit_text",
            title = "Edit typed text",
            description = "Changes the words, size, colour or font of a typed text box.",
            schema = schema(
                required = listOf("notebook" to notebookArg(), "page" to pageArg(), "id" to string("The text box's id.")),
                optional = listOf(
                    "text" to string("The new words."),
                    "font_size" to number("Letter size in points."),
                    "color" to string("#RRGGBB or an ink name."),
                    "font" to string(FONT_HELP),
                ),
            ),
            readOnly = false,
            run = ::editText,
        ),
        Tool(
            name = "link",
            title = "Make things lead somewhere",
            description = "Makes things on a page lead somewhere: to a web address, or to another page of the same " +
                "notebook. In Bansho a small chain mark shows on them; tapping it, or tapping them while the notebook " +
                "is locked for reading, goes there. \"none\" takes a link off again.",
            schema = schema(
                required = listOf(
                    "notebook" to notebookArg(),
                    "page" to pageArg(),
                    "ids" to buildJsonObject {
                        put("type", "array")
                        put("items", buildJsonObject { put("type", "string") })
                        put("minItems", 1)
                    },
                    "to" to string("A web address, \"page N\" for a page of this notebook, or \"none\"."),
                ),
            ),
            readOnly = false,
            run = ::link,
        ),
    )

    fun call(name: String, arguments: JsonObject): ToolResult {
        val tool = all.firstOrNull { it.name == name } ?: return ToolResult.error("There is no tool called $name.")
        return try {
            tool.run(arguments)
        } catch (wrong: NotesException) {
            ToolResult.error(wrong.message ?: "That could not be done.")
        }
    }

    // ---- Reading --------------------------------------------------------------------

    private fun listNotebooks(args: JsonObject): ToolResult {
        val listed = notes.list(args.string("query"))
        if (listed.isEmpty()) {
            return ToolResult.text(
                if (args.string("query").isNullOrBlank()) {
                    "The library is empty, or Bansho has not copied it to this folder yet."
                } else {
                    "No notebook's title contains \"${args.string("query")}\"."
                },
            )
        }
        val lines = listed.map { item ->
            val book = item.notebook
            buildString {
                append("- \"").append(book.title).append("\": ")
                append(item.pages).append(if (item.pages == 1) " page" else " pages")
                item.folder?.let { append(", in ").append(it) }
                if (book.favorite) append(", starred")
                append(", changed ").append(date(book.contentAt))
                append(" (id ").append(book.id).append(")")
            }
        }
        return ToolResult.text("${listed.size} notebook${if (listed.size == 1) "" else "s"}:\n" + lines.joinToString("\n"))
    }

    private fun readNotebook(args: JsonObject): ToolResult {
        val view = notes.read()
        val notebook = notes.notebook(view, args.need("notebook"))
        val pages = view.livePages(notebook.id)
        val out = StringBuilder()
        out.append("\"").append(notebook.title).append("\", ").append(pages.size).append(if (pages.size == 1) " page" else " pages")
        notes.folderPath(view, notebook.folderId)?.let { out.append(", in ").append(it) }
        out.append(". Changed ").append(date(notebook.contentAt)).append(".\n")
        pages.forEachIndexed { index, page ->
            val elements = view.elements(page.id)
            out.append("\nPage ").append(index + 1).append(": ").append(paperWords(page.paper))
            page.pdf?.let { out.append(", over page ").append(it.pageIndex + 1).append(" of an imported PDF") }
            out.append(". ").append(counts(elements)).append('\n')
            for (text in elements.filterIsInstance<TextElement>()) {
                out.append("  Typed: \"").append(text.text.replace("\n", " / ")).append("\"\n")
            }
            for (table in elements.filterIsInstance<TableElement>()) {
                out.append("  Table:\n").append(tableWords(table, "    ")).append('\n')
            }
            for (web in elements.filterIsInstance<WebElement>()) {
                out.append("  ").append(webWords(web)).append('\n')
            }
        }
        out.append("\nHandwriting can only be read by looking: use view_page.")
        return ToolResult.text(out.toString())
    }

    private fun viewPage(args: JsonObject): ToolResult {
        val found = notes.page(args.need("notebook"), args.needInt("page"))
        val scale = (args.float("scale") ?: DEFAULT_SCALE).coerceIn(MIN_SCALE, MAX_SCALE)
        val elements = found.view.elements(found.page.id)
        val renderer = PageRenderer { hash -> notes.file(found.view, found.notebook.id, hash) }
        val png = renderer.render(found.page, elements, scale)
        val total = found.view.livePages(found.notebook.id).size
        val text = StringBuilder()
        text.append("\"").append(found.notebook.title).append("\", page ").append(found.number).append(" of ").append(total).append(". ")
        text.append(sizeWords(found.page.size)).append(", ").append(paperWords(found.page.paper)).append(".\n")
        found.page.pdf?.let { text.append("The page is drawn over page ").append(it.pageIndex + 1).append(" of an imported PDF.\n") }
        text.append(counts(elements)).append('\n')
        text.append(
            "The picture is ${scale}x: one point is $scale pixels, and the rulers count points from the top-left corner " +
                "of the page.\n",
        )
        val texts = elements.filterIsInstance<TextElement>()
        if (texts.isNotEmpty()) {
            text.append("\nTyped text:\n")
            for (t in texts) text.append("- ").append(describe(t, found)).append('\n')
        }
        val tables = elements.filterIsInstance<TableElement>()
        if (tables.isNotEmpty()) {
            text.append("\nTables:\n")
            for (t in tables) text.append("- ").append(describe(t, found)).append('\n').append(tableWords(t, "    ")).append('\n')
        }
        val webs = elements.filterIsInstance<WebElement>()
        if (webs.isNotEmpty()) {
            text.append("\nLinks and videos:\n")
            for (w in webs) text.append("- ").append(describe(w, found)).append('\n')
        }
        val linked = elements.filter { it.link != null && it !is WebElement }
        if (linked.isNotEmpty()) {
            text.append("\nLeading elsewhere:\n")
            for (l in linked) text.append("- ").append(describe(l, found)).append('\n')
        }
        val shapes = elements.filterIsInstance<StrokeElement>().filter { it.shape != null }
        if (shapes.isNotEmpty()) {
            text.append("\nShapes:\n")
            for (s in shapes) text.append("- ").append(describe(s, found)).append('\n')
        }
        return ToolResult(listOf(Content.Text(text.toString().trimEnd()), Content.Image(png)))
    }

    private fun search(args: JsonObject): ToolResult {
        val query = args.need("query").trim()
        if (query.isEmpty()) throw NotesException("Search for some words.")
        val view = notes.read()
        val hits = ArrayList<String>()
        for (folder in view.folders.values.filter { !it.deleted && it.name.contains(query, ignoreCase = true) }) {
            hits += "- Folder \"${folder.name}\""
        }
        for (notebook in view.liveNotebooks()) {
            if (notebook.title.contains(query, ignoreCase = true)) hits += "- Notebook \"${notebook.title}\" (id ${notebook.id})"
            view.livePages(notebook.id).forEachIndexed { index, page ->
                for (element in view.elements(page.id)) {
                    val words = when (element) {
                        is TextElement -> element.text
                        is TableElement -> element.cells.filter { it.isNotBlank() }.joinToString(" | ")
                        is WebElement -> listOf(element.title, element.description, element.url).filter { it.isNotBlank() }.joinToString(" ")
                        else -> continue
                    }
                    if (words.contains(query, ignoreCase = true)) {
                        hits += "- \"${notebook.title}\", page ${index + 1}: \"${snippet(words, query)}\""
                    }
                }
            }
            if (hits.size >= MAX_HITS) break
        }
        if (hits.isEmpty()) {
            return ToolResult.text("No title or typed text contains \"$query\". Handwriting is not searched: view the likely pages to read it.")
        }
        return ToolResult.text(hits.take(MAX_HITS).joinToString("\n") + "\n\nHandwriting is not searched.")
    }

    private fun listElements(args: JsonObject): ToolResult {
        val found = notes.page(args.need("notebook"), args.needInt("page"))
        val elements = found.view.elements(found.page.id)
        if (elements.isEmpty()) return ToolResult.text("Page ${found.number} is empty.")
        val lines = elements.map { "- " + describe(it, found) }
        return ToolResult.text(
            "${elements.size} thing${if (elements.size == 1) "" else "s"} on page ${found.number}, bottom first. " +
                "Boxes are x, y, width, height in points.\n" + lines.joinToString("\n"),
        )
    }

    // ---- Changing -------------------------------------------------------------------

    private fun createNotebook(args: JsonObject): ToolResult {
        val paper = Paper(
            args.string("paper")?.let { id -> PaperTemplate.entries.firstOrNull { it.id == id } ?: badChoice("paper", id) }
                ?: PaperTemplate.RULED,
            args.string("tone")?.let { id -> PaperTone.entries.firstOrNull { it.id == id } ?: badChoice("tone", id) }
                ?: PaperTone.WHITE,
        )
        val size = when (val name = args.string("size") ?: "a4") {
            "a4" -> PageSize.A4
            "letter" -> PageSize.LETTER
            "a4-landscape" -> PageSize.A4.rotated()
            "letter-landscape" -> PageSize.LETTER.rotated()
            else -> badChoice("size", name)
        }
        val (notebook, page) = notes.createNotebook(args.need("title"), paper, size, args.string("folder"))
        return ToolResult.text(
            "Made \"${notebook.title}\" (id ${notebook.id}) with one ${paperWords(paper)} page, " +
                "${sizeWords(page.size)}. Draw on it as page 1. $ARRIVES",
        )
    }

    private fun addPage(args: JsonObject): ToolResult {
        val paper = args.string("paper")?.let { id ->
            Paper(PaperTemplate.entries.firstOrNull { it.id == id } ?: badChoice("paper", id), PaperTone.WHITE)
        }
        val number = notes.addPage(args.need("notebook"), args.int("after"), paper?.let { chosen ->
            // The tone follows the notebook; only the pattern was asked for.
            val view = notes.read()
            Paper(chosen.template, notes.notebook(view, args.need("notebook")).paper.tone)
        })
        return ToolResult.text("Added page $number. $ARRIVES")
    }

    private fun draw(args: JsonObject): ToolResult {
        val found = notes.page(args.need("notebook"), args.needInt("page"))
        val marks = (args["elements"] as? JsonArray)?.mapIndexed { i, item ->
            readMark(item as? JsonObject ?: throw NotesException("Element ${i + 1} is not an object."))
        } ?: throw NotesException("elements must be a list.")
        if (marks.isEmpty()) throw NotesException("Give at least one element.")
        if (marks.size > MAX_MARKS) throw NotesException("Draw at most $MAX_MARKS elements at a time.")
        val made = notes.draw(found, marks)
        val lines = made.mapIndexed { i, elements ->
            "- ${i + 1}. ${marks[i].type}: " + elements.joinToString(", ") { it.id }
        }
        val outside = made.flatten().filter { !Bounds(0f, 0f, found.page.size.width, found.page.size.height).intersects(it.bounds) }
        val warning = if (outside.isNotEmpty()) "\n${outside.size} of them lie off the page, where nobody will see them." else ""
        return ToolResult.text(
            "Drew ${made.size} element${if (made.size == 1) "" else "s"} on page ${found.number} of \"${found.notebook.title}\". " +
                "Ids:\n" + lines.joinToString("\n") + warning + "\n$ARRIVES",
        )
    }

    private fun erase(args: JsonObject): ToolResult {
        val found = notes.page(args.need("notebook"), args.needInt("page"))
        val ids = args.strings("ids")
        val region = (args["region"] as? JsonObject)?.let { box ->
            val x = box.float("x") ?: throw NotesException("region needs x")
            val y = box.float("y") ?: throw NotesException("region needs y")
            val w = box.float("width") ?: throw NotesException("region needs width")
            val h = box.float("height") ?: throw NotesException("region needs height")
            Bounds(x, y, x + w, y + h)
        }
        if (ids.isEmpty() && region == null) throw NotesException("Say what to erase: ids, a region, or both.")
        val count = notes.erase(found, ids, region)
        if (count == 0) return ToolResult.text("Nothing lies wholly inside that region, so nothing was erased.")
        return ToolResult.text("Erased $count thing${if (count == 1) "" else "s"} from page ${found.number}. $ARRIVES")
    }

    private fun move(args: JsonObject): ToolResult {
        val found = notes.page(args.need("notebook"), args.needInt("page"))
        val turn = args.float("turn") ?: 0f
        val count = notes.move(found, args.strings("ids"), args.float("dx") ?: 0f, args.float("dy") ?: 0f, turn)
        val verb = if (turn != 0f) "Turned" else "Moved"
        return ToolResult.text("$verb $count thing${if (count == 1) "" else "s"}. $ARRIVES")
    }

    private fun link(args: JsonObject): ToolResult {
        val found = notes.page(args.need("notebook"), args.needInt("page"))
        val to = notes.linkOf(found, args.need("to"))
        val changed = notes.link(found, args.strings("ids"), to)
        if (changed == 0) return ToolResult.text("They already lead there; nothing changed.")
        val where = to?.let { linkWords(found, it) }
        val what = if (changed == 1) "It" else "$changed things"
        return ToolResult.text((if (where == null) "$what no longer lead anywhere." else "$what now lead to $where.") + " $ARRIVES")
    }

    /** Where a link leads, in words: "page 3", or the web address. */
    private fun linkWords(found: Notes.Found, link: String): String {
        val page = Links.pageOf(link) ?: return link
        val number = found.view.livePages(found.notebook.id).indexOfFirst { it.id == page }
        return if (number >= 0) "page ${number + 1}" else "a page no longer in this notebook"
    }

    private fun arrange(args: JsonObject): ToolResult {
        val found = notes.page(args.need("notebook"), args.needInt("page"))
        val action = when (val to = args.need("to")) {
            "front" -> Arrange.TO_FRONT
            "forward" -> Arrange.FORWARD
            "backward" -> Arrange.BACKWARD
            "back" -> Arrange.TO_BACK
            else -> throw NotesException("\"$to\" is not a place: use front, forward, backward or back.")
        }
        val moved = notes.arrange(found, args.strings("ids"), action)
        if (moved == 0) return ToolResult.text("They are already there; nothing moved.")
        return ToolResult.text("Moved ${if (moved == 1) "it" else "them"} ${args.need("to")}. $ARRIVES")
    }

    private fun editText(args: JsonObject): ToolResult {
        val found = notes.page(args.need("notebook"), args.needInt("page"))
        val colour = args.string("color")?.let { Drawing.colourOf(it, Drawing.INK) }
        val font = args.string("font")?.let { Drawing.fontOf(it) }
        val edited = notes.editText(found, args.need("id"), args.string("text"), args.float("font_size"), colour, font)
        return ToolResult.text("The text box now reads \"${edited.text}\". $ARRIVES")
    }

    // ---- Words ----------------------------------------------------------------------

    private fun describe(element: Element, found: Notes.Found): String {
        val leads = element.link?.takeIf { element !is WebElement }?.let { ", leads to ${linkWords(found, it)}" }.orEmpty()
        return describeOnly(element) + leads
    }

    private fun describeOnly(element: Element): String {
        val b = element.bounds
        val box = "(${b.left.roundToInt()}, ${b.top.roundToInt()}, ${(b.right - b.left).roundToInt()}, ${(b.bottom - b.top).roundToInt()})"
        return when (element) {
            is TableElement ->
                "${element.id}: table of ${element.rows} rows by ${element.columns} columns $box, ${element.fontSize.roundToInt()} pt" +
                    if (element.header) ", the first row headings" else ""
            is WebElement -> "${element.id}: ${webWords(element)} $box"
            is TextElement -> {
                val font = TextFonts.find(element.font)?.takeIf { element.font != TextFonts.DEFAULT }?.let { ", in ${it.name}" }.orEmpty()
                "${element.id}: text $box, ${element.fontSize.roundToInt()} pt, ${FolderFormat.colour(element.color)}$font: \"${element.text}\""
            }
            is StrokeElement -> {
                val what = element.shape?.name?.lowercase() ?: if (element.brush.kind.name == "HIGHLIGHTER") "highlight" else "handwriting"
                "${element.id}: $what $box, ${FolderFormat.colour(element.brush.colorArgb)}"
            }
            is StickerElement -> "${element.id}: sticker ${element.sticker} $box"
            is ImageElement -> "${element.id}: picture $box"
            is VectorElement -> {
                val what = if (element.kind == VectorKind.LINE) {
                    if (element.endHead != LineHead.NONE || element.startHead != LineHead.NONE) "arrow" else "line"
                } else {
                    element.kind.name.lowercase()
                }
                "${element.id}: $what $box, ${FolderFormat.colour(element.style.strokeColor)}"
            }
        }
    }

    private fun counts(elements: List<Element>): String {
        val strokes = elements.filterIsInstance<StrokeElement>()
        val handwriting = strokes.count { it.shape == null && it.brush.kind.name != "HIGHLIGHTER" }
        val parts = listOfNotNull(
            "$handwriting handwritten stroke${if (handwriting == 1) "" else "s"}",
            strokes.count { it.shape != null }.takeIf { it > 0 }?.let { "$it shape${if (it == 1) "" else "s"}" },
            strokes.count { it.brush.kind.name == "HIGHLIGHTER" }.takeIf { it > 0 }?.let { "$it highlight${if (it == 1) "" else "s"}" },
            elements.count { it is TextElement }.takeIf { it > 0 }?.let { "$it text box${if (it == 1) "" else "es"}" },
            elements.count { it is ImageElement }.takeIf { it > 0 }?.let { "$it picture${if (it == 1) "" else "s"}" },
            elements.count { it is StickerElement }.takeIf { it > 0 }?.let { "$it sticker${if (it == 1) "" else "s"}" },
            elements.count { it is TableElement }.takeIf { it > 0 }?.let { "$it table${if (it == 1) "" else "s"}" },
            elements.count { it is WebElement && it.kind == WebKind.VIDEO }.takeIf { it > 0 }?.let { "$it video${if (it == 1) "" else "s"}" },
            elements.count { it is WebElement && it.kind != WebKind.VIDEO }.takeIf { it > 0 }?.let { "$it web link${if (it == 1) "" else "s"}" },
        )
        return if (elements.isEmpty()) "Nothing on it yet." else parts.joinToString(", ").replaceFirstChar { it.uppercase() } + "."
    }

    /** A table's words, a row to a line, cells between bars. */
    private fun tableWords(table: TableElement, indent: String): String = (0 until table.rows).joinToString("\n") { r ->
        indent + (0 until table.columns).joinToString(" | ") { c -> table.cell(r, c).replace("\n", " / ") }
    }

    private fun webWords(web: WebElement): String {
        val what = when (web.kind) {
            WebKind.VIDEO -> "YouTube video"
            WebKind.CARD -> "web page with a preview"
            WebKind.LINK -> "web link"
        }
        val title = web.title.takeIf { it.isNotBlank() }?.let { " \"$it\"" }.orEmpty()
        return "$what$title, ${web.url}"
    }

    private fun paperWords(paper: Paper) = "${paper.template.id} ${paper.tone.id} paper"

    private fun sizeWords(size: PageSize): String {
        val name = when (size) {
            PageSize.A4 -> " (A4)"
            PageSize.LETTER -> " (US Letter)"
            PageSize.A4.rotated() -> " (A4 landscape)"
            PageSize.LETTER.rotated() -> " (US Letter landscape)"
            else -> ""
        }
        return "${size.width.roundToInt()} x ${size.height.roundToInt()} points$name"
    }

    private fun date(millis: Long): String =
        if (millis <= 0L) "at an unknown time" else DATE.format(Instant.ofEpochMilli(millis).atZone(zone))

    private fun snippet(text: String, query: String): String {
        val flat = text.replace('\n', ' ')
        val at = flat.indexOf(query, ignoreCase = true).coerceAtLeast(0)
        val from = (at - SNIPPET).coerceAtLeast(0)
        val to = (at + query.length + SNIPPET).coerceAtMost(flat.length)
        return (if (from > 0) "..." else "") + flat.substring(from, to) + (if (to < flat.length) "..." else "")
    }

    private fun badChoice(what: String, value: String): Nothing = throw NotesException("\"$value\" is not a $what Bansho has.")

    // ---- Arguments ------------------------------------------------------------------

    private fun readMark(obj: JsonObject): Mark = Mark(
        type = obj.string("type")?.lowercase() ?: throw NotesException("every element needs a type: ${Drawing.TYPES.joinToString()}"),
        x = obj.float("x"),
        y = obj.float("y"),
        width = obj.float("width"),
        height = obj.float("height"),
        points = (obj["points"] as? JsonArray)?.map { point ->
            val pair = point as? JsonArray ?: throw NotesException("points are [x, y] pairs")
            val x = (pair.getOrNull(0) as? JsonPrimitive)?.floatOrNull
            val y = (pair.getOrNull(1) as? JsonPrimitive)?.floatOrNull
            if (x == null || y == null) throw NotesException("points are [x, y] pairs of numbers")
            x to y
        },
        color = obj.string("color"),
        strokeWidth = obj.float("stroke_width"),
        text = obj.string("text"),
        label = obj.string("label"),
        fontSize = obj.float("font_size"),
        font = obj.string("font"),
        fill = obj.string("background"),
        fillStyle = obj.string("fill_style"),
        strokeStyle = obj.string("stroke_style"),
        sloppiness = obj.int("sloppiness"),
        roundEdges = (obj["round_edges"] as? JsonPrimitive)?.content?.toBooleanStrictOrNull(),
        opacity = obj.int("opacity"),
        arrowType = obj.string("arrow_type"),
        startHead = obj.string("start_head"),
        endHead = obj.string("end_head"),
        rows = (obj["rows"] as? JsonArray)?.map { row ->
            (row as? JsonArray)?.map { cell ->
                val value = cell as? JsonPrimitive ?: throw NotesException("a table's cells are words")
                value.content
            } ?: throw NotesException("a table's rows are lists of cells: [[\"a\", \"b\"], [\"c\", \"d\"]]")
        },
        header = (obj["header"] as? JsonPrimitive)?.content?.toBooleanStrictOrNull(),
        url = obj.string("url"),
        link = obj.string("link"),
    )

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.need(key: String): String = string(key)?.takeIf { it.isNotBlank() } ?: throw NotesException("$key is needed.")

    private fun JsonObject.float(key: String): Float? = (this[key] as? JsonPrimitive)?.floatOrNull?.takeIf { it.isFinite() }

    private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.floatOrNull?.roundToInt() }

    private fun JsonObject.needInt(key: String): Int = int(key) ?: throw NotesException("$key is needed, as a number.")

    private fun JsonObject.strings(key: String): List<String> =
        (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }.orEmpty()

    // ---- Schemas --------------------------------------------------------------------

    private fun schema(
        required: List<Pair<String, JsonObject>> = emptyList(),
        optional: List<Pair<String, JsonObject>> = emptyList(),
    ): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") { for ((key, value) in required + optional) put(key, value) }
        putJsonArray("required") { for ((key, _) in required) add(JsonPrimitive(key)) }
        put("additionalProperties", false)
    }

    private fun string(description: String) = typed("string", description)

    private fun number(description: String) = typed("number", description)

    private fun integer(description: String) = typed("integer", description)

    private fun typed(type: String, description: String) = buildJsonObject {
        put("type", type)
        put("description", description)
    }

    private fun choice(description: String, values: List<String>) = buildJsonObject {
        put("type", "string")
        put("description", description)
        put("enum", buildJsonArray { values.forEach { add(JsonPrimitive(it)) } })
    }

    private fun notebookArg() = string("The notebook: its title, a part of the title only it has, or its id.")

    private fun pageArg() = buildJsonObject {
        put("type", "integer")
        put("minimum", 1)
        put("description", "The page number, counting from 1.")
    }

    private fun markSchema(): JsonObject = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            put("type", choice("What to draw.", Drawing.TYPES))
            put("x", number("Left edge, in points from the page's left edge (shapes, highlight, text)."))
            put("y", number("Top edge, in points from the page's top edge (shapes, highlight, text)."))
            put("width", number("Width in points (shapes, highlight; for text, the width the words wrap in)."))
            put("height", number("Height in points (shapes, highlight)."))
            put(
                "points",
                buildJsonObject {
                    put("type", "array")
                    put("description", "For line, arrow and freehand: [[x, y], ...] in points. An arrow's head is on the last point.")
                    put(
                        "items",
                        buildJsonObject {
                            put("type", "array")
                            put("items", buildJsonObject { put("type", "number") })
                            put("minItems", 2)
                            put("maxItems", 2)
                        },
                    )
                },
            )
            put("color", string("#RRGGBB, or an ink name: ${Drawing.NAMED.keys.joinToString()}. Default black; yellow for highlight."))
            put("stroke_width", number("Line width in points, 0.3 to 40. Default ${Drawing.DEFAULT_STROKE}."))
            put("text", string("The words, for text. A new line starts with \\n."))
            put("label", string("Words centred inside a shape, or over the middle of a line or arrow."))
            put("font_size", number("Letter size in points: ${Drawing.DEFAULT_FONT.roundToInt()} for text, ${Drawing.DEFAULT_LABEL_FONT.roundToInt()} for labels by default."))
            put("font", string(FONT_HELP))
            put("background", string("Shapes: an inside colour, #RRGGBB or an ink name. Light washes read best: #FFC9C9, #B2F2BB, #A5D8FF, #FFEC99, #D0BFFF. Default none."))
            put("fill_style", choice("Shapes with a background: how it is filled. Default solid.", listOf("solid", "hachure", "cross-hatch")))
            put("stroke_style", choice("Shapes and lines: the outline. Default solid.", listOf("solid", "dashed", "dotted")))
            put("sloppiness", buildJsonObject {
                put("type", "integer")
                put("minimum", 0)
                put("maximum", 2)
                put("description", "Shapes and lines: 0 ruled, 1 sketched by a steady hand (default), 2 sketched loosely.")
            })
            put("round_edges", buildJsonObject {
                put("type", "boolean")
                put("description", "Rectangles, diamonds and triangles: round corners. Default true.")
            })
            put("opacity", buildJsonObject {
                put("type", "integer")
                put("minimum", 0)
                put("maximum", 100)
                put("description", "Shapes and lines: 0 to 100. Default 100.")
            })
            put("arrow_type", choice("Lines and arrows: straight from point to point, a smooth curve through them, or elbowed at right angles between the first and last. Default straight.", listOf("straight", "curved", "elbow")))
            put("start_head", choice("Lines and arrows: what ends the first point. Default none.", listOf("none", "arrow", "triangle", "dot", "bar")))
            put("end_head", choice("Lines and arrows: what ends the last point. Default arrow for an arrow, none for a line.", listOf("none", "arrow", "triangle", "dot", "bar")))
            put(
                "rows",
                buildJsonObject {
                    put("type", "array")
                    put("description", "For table: the cells, row by row: [[\"Name\", \"Charge\"], [\"Proton\", \"+1\"]].")
                    put("items", buildJsonObject { put("type", "array"); put("items", buildJsonObject { put("type", "string") }) })
                },
            )
            put("header", buildJsonObject {
                put("type", "boolean")
                put("description", "Table: whether the first row is headings, set bold on a tint. Default true.")
            })
            put("url", string("For link and video: the web address. A video is a YouTube address."))
            put("link", string("Any element: where tapping it leads in Bansho, a web address or \"page N\" of this notebook."))
        }
        putJsonArray("required") { add(JsonPrimitive("type")) }
    }

    companion object {
        private const val DEFAULT_SCALE = 1.5f
        private const val MIN_SCALE = 0.5f
        private const val MAX_SCALE = 3f
        private const val MAX_HITS = 60
        private const val MAX_MARKS = 200
        private const val SNIPPET = 40
        private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm")

        private const val ARRIVES = "It shows in Bansho once the folder has synced to the tablet and the app is open."

        val DRAW_HELP = """
            Draws on a page, the way a person would with Bansho's shape and text tools, so the user can erase,
            select and move what you draw like their own ink. Coordinates are page points from the top-left corner
            (an A4 page is 595 wide and 842 tall); view_page shows the page with rulers, so look before you place.

            Element types:
            - rectangle, ellipse, diamond, triangle: x, y, width, height; an optional label is centred inside.
              They are drawn the way a whiteboard sketches them; background, fill_style, stroke_style, sloppiness,
              round_edges and opacity set their look.
            - line, arrow: points [[x1, y1], [x2, y2], ...]; an arrow's head is on the last point; optional label.
              arrow_type straight, curved or elbow; start_head and end_head none, arrow, triangle, dot or bar.
              The user can stretch and bend them later, and the heads keep their size.
            - freehand: points along a hand-drawn line.
            - highlight: x, y, width, height; a translucent marker over what is there.
            - text: x, y and text; optional width to wrap in, font_size, color and font (by name).
            - table: x, y and rows (a list of rows, each a list of cells); header true makes the first row
              headings; optional width to spread the columns over, font_size (default 14) and color. The user
              types in its cells and adds rows and columns in Bansho.
            - link: x, y and url; optional text, the words shown for it (default the address). Tapping it opens
              the address in the browser.
            - video: x, y and a YouTube url; optional text as its title and width (default 320). It plays on the
              page when the user presses play.
            Any element can also take link: a web address, or "page N" to lead to another page of this notebook.

            Leave room around words: about 1.25 times the font size per line. Keep to the page, and away from
            what the user wrote unless you are marking it up. Returns the ids of what was made.
        """.trimIndent()
    }
}

/** What the connector says about the fonts typed words can be set in. */
private val FONT_HELP: String =
    "Text: the font, by name. Default the plain sans. " +
        TextFonts.ALL.filter { it.id != TextFonts.DEFAULT }.groupBy { it.group }.entries.joinToString("; ") { (group, fonts) ->
            "${group.name.lowercase()}: ${fonts.joinToString { it.name }}"
        } + "."
