package app.bansho.mcp

import app.bansho.model.Affine
import app.bansho.model.BrushKind
import app.bansho.model.BrushSpec
import app.bansho.model.Ids
import app.bansho.model.LineHead
import app.bansho.model.Links
import app.bansho.model.OrderKey
import app.bansho.model.Page
import app.bansho.model.PageSize
import app.bansho.model.Paper
import app.bansho.model.PaperTemplate
import app.bansho.model.PaperTone
import app.bansho.model.ShapeKind
import app.bansho.model.StrokeElement
import app.bansho.model.StrokePoints
import app.bansho.model.TableElement
import app.bansho.model.TextElement
import app.bansho.model.VectorElement
import app.bansho.model.VectorKind
import app.bansho.model.WebElement
import app.bansho.model.WebKind
import app.bansho.model.folder.ElementRecord
import app.bansho.model.folder.FileTree
import app.bansho.model.folder.FolderFormat
import app.bansho.model.folder.FolderLayout
import app.bansho.model.folder.FolderRecord
import app.bansho.model.folder.FolderView
import app.bansho.model.folder.NotebookRecord
import app.bansho.model.folder.PageRecord
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

class ConnectorTest {
    private val root: File = Files.createTempDirectory("bansho-folder").toFile()
    private val tree = FileTree(root)
    private var now = 1_765_000_000_000L
    private val notes = Notes(tree) { now }
    private val tools = Tools(notes)

    private val book = Ids.next()
    private val page = Ids.next()
    private val handwriting = Ids.next()
    private val typed = Ids.next()

    /** A notebook as the app would have copied it into the folder: a wavy line of handwriting and a typed note. */
    private fun library(paper: Paper = Paper(PaperTemplate.RULED, PaperTone.WHITE)) {
        val stamp = 100L
        val folder = Ids.next()
        tree.write(listOf(FolderLayout.LIBRARY), FolderFormat.encodeLibrary(listOf(FolderRecord(folder, "Semester 2", null, -1, 1L, stamp))))
        val notebook = NotebookRecord(book, "Organic Chemistry", folder, 0, paper, PageSize.A4, false, 1L, now, null, stamp)
        val pages = listOf(PageRecord(Page(page, book, OrderKey.FIRST, PageSize.A4, paper, null), stamp))
        tree.write(FolderLayout.notebookPath("Organic Chemistry.bansho"), FolderFormat.encodeNotebook(FolderFormat.NotebookFile(notebook, pages)))
        val n = 120
        val wave = StrokePoints(
            x = FloatArray(n) { 80f + it * 3f },
            y = FloatArray(n) { 110f + 8f * sin(it / 6.0 * PI).toFloat() },
            t = IntArray(n) { it * 8 },
            pressure = FloatArray(n) { 0.7f },
        )
        val elements = listOf(
            ElementRecord(handwriting, page, stamp, StrokeElement(handwriting, page, 1L, BrushSpec(BrushKind.PEN, 0xFF1C2120.toInt(), 1.4f), wave)),
            ElementRecord(typed, page, stamp, TextElement(typed, page, 2L, "Alkenes add across the double bond", 260f, 20f, 16f, 0xFF27479B.toInt(), Affine.translation(80f, 150f))),
        )
        tree.write(FolderLayout.pagePath("Organic Chemistry.bansho", page), FolderFormat.encodePage(FolderFormat.PageFile(page, elements)))
    }

    private fun call(name: String, json: String): ToolResult = tools.call(name, Json.parseToJsonElement(json).jsonObject)

    private fun ToolResult.words() = content.filterIsInstance<Content.Text>().joinToString("\n") { it.text }

    @Test
    fun notebooksAreListedWithTheirFolders() {
        library()
        val result = call("list_notebooks", "{}")
        assertThat(result.isError).isFalse()
        assertThat(result.words()).contains("\"Organic Chemistry\": 1 page, in Semester 2")
    }

    @Test
    fun aPageIsShownAsAPictureWithItsTypedText() {
        library()
        val result = call("view_page", """{ "notebook": "organic", "page": 1 }""")
        assertThat(result.isError).isFalse()
        assertThat(result.words()).contains("Alkenes add across the double bond")
        assertThat(result.words()).contains("1 handwritten stroke")
        val png = result.content.filterIsInstance<Content.Image>().single().png
        val image = ImageIO.read(png.inputStream())
        assertThat(image.width).isEqualTo((595 * 1.5f).toInt() + PageRenderer.GUTTER + 1)
        // The handwriting is there: dark pixels where the wave runs, near (80, 110) on the page.
        val x = PageRenderer.GUTTER + (140 * 1.5f).toInt()
        val darkest = (PageRenderer.GUTTER + (95 * 1.5f).toInt()..PageRenderer.GUTTER + (125 * 1.5f).toInt())
            .minOf { y -> image.getRGB(x, y) and 0xFF }
        assertThat(darkest).isLessThan(100)
    }

