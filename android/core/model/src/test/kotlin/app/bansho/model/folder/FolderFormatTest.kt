package app.bansho.model.folder

import app.bansho.model.Affine
import app.bansho.model.BrushKind
import app.bansho.model.BrushSpec
import app.bansho.model.Ids
import app.bansho.model.Erasure
import app.bansho.model.ImageElement
import app.bansho.model.InputTool
import app.bansho.model.OrderKey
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
import app.bansho.model.StrokePoints
import app.bansho.model.TextElement
import app.bansho.model.TextFonts
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class FolderFormatTest {
    private val page = Ids.next()
    private val book = Ids.next()
    private val hash = "a".repeat(64)

    private fun stroke(stamp: Long = BIG_STAMP) = ElementRecord(
        id = Ids.next(),
        pageId = page,
        stamp = stamp,
        element = StrokeElement(
            id = "",
            pageId = page,
            z = 7L,
            brush = BrushSpec(BrushKind.PEN, 0xFF1B1C20.toInt(), 1.4f),
            points = StrokePoints(
                x = floatArrayOf(10f, 20.5f, 31f),
                y = floatArrayOf(5f, 6f, 7.25f),
                t = intArrayOf(0, 8, 16),
                pressure = floatArrayOf(0.2f, 0.5f, 0.9f),
                tool = InputTool.STYLUS,
            ),
            transform = Affine.translation(3f, 4f),
            shape = ShapeKind.ARROW,
        ),
    ).let { it.copy(element = (it.element as StrokeElement).copy(id = it.id)) }

    @Test
    fun everyKindOfElementComesBackAsItWent() {
        val text = Ids.next()
        val sticker = Ids.next()
        val image = Ids.next()
        val gone = Ids.next()
        val elements = listOf(
            stroke(),
            ElementRecord(text, page, 2L, TextElement(text, page, 3L, "Mitochondria\nis the powerhouse", 200f, 40f, 16f, 0xFF2F6FED.toInt(), font = "lora")),
            ElementRecord(sticker, page, 3L, StickerElement(sticker, page, 4L, "arrows/curly", 80f, 40f, tint = 0xFFD03A2F.toInt())),
            ElementRecord(
                image,
                page,
                4L,
                ImageElement(
                    image, page, 5L, hash, 120f, 90f, Affine.scale(2f, 2f),
                    erased = listOf(Erasure(floatArrayOf(10f, 12f, 40f, 15.5f), 6f), Erasure(floatArrayOf(80f, 70f), 3f)),
                ),
            ),
            ElementRecord(gone, page, 5L, null),
        )
        val back = FolderFormat.decodePage(FolderFormat.encodePage(FolderFormat.PageFile(page, elements)))

        assertThat(back.pageId).isEqualTo(page)
        assertThat(back.elements).hasSize(5)
        val strokeBack = back.elements[0].element as StrokeElement
        val strokeOut = elements[0].element as StrokeElement
        // Samples pass through the stroke format, which keeps them to its own precision.
        assertThat(strokeBack.points).isEqualTo(StrokeCodec.decode(StrokeCodec.encode(strokeOut.points)))
        assertThat(strokeBack.copy(points = strokeOut.points)).isEqualTo(strokeOut)
        assertThat(back.elements[0].stamp).isEqualTo(BIG_STAMP)
        assertThat(back.elements.drop(1)).isEqualTo(elements.drop(1))
        assertThat(back.elements[4].deleted).isTrue()
    }

    @Test
    fun stampsAreWrittenAsTextSoNoReaderRoundsThem() {
        val bytes = FolderFormat.encodePage(FolderFormat.PageFile(page, listOf(stroke())))
        assertThat(bytes.toString(Charsets.UTF_8)).contains("\"stamp\": \"$BIG_STAMP\"")
    }

    @Test
    fun aNotebookAndItsPagesComeBackAsTheyWent() {
        val folder = Ids.next()
        val notebook = NotebookRecord(
            id = book,
            title = "Organic Chemistry",
            folderId = folder,
            cover = 3,
            paper = Paper(PaperTemplate.CORNELL, PaperTone.IVORY),
            pageSize = PageSize.A4,
            favorite = true,
            createdAt = 1_700_000_000_000L,
            contentAt = 1_700_000_500_000L,
            trashedAt = null,
            stamp = BIG_STAMP,
        )
        val pages = listOf(
            PageRecord(Page(page, book, OrderKey.FIRST, PageSize.A4, Paper.DEFAULT, null), 11L),
            PageRecord(Page(Ids.next(), book, OrderKey.after(OrderKey.FIRST), PageSize.LETTER, Paper.DEFAULT, PdfRef(hash, 2)), 12L),
            PageRecord(Page(Ids.next(), book, "zz", PageSize.A4, Paper.DEFAULT, null), 13L, deleted = true),
        )
        val back = FolderFormat.decodeNotebook(FolderFormat.encodeNotebook(FolderFormat.NotebookFile(notebook, pages)))
        assertThat(back.notebook).isEqualTo(notebook)
        assertThat(back.pages).isEqualTo(pages)
    }

    @Test
    fun foldersAndChangesComeBackAsTheyWent() {
        val folders = listOf(
            FolderRecord(Ids.next(), "Semester 2", null, 4, 1L, 21L),
            FolderRecord(Ids.next(), "Labs", Ids.next(), -1, 2L, 22L, deleted = true),
        )
        assertThat(FolderFormat.decodeLibrary(FolderFormat.encodeLibrary(folders))).isEqualTo(folders)

        val changes = FolderFormat.Changes(author = "Claude", folders = folders, elements = listOf(stroke(30L)))
        val back = FolderFormat.decodeChanges(FolderFormat.encodeChanges(changes))
        assertThat(back.author).isEqualTo("Claude")
        assertThat(back.folders).isEqualTo(folders)
        assertThat(back.elements.single().id).isEqualTo(changes.elements.single().id)
        assertThat(back.latestStamp).isEqualTo(30L)
    }

    @Test
    fun oneBadRecordIsSkippedAndTheRestKept() {
        val good = Ids.next()
        val json = """
            { "format": "bansho", "kind": "page", "version": 1, "page": "$page",
              "elements": [
                { "id": "not-an-id", "stamp": "5", "type": "text", "text": "x", "width": 10, "fontSize": 12 },
                { "id": "${Ids.next()}", "stamp": "6", "type": "hologram" },
                { "id": "${Ids.next()}", "stamp": "7", "type": "stroke", "brush": "pen", "color": "#FF000000", "size": 1, "samples": "%%%" },
                { "id": "${Ids.next()}", "stamp": "8", "type": "text", "text": "x", "width": 10, "fontSize": 12, "transform": [0,0,0,0,0,0] },
                { "id": "$good", "stamp": "9", "type": "text", "text": "kept", "width": 10, "fontSize": 12, "color": "#00FF0000" }
              ] }
        """.trimIndent()
        val back = FolderFormat.decodePage(json.toByteArray())
        val kept = back.elements.single()
        assertThat(kept.id).isEqualTo(good)
        // A colour with no opacity would draw nothing; the letters are made black.
        val words = kept.element as TextElement
        assertThat(words.color).isEqualTo(0xFF000000.toInt())
        // Written with no font, the words are in the plain sans.
        assertThat(words.font).isEqualTo(TextFonts.DEFAULT)
    }

    @Test
    fun aFontThisAppDoesNotCarryIsReadAsThePlainSans() {
        val id = Ids.next()
        val json = """
            { "format": "bansho", "kind": "page", "version": 1, "page": "$page", "elements": [
                { "id": "$id", "stamp": "9", "type": "text", "text": "kept", "width": 10, "fontSize": 12, "font": "comic-sans-ultra" }
              ] }
        """.trimIndent()
        val back = FolderFormat.decodePage(json.toByteArray())
        assertThat((back.elements.single().element as TextElement).font).isEqualTo(TextFonts.DEFAULT)
    }

    @Test
    fun theWrongKindOrANewerVersionIsRefused() {
        val library = FolderFormat.encodeLibrary(emptyList())
        assertThrows(MalformedFolderFileException::class.java) { FolderFormat.decodePage(library) }
        val newer = """{ "format": "bansho", "kind": "library", "version": 99, "folders": [] }"""
        assertThrows(MalformedFolderFileException::class.java) { FolderFormat.decodeLibrary(newer.toByteArray()) }
        assertThrows(MalformedFolderFileException::class.java) { FolderFormat.decodeLibrary("not json".toByteArray()) }
    }

    @Test
    fun coloursAreReadWithOrWithoutAlpha() {
        assertThat(FolderFormat.parseColour("#2F6FED")).isEqualTo(0xFF2F6FED.toInt())
        assertThat(FolderFormat.parseColour("#802F6FED")).isEqualTo(0x802F6FED.toInt())
        assertThat(FolderFormat.parseColour("blue")).isNull()
        assertThat(FolderFormat.colour(0xFF2F6FED.toInt())).isEqualTo("#FF2F6FED")
    }

    private companion object {
        /** Larger than a JavaScript number holds exactly. */
        const val BIG_STAMP = 113_246_811_234_567_891L
    }
}
