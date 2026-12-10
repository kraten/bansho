package app.bansho.model

import app.bansho.model.folder.ElementRecord
import app.bansho.model.folder.FolderFormat
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

class WebAndTableTest {
    private val page = Ids.next()

    private val card = WebElement(
        id = Ids.next(),
        pageId = page,
        z = 3L,
        kind = WebKind.CARD,
        url = "https://en.wikipedia.org/wiki/Mitochondrion",
        title = "Mitochondrion – Wikipedia",
        description = "A mitochondrion is an organelle found in the cells of most eukaryotes.",
        site = "en.wikipedia.org",
        image = "c".repeat(64),
        width = 320f,
        height = 100f,
        transform = Affine.translation(40f, 60f),
    )

    private val table = TableElement.blank(Ids.next(), page, 4L, rows = 2, columns = 3, fontSize = 14f, color = 0xFF1C2120.toInt(), transform = Affine.translation(10f, 20f))
        .withCell(0, 0, "Organelle").withCell(0, 1, "Job").withCell(1, 0, "Ribosome").withCell(1, 1, "Makes proteins – ✓")

    @Test
    fun webCardsAndTablesKeepEverythingInTheirBytes() {
        val back = WebCodec.decode(WebCodec.encode(card), card.id, page, card.z, card.transform, null)
        assertThat(back).isEqualTo(card)
        val tableBack = TableCodec.decode(TableCodec.encode(table), table.id, page, table.z, table.color, table.transform, null)
        assertThat(tableBack).isEqualTo(table)
        assertThat(tableBack.cell(1, 1)).isEqualTo("Makes proteins – ✓")
    }

    @Test
    fun badBytesAreRefused() {
        val bytes = WebCodec.encode(card)
        assertThrows(MalformedElementException::class.java) { WebCodec.decode(bytes.copyOf(bytes.size - 3), card.id, page, 0L, Affine.IDENTITY, null) }
        assertThrows(MalformedElementException::class.java) { WebCodec.decode(bytes + 0, card.id, page, 0L, Affine.IDENTITY, null) }
        val script = WebCodec.encode(card.copy(url = "javascript:alert(1)"))
        assertThrows(MalformedElementException::class.java) { WebCodec.decode(script, card.id, page, 0L, Affine.IDENTITY, null) }
        val tableBytes = TableCodec.encode(table)
        assertThrows(MalformedElementException::class.java) { TableCodec.decode(tableBytes.copyOf(20), table.id, page, 0L, 0, Affine.IDENTITY, null) }
    }

    @Test
    fun onlyWebAddressesAndPagesAreLinks() {
        assertThat(Links.isValid("https://example.com/notes?x=1")).isTrue()
        assertThat(Links.isValid(Links.toPage(page))).isTrue()
        assertThat(Links.pageOf(Links.toPage(page))).isEqualTo(page)
        for (bad in listOf("javascript:alert(1)", "file:///sdcard/x", "intent://scan", "https://", "https://nohost", "bansho://page/nope", "https://a.com/with space")) {
            assertThat(Links.isValid(bad)).isFalse()
        }
        assertThat(Links.cleanWeb("  example.com/a ")).isEqualTo("https://example.com/a")
        assertThat(Links.cleanWeb("not a link")).isNull()
        assertThat(Links.site("https://www.youtube.com/watch?v=x")).isEqualTo("youtube.com")
    }

    @Test
    fun youTubeAddressesInEveryFormFindTheirVideo() {
        val id = "dQw4w9WgXcQ"
        for (url in listOf(
            "https://www.youtube.com/watch?v=$id",
            "https://youtube.com/watch?feature=share&v=$id&t=42",
            "https://youtu.be/$id?si=abc",
            "https://m.youtube.com/watch?v=$id",
            "https://www.youtube.com/shorts/$id",
            "https://www.youtube.com/live/$id",
            "https://www.youtube.com/embed/$id",
            "youtube.com/watch?v=$id",
        )) {
            assertThat(Links.youTubeId(url)).isEqualTo(id)
        }
        assertThat(Links.youTubeId("https://example.com/watch?v=$id")).isNull()
        assertThat(Links.youTubeId("https://www.youtube.com/@channel")).isNull()
    }

    @Test
    fun tablesGrowAndShrinkAndFindTheirCells() {
        val wider = table.withColumnAdded(0)
        assertThat(wider.columns).isEqualTo(4)
        assertThat(wider.cell(0, 0)).isEqualTo("Organelle")
        assertThat(wider.cell(0, 1)).isEqualTo("")
        assertThat(wider.cell(0, 2)).isEqualTo("Job")
        val longer = wider.withRowAdded(-1)
        assertThat(longer.rows).isEqualTo(3)
        assertThat(longer.cell(1, 0)).isEqualTo("Organelle")
        assertThat(longer.withRowRemoved(0).withColumnRemoved(1)).isEqualTo(table)
        // One row or column is the least a table has.
        val single = TableElement.blank("t", page, 0L, 1, 1, 14f, 0, Affine.IDENTITY)
        assertThat(single.withRowRemoved(0)).isEqualTo(single)
        assertThat(table.cellAt(115f, 5f)).isEqualTo(0 to 1)
        assertThat(table.cellAt(-1f, 5f)).isNull()
    }

    @Test
    fun theFolderFormatHoldsLinksCardsAndTablesInWords() {
        val stroke = StrokeElement(
            Ids.next(), page, 1L, BrushSpec(BrushKind.PEN, 0xFF000000.toInt(), 1.4f),
            StrokePoints(floatArrayOf(0f, 10f), floatArrayOf(0f, 10f), intArrayOf(0, 8)),
            link = Links.toPage(Ids.next()),
        )
        val records = listOf(stroke, card, table.copy(link = "https://example.com")).map { ElementRecord(it.id, page, 9L, it) }
        val json = FolderFormat.encodePage(FolderFormat.PageFile(page, records))
        val text = json.toString(Charsets.UTF_8)
        assertThat(text).contains("\"type\": \"web\"")
        assertThat(text).contains("\"type\": \"table\"")
        assertThat(text).contains("\"link\": \"bansho://page/")
        val back = FolderFormat.decodePage(json).elements.map { it.element }
        assertThat((back[0] as StrokeElement).link).isEqualTo(stroke.link)
        assertThat(back[1]).isEqualTo(card)
        assertThat(back[2]).isEqualTo(table.copy(link = "https://example.com"))
    }
}