    @Test
    fun drawingWritesOneSetOfChangesTheAppCanBringIn() {
        library()
        val result = call(
            "draw",
            """
            { "notebook": "Organic Chemistry", "page": 1, "elements": [
                { "type": "rectangle", "x": 80, "y": 220, "width": 160, "height": 60, "label": "Alkene" },
                { "type": "arrow", "points": [[240, 250], [330, 250]], "color": "blue" },
                { "type": "ellipse", "x": 330, "y": 220, "width": 160, "height": 60, "label": "Alkane", "color": "#C2382E" },
                { "type": "text", "x": 80, "y": 300, "text": "Hydrogenation adds H2 over a metal catalyst" },
                { "type": "highlight", "x": 78, "y": 148, "width": 262, "height": 22 }
            ] }
            """.trimIndent(),
        )
        assertThat(result.isError).isFalse()
        val inbox = tree.list(listOf(FolderLayout.INBOX))
        assertThat(inbox).hasSize(1)
        val changes = FolderFormat.decodeChanges(tree.read(listOf(FolderLayout.INBOX, inbox.single().name))!!)
        assertThat(changes.author).isEqualTo(Notes.AUTHOR)

        val drawn = changes.elements.mapNotNull { it.element }
        // Boxes and arrows are drawn as a whiteboard draws them: shapes the user can stretch and bend.
        val shapes = drawn.filterIsInstance<VectorElement>().map { it.kind }
        assertThat(shapes).containsExactly(VectorKind.RECTANGLE, VectorKind.LINE, VectorKind.ELLIPSE).inOrder()
        val arrow = drawn.filterIsInstance<VectorElement>().single { it.kind == VectorKind.LINE }
        assertThat(arrow.endHead).isEqualTo(LineHead.ARROW)
        assertThat(arrow.style.strokeColor).isEqualTo(Drawing.NAMED.getValue("blue"))
        val words = drawn.filterIsInstance<TextElement>().map { it.text }
        assertThat(words).containsExactly("Alkene", "Alkane", "Hydrogenation adds H2 over a metal catalyst")
        assertThat(drawn.filterIsInstance<StrokeElement>().count { it.brush.kind == BrushKind.HIGHLIGHTER }).isEqualTo(1)
        // Everything new sits above what was there, and is stamped above it, so the app takes it as newest.
        assertThat(drawn.minOf { it.z }).isGreaterThan(2L)
        assertThat(changes.elements.minOf { it.stamp }).isGreaterThan(100L)

        // The label sits in the middle of its box.
        val label = drawn.filterIsInstance<TextElement>().first { it.text == "Alkene" }
        val middle = (label.bounds.left + label.bounds.right) / 2f
        assertThat(middle).isWithin(1f).of(160f)

        // Read again, the page has them, laid over the copy.
        val view = FolderView.read(tree)
        assertThat(view.elements(page)).hasSize(2 + drawn.size)
        writeDemo("page-with-diagram.png")
    }

