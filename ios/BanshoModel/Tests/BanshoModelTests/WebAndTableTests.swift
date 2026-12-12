import Foundation
import Testing
@testable import BanshoModel

/// The card and table of Android's `WebAndTableTest`.
enum WebAndTableSamples {
    static let page = Ids.next()

    static let card = WebElement(
        id: Ids.next(),
        pageId: page,
        z: 3,
        kind: .card,
        url: "https://en.wikipedia.org/wiki/Mitochondrion",
        title: "Mitochondrion – Wikipedia",
        description: "A mitochondrion is an organelle found in the cells of most eukaryotes.",
        site: "en.wikipedia.org",
        image: String(repeating: "c", count: 64),
        width: 320,
        height: 100,
        transform: .translation(40, 60)
    )

    static let table = TableElement.blank(id: Ids.next(), pageId: page, z: 4, rows: 2, columns: 3, fontSize: 14, color: 0xFF1C_2120, transform: .translation(10, 20))
        .withCell(0, 0, "Organelle").withCell(0, 1, "Job").withCell(1, 0, "Ribosome").withCell(1, 1, "Makes proteins – ✓")
}

/// Android's `WebAndTableTest`: the codecs, links and tables here; the
/// folder format where that is tested.
@Suite("Web cards, links and tables")
struct WebAndTableTests {
    let page = WebAndTableSamples.page
    let card = WebAndTableSamples.card
    let table = WebAndTableSamples.table

    @Test("web cards and tables keep everything in their bytes")
    func bytesKeepEverything() throws {
        let back = try WebCodec.decode(WebCodec.encode(card), id: card.id, pageId: page, z: card.z, transform: card.transform, link: nil)
        #expect(back == card)
        let tableBack = try TableCodec.decode(TableCodec.encode(table), id: table.id, pageId: page, z: table.z, color: table.color, transform: table.transform, link: nil)
        #expect(tableBack == table)
        #expect(tableBack.cell(1, 1) == "Makes proteins – ✓")
    }

    @Test("bad bytes are refused")
    func badBytes() {
        let bytes = WebCodec.encode(card)
        #expect(throws: ElementCodecError.self) { try WebCodec.decode(Array(bytes.dropLast(3)), id: card.id, pageId: page, z: 0, transform: .identity, link: nil) }
        #expect(throws: ElementCodecError.self) { try WebCodec.decode(bytes + [0], id: card.id, pageId: page, z: 0, transform: .identity, link: nil) }
        var scriptCard = card
        scriptCard.url = "javascript:alert(1)"
        #expect(throws: ElementCodecError.self) { try WebCodec.decode(WebCodec.encode(scriptCard), id: card.id, pageId: page, z: 0, transform: .identity, link: nil) }
        let tableBytes = TableCodec.encode(table)
        #expect(throws: ElementCodecError.self) {
            try TableCodec.decode(Array(tableBytes.prefix(20)), id: table.id, pageId: page, z: 0, color: 0, transform: .identity, link: nil)
        }
    }

    @Test("only web addresses and pages are links")
    func links() {
        #expect(Links.isValid("https://example.com/notes?x=1"))
        #expect(Links.isValid(Links.toPage(page)))
        #expect(Links.pageOf(Links.toPage(page)) == page)
        for bad in ["javascript:alert(1)", "file:///sdcard/x", "intent://scan", "https://", "https://nohost", "bansho://page/nope", "https://a.com/with space"] {
            #expect(!Links.isValid(bad), "\(bad)")
        }
        #expect(Links.cleanWeb("  example.com/a ") == "https://example.com/a")
        #expect(Links.cleanWeb("<https://example.com/b>") == "https://example.com/b")
        #expect(Links.cleanWeb("not a link") == nil)
        #expect(Links.site("https://www.youtube.com/watch?v=x") == "youtube.com")
        #expect(Links.isWeb("HTTPS://EXAMPLE.COM"))
        // Kotlin compares one character at a time by its case: a long s is an s.
        #expect(Links.isWeb("http\u{17F}://x.com"))
    }

    @Test("YouTube addresses in every form find their video")
    func youTube() {
        let id = "dQw4w9WgXcQ"
        for url in [
            "https://www.youtube.com/watch?v=\(id)",
            "https://youtube.com/watch?feature=share&v=\(id)&t=42",
            "https://youtu.be/\(id)?si=abc",
            "https://m.youtube.com/watch?v=\(id)",
            "https://www.youtube.com/shorts/\(id)",
            "https://www.youtube.com/live/\(id)",
            "https://www.youtube.com/embed/\(id)",
            "youtube.com/watch?v=\(id)",
        ] {
            #expect(Links.youTubeId(url) == id, "\(url)")
        }
        #expect(Links.youTubeId("https://example.com/watch?v=\(id)") == nil)
        #expect(Links.youTubeId("https://www.youtube.com/@channel") == nil)
    }

    @Test("tables grow and shrink and find their cells")
    func tables() {
        let wider = table.withColumnAdded(0)
        #expect(wider.columns == 4)
        #expect(wider.cell(0, 0) == "Organelle")
        #expect(wider.cell(0, 1) == "")
        #expect(wider.cell(0, 2) == "Job")
        let longer = wider.withRowAdded(-1)
        #expect(longer.rows == 3)
        #expect(longer.cell(1, 0) == "Organelle")
        #expect(longer.withRowRemoved(0).withColumnRemoved(1) == table)
        // One row or column is the least a table has.
        let single = TableElement.blank(id: "t", pageId: page, z: 0, rows: 1, columns: 1, fontSize: 14, color: 0, transform: .identity)
        #expect(single.withRowRemoved(0) == single)
        #expect(table.cellAt(115, 5).map { [$0.row, $0.column] } == [0, 1])
        #expect(table.cellAt(-1, 5) == nil)
        #expect(table.columnLeft(2) == 220)
        #expect(table.rowTop(1) == TableElement.minRowHeight(14))
    }
}