    @Test
    fun tablesLinksAndVideosAreDrawnReadAndLinked() {
        library()
        call("add_page", """{ "notebook": "Organic Chemistry" }""")
        now += 1_000
        val drew = call(
            "draw",
            """
            { "notebook": "Organic Chemistry", "page": 1, "elements": [
                { "type": "table", "x": 80, "y": 420, "rows": [["Reaction", "Reagent"], ["Hydrogenation", "H2, Pt"], ["Hydration", "H2O, H+"]] },
                { "type": "link", "x": 80, "y": 560, "url": "en.wikipedia.org/wiki/Alkene", "text": "Alkenes on Wikipedia" },
                { "type": "video", "x": 300, "y": 560, "url": "https://youtu.be/dQw4w9WgXcQ", "text": "Addition reactions" },
                { "type": "rectangle", "x": 80, "y": 640, "width": 120, "height": 40, "label": "Next", "link": "page 2" }
            ] }
            """.trimIndent(),
        )
        assertThat(drew.isError).isFalse()
        val elements = FolderView.read(tree).elements(page)
        val table = elements.filterIsInstance<TableElement>().single()
        assertThat(table.rows).isEqualTo(3)
        assertThat(table.cell(1, 1)).isEqualTo("H2, Pt")
        assertThat(table.header).isTrue()
        val webs = elements.filterIsInstance<WebElement>()
        assertThat(webs.map { it.kind }).containsExactly(WebKind.LINK, WebKind.VIDEO)
        assertThat(webs.first().url).isEqualTo("https://en.wikipedia.org/wiki/Alkene")
        val pageTwo = FolderView.read(tree).livePages(FolderView.read(tree).liveNotebooks().single { it.title == "Organic Chemistry" }.id)[1].id
        val box = elements.filterIsInstance<VectorElement>().single()
        assertThat(box.link).isEqualTo(Links.toPage(pageTwo))

        val view = call("view_page", """{ "notebook": "organic", "page": 1 }""")
        assertThat(view.words()).contains("Hydrogenation | H2, Pt")
        assertThat(view.words()).contains("YouTube video \"Addition reactions\", https://youtu.be/dQw4w9WgXcQ")
        assertThat(view.words()).contains("leads to page 2")
        File("build/reports").mkdirs()
        File("build/reports/connector-web-table.png").writeBytes(view.content.filterIsInstance<Content.Image>().single().png)
        assertThat(call("search_notes", """{ "query": "Pt" }""").words()).contains("page 1")

        now += 1_000
        val linked = call("link", """{ "notebook": "organic", "page": 1, "ids": ["${table.id}"], "to": "example.org/alkenes" }""")
        assertThat(linked.words()).contains("now lead to https://example.org/alkenes")
        assertThat(FolderView.read(tree).elements(page).single { it.id == table.id }.link).isEqualTo("https://example.org/alkenes")
        now += 1_000
        call("link", """{ "notebook": "organic", "page": 1, "ids": ["${table.id}"], "to": "none" }""")
        assertThat(FolderView.read(tree).elements(page).single { it.id == table.id }.link).isNull()
        assertThat(call("link", """{ "notebook": "organic", "page": 1, "ids": ["${table.id}"], "to": "page 9" }""").isError).isTrue()
    }

    @Test
    fun erasingByIdOrRegionWritesDeletions() {
        library()
        val drew = call("draw", """{ "notebook": "Organic Chemistry", "page": 1, "elements": [ { "type": "line", "points": [[400, 600], [500, 600]] } ] }""")
        val lineId = Regex("line: (\\S+)").find(drew.words())!!.groupValues[1]
        assertThat(call("erase", """{ "notebook": "Organic Chemistry", "page": 1, "ids": ["$lineId"] }""").words()).contains("Erased 1 thing")
        assertThat(FolderView.read(tree).elements(page).map { it.id }).doesNotContain(lineId)

        now += 1_000
        val region = call("erase", """{ "notebook": "Organic Chemistry", "page": 1, "region": { "x": 70, "y": 90, "width": 380, "height": 40 } }""")
        assertThat(region.words()).contains("Erased 1 thing")
        assertThat(FolderView.read(tree).elements(page).map { it.id }).containsExactly(typed)
    }

    @Test
    fun textIsEditedAndThingsAreMoved() {
        library()
        call("edit_text", """{ "notebook": "Organic Chemistry", "page": 1, "id": "$typed", "text": "Alkenes: addition reactions" }""")
        now += 1_000
        call("move_elements", """{ "notebook": "Organic Chemistry", "page": 1, "ids": ["$typed"], "dx": 10, "dy": -20 }""")
        val text = FolderView.read(tree).elements(page).filterIsInstance<TextElement>().single()
        assertThat(text.text).isEqualTo("Alkenes: addition reactions")
        assertThat(text.transform).isEqualTo(Affine.translation(90f, 130f))
    }

    @Test
    fun textTakesAFontByNameAndSaysWhichItIsIn() {
        library()
        call("edit_text", """{ "notebook": "Organic Chemistry", "page": 1, "id": "$typed", "font": "Indie Flower" }""")
        val text = FolderView.read(tree).elements(page).filterIsInstance<TextElement>().single()
        assertThat(text.font).isEqualTo("indie-flower")
        assertThat(call("list_elements", """{ "notebook": "Organic Chemistry", "page": 1 }""").words()).contains("in Indie Flower")
        // A font the app does not carry is refused, and the fonts it does carry are named.
        val refused = call("edit_text", """{ "notebook": "Organic Chemistry", "page": 1, "id": "$typed", "font": "Wingdings" }""")
        assertThat(refused.words()).contains("Caveat")
    }

    @Test
    fun thingsAreTurnedAboutTheirMiddle() {
        library()
        val drew = call("draw", """{ "notebook": "Organic Chemistry", "page": 1, "elements": [ { "type": "rectangle", "x": 100, "y": 400, "width": 200, "height": 40 } ] }""")
        val id = Regex("rectangle: (\\S+)").find(drew.words())!!.groupValues[1]
        now += 1_000
        assertThat(call("move_elements", """{ "notebook": "Organic Chemistry", "page": 1, "ids": ["$id"], "turn": 90 }""").words())
            .contains("Turned 1 thing")
        val box = FolderView.read(tree).elements(page).single { it.id == id }.bounds
        // Stood on end about its middle (200, 420): now about 40 wide and 200 tall.
        assertThat((box.left + box.right) / 2f).isWithin(1f).of(200f)
        assertThat((box.top + box.bottom) / 2f).isWithin(1f).of(420f)
        assertThat(box.bottom - box.top).isGreaterThan(box.right - box.left)
    }

    @Test
    fun thingsAreBroughtToTheFrontAndSentToTheBack() {
        library()
        // The typed note overlaps the handwriting and is above it; send it behind.
        assertThat(call("arrange", """{ "notebook": "Organic Chemistry", "page": 1, "ids": ["$typed"], "to": "back" }""").words())
            .contains("Moved it back")
        val order = FolderView.read(tree).elements(page).map { it.id }
        assertThat(order).containsExactly(typed, handwriting).inOrder()
        assertThat(call("arrange", """{ "notebook": "Organic Chemistry", "page": 1, "ids": ["$typed"], "to": "back" }""").words())
            .contains("nothing moved")
    }

    @Test
    fun aNewNotebookAndPagesAreListedAtOnce() {
        library()
        val made = call("create_notebook", """{ "title": "Revision plan", "paper": "grid", "folder": "semester 2" }""")
        assertThat(made.isError).isFalse()
        call("add_page", """{ "notebook": "Revision plan" }""")
        val listed = call("list_notebooks", "{}").words()
        assertThat(listed).contains("\"Revision plan\": 2 pages, in Semester 2")
        assertThat(call("view_page", """{ "notebook": "Revision plan", "page": 2 }""").isError).isFalse()
    }

    @Test
    fun mistakesComeBackAsErrorsClaudeCanReadAndFix() {
        library()
        assertThat(call("view_page", """{ "notebook": "Physics", "page": 1 }""").words()).contains("There is no notebook called \"Physics\"")
        assertThat(call("view_page", """{ "notebook": "Organic Chemistry", "page": 9 }""").words()).contains("there is no page 9")
        val bad = call("draw", """{ "notebook": "Organic Chemistry", "page": 1, "elements": [ { "type": "star", "x": 1, "y": 1 } ] }""")
        assertThat(bad.isError).isTrue()
        assertThat(bad.words()).contains("Element 1 (star)")
        assertThat(tree.list(listOf(FolderLayout.INBOX))).isEmpty()
    }

    @Test
    fun searchFindsTitlesAndTypedText() {
        library()
        val found = call("search_notes", """{ "query": "double bond" }""").words()
        assertThat(found).contains("\"Organic Chemistry\", page 1: \"Alkenes add across the double bond\"")
    }

    @Test
    fun theProtocolHandshakeListsAndCallsTools() {
        library()
        val server = Server(tools)
        val hello = server.handle(
            """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"test","version":"1"}}}""",
        )!!.jsonObject
        assertThat(hello["result"]!!.jsonObject["protocolVersion"]!!.jsonPrimitive.content).isEqualTo("2025-06-18")
        assertThat(server.handle("""{"jsonrpc":"2.0","method":"notifications/initialized"}""")).isNull()

        val listed = server.handle("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}""")!!.jsonObject
        val names = listed["result"]!!.jsonObject["tools"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content }
        assertThat(names).containsAtLeast("list_notebooks", "view_page", "draw", "erase", "create_notebook")

        val viewed = server.handle(
            """{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"view_page","arguments":{"notebook":"Organic Chemistry","page":1}}}""",
        )!!.jsonObject
        val content = viewed["result"]!!.jsonObject["content"]!!.jsonArray
        assertThat(content.map { it.jsonObject["type"]!!.jsonPrimitive.content }).containsExactly("text", "image").inOrder()
        assertThat(content[1].jsonObject["mimeType"]).isEqualTo(JsonPrimitive("image/png"))

        val unknown = server.handle("""{"jsonrpc":"2.0","id":4,"method":"sampling/createMessage"}""")!!.jsonObject
        assertThat((unknown["error"] as JsonObject)["code"]).isEqualTo(JsonPrimitive(-32601))
    }

    /** Leaves a picture of the page behind, to look at by eye. */
    private fun writeDemo(name: String) {
        val found = notes.page("Organic Chemistry", 1)
        val png = PageRenderer { null }.render(found.page, found.view.elements(found.page.id), 1.5f)
        val out = File("build/outputs/connector").apply { mkdirs() }
        File(out, name).writeBytes(png)
    }
}
