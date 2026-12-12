import Foundation
import Testing
@testable import BanshoModel

/// Files Android's model wrote, kept beside the tests (see `KotlinGolden/Golden1.kt.txt`
/// for the program that wrote them).
enum KotlinGolden {
    static func data(_ name: String) throws -> Data {
        let url = URL(fileURLWithPath: #filePath).deletingLastPathComponent().appendingPathComponent("KotlinGolden/\(name)")
        return try Data(contentsOf: url)
    }
}

/// Android's `FolderFormatTest`, case for case, and the bytes of Android's own files.
@Suite("Folder format")
struct FolderFormatTests {
    let page = Ids.next()
    let book = Ids.next()
    let hash = String(repeating: "a", count: 64)
    /// Larger than a JavaScript number holds exactly.
    static let bigStamp: Int64 = 113_246_811_234_567_891

    private func stroke(_ stamp: Int64 = bigStamp) -> ElementRecord {
        let id = Ids.next()
        return ElementRecord(id: id, pageId: page, stamp: stamp, element: .stroke(StrokeElement(
            id: id,
            pageId: page,
            z: 7,
            brush: BrushSpec(kind: .pen, colorArgb: 0xFF1B_1C20, size: 1.4),
            points: StrokePoints(x: [10, 20.5, 31], y: [5, 6, 7.25], t: [0, 8, 16], pressure: [0.2, 0.5, 0.9], tool: .stylus),
            transform: .translation(3, 4),
            shape: .arrow
        )))
    }

    @Test("every kind of element comes back as it went")
    func everyKind() throws {
        let text = Ids.next()
        let sticker = Ids.next()
        let image = Ids.next()
        let gone = Ids.next()
        let elements = [
            stroke(),
            ElementRecord(id: text, pageId: page, stamp: 2, element: .text(TextElement(
                id: text, pageId: page, z: 3, text: "Mitochondria\nis the powerhouse", width: 200, height: 40, fontSize: 16, color: 0xFF2F_6FED, font: "lora"
            ))),
            ElementRecord(id: sticker, pageId: page, stamp: 3, element: .sticker(StickerElement(
                id: sticker, pageId: page, z: 4, sticker: "arrows/curly", width: 80, height: 40, tint: 0xFFD0_3A2F
            ))),
            ElementRecord(id: image, pageId: page, stamp: 4, element: .image(ImageElement(
                id: image, pageId: page, z: 5, blob: hash, width: 120, height: 90, transform: .scale(2, 2),
                erased: [Erasure(points: [10, 12, 40, 15.5], radius: 6), Erasure(points: [80, 70], radius: 3)]
            ))),
            ElementRecord(id: gone, pageId: page, stamp: 5, element: nil),
        ]
        let back = try FolderFormat.decodePage(FolderFormat.encodePage(FolderFormat.PageFile(pageId: page, elements: elements)))
        #expect(back.pageId == page)
        #expect(back.elements.count == 5)
        guard case let .stroke(strokeBack)? = back.elements[0].element, case let .stroke(strokeOut)? = elements[0].element else {
            Issue.record("not a stroke")
            return
        }
        // Samples pass through the stroke format, which keeps them to its own precision.
        #expect(strokeBack.points == (try StrokeCodec.decode(StrokeCodec.encode(strokeOut.points))))
        var same = strokeBack
        same.points = strokeOut.points
        #expect(same == strokeOut)
        #expect(back.elements[0].stamp == Self.bigStamp)
        #expect(Array(back.elements.dropFirst()) == Array(elements.dropFirst()))
        #expect(back.elements[4].deleted)
    }

    @Test("stamps are written as text so no reader rounds them")
    func stampsAsText() throws {
        let bytes = try FolderFormat.encodePage(FolderFormat.PageFile(pageId: page, elements: [stroke()]))
        #expect(String(decoding: bytes, as: UTF8.self).contains("\"stamp\": \"\(Self.bigStamp)\""))
    }

    @Test("a notebook and its pages come back as they went")
    func notebookRoundTrip() throws {
        let folder = Ids.next()
        let notebook = NotebookRecord(
            id: book, title: "Organic Chemistry", folderId: folder, cover: 3, paper: Paper(template: .cornell, tone: .ivory),
            pageSize: .a4, favorite: true, createdAt: 1_700_000_000_000, contentAt: 1_700_000_500_000, trashedAt: nil, stamp: Self.bigStamp
        )
        let pages = [
            PageRecord(page: Page(id: page, notebookId: book, orderKey: OrderKey.first, size: .a4, paper: .default, pdf: nil), stamp: 11),
            PageRecord(page: Page(id: Ids.next(), notebookId: book, orderKey: try OrderKey.after(OrderKey.first), size: .letter, paper: .default, pdf: PdfRef(blobHash: hash, pageIndex: 2)), stamp: 12),
            PageRecord(page: Page(id: Ids.next(), notebookId: book, orderKey: "zz", size: .a4, paper: .default, pdf: nil), stamp: 13, deleted: true),
        ]
        let back = try FolderFormat.decodeNotebook(FolderFormat.encodeNotebook(FolderFormat.NotebookFile(notebook: notebook, pages: pages)))
        #expect(back.notebook == notebook)
        #expect(back.pages == pages)
    }

    @Test("folders and changes come back as they went")
    func foldersAndChanges() throws {
        let folders = [
            FolderRecord(id: Ids.next(), name: "Semester 2", parentId: nil, colour: 4, createdAt: 1, stamp: 21),
            FolderRecord(id: Ids.next(), name: "Labs", parentId: Ids.next(), colour: -1, createdAt: 2, stamp: 22, deleted: true),
        ]
        #expect(try FolderFormat.decodeLibrary(FolderFormat.encodeLibrary(folders)) == folders)
        let changes = FolderFormat.Changes(author: "Claude", folders: folders, elements: [stroke(30)])
        let back = try FolderFormat.decodeChanges(FolderFormat.encodeChanges(changes))
        #expect(back.author == "Claude")
        #expect(back.folders == folders)
        #expect(back.elements.map(\.id) == changes.elements.map(\.id))
        #expect(back.latestStamp == 30)
    }

    @Test("one bad record is skipped and the rest kept")
    func badRecordSkipped() throws {
        let good = Ids.next()
        let json = """
            { "format": "bansho", "kind": "page", "version": 1, "page": "\(page)",
              "elements": [
                { "id": "not-an-id", "stamp": "5", "type": "text", "text": "x", "width": 10, "fontSize": 12 },
                { "id": "\(Ids.next())", "stamp": "6", "type": "hologram" },
                { "id": "\(Ids.next())", "stamp": "7", "type": "stroke", "brush": "pen", "color": "#FF000000", "size": 1, "samples": "%%%" },
                { "id": "\(Ids.next())", "stamp": "8", "type": "text", "text": "x", "width": 10, "fontSize": 12, "transform": [0,0,0,0,0,0] },
                { "id": "\(good)", "stamp": "9", "type": "text", "text": "kept", "width": 10, "fontSize": 12, "color": "#00FF0000" }
              ] }
            """
        let back = try FolderFormat.decodePage(Data(json.utf8))
        #expect(back.elements.count == 1)
        let kept = try #require(back.elements.first)
        #expect(kept.id == good)
        guard case let .text(words)? = kept.element else {
            Issue.record("not words")
            return
        }
        // A colour with no opacity would draw nothing; the letters are made black.
        #expect(words.color == 0xFF00_0000)
        // Written with no font, the words are in the plain sans.
        #expect(words.font == TextFonts.defaultId)
    }

    @Test("a font this app does not carry is read as the plain sans")
    func unknownFont() throws {
        let id = Ids.next()
        let json = """
            { "format": "bansho", "kind": "page", "version": 1, "page": "\(page)", "elements": [
                { "id": "\(id)", "stamp": "9", "type": "text", "text": "kept", "width": 10, "fontSize": 12, "font": "comic-sans-ultra" }
              ] }
            """
        let back = try FolderFormat.decodePage(Data(json.utf8))
        guard case let .text(words)? = back.elements.first?.element else {
            Issue.record("not words")
            return
        }
        #expect(words.font == TextFonts.defaultId)
    }

    @Test("the wrong kind or a newer version is refused")
    func refused() {
        let library = FolderFormat.encodeLibrary([])
        #expect(throws: FolderFormatError.self) { try FolderFormat.decodePage(library) }
        let newer = #"{ "format": "bansho", "kind": "library", "version": 99, "folders": [] }"#
        #expect(throws: FolderFormatError.newerVersion(99)) { try FolderFormat.decodeLibrary(Data(newer.utf8)) }
        #expect(throws: FolderFormatError.self) { try FolderFormat.decodeLibrary(Data("not json".utf8)) }
    }

    @Test("colours are read with or without alpha")
    func colours() {
        #expect(FolderFormat.parseColour("#2F6FED") == 0xFF2F_6FED)
        #expect(FolderFormat.parseColour("#802F6FED") == 0x802F_6FED)
        #expect(FolderFormat.parseColour("blue") == nil)
        #expect(FolderFormat.colour(0xFF2F_6FED) == "#FF2F6FED")
    }

    @Test("base64 is read as Java reads it: padding optional, nothing else")
    func base64() {
        #expect(FolderFormat.javaBase64("AQABAAAA") == [1, 0, 1, 0, 0, 0])
        #expect(FolderFormat.javaBase64("AQE") == [1, 1])
        #expect(FolderFormat.javaBase64("AQE=") == [1, 1])
        #expect(FolderFormat.javaBase64("AQ==") == [1])
        #expect(FolderFormat.javaBase64("AQ") == [1])
        #expect(FolderFormat.javaBase64("AQ=") == nil)
        #expect(FolderFormat.javaBase64("A") == nil)
        #expect(FolderFormat.javaBase64("=") == nil)
        #expect(FolderFormat.javaBase64("AQ==AQ") == nil)
        #expect(FolderFormat.javaBase64("AQ E") == nil)
    }
}

/// The folder format against files Android wrote: the same records give the
/// same bytes, and odd files are read the way Android reads them.
@Suite("Folder format, byte for byte with Android")
struct FolderFormatGoldenTests {
    static let p = "0190a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a5b"
    static let b = "0190a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a5c"
    static let f = "0190a1b2-c3d4-7e5f-8a9b-0c1d2e3f4a5d"
    static let hash = String(repeating: "0123456789abcdef", count: 4)

    static func id(_ n: Int) -> String { "0190a1b2-c3d4-7e5f-8a9b-" + String(format: "%012x", n) }

    /// The records `Golden1.kt` wrote, made again here.
    static func pageRecords() -> [ElementRecord] {
        let p = Self.p
        let stroke = StrokeElement(
            id: id(1), pageId: p, z: 7, brush: BrushSpec(kind: .pen, colorArgb: 0xFF1B_1C20, size: 1.4),
            points: StrokePoints(x: [10, 20.5, 31], y: [5, 6, 7.25], t: [0, 8, 16], pressure: [0.2, 0.5, 0.9], tool: .stylus),
            transform: Affine.rotation(0.3, pivotX: 10, pivotY: 10).then(.translation(3, 4)), shape: .arrow, link: Links.toPage(p)
        )
        let text = TextElement(
            id: id(2), pageId: p, z: 8, text: "Mitochondria \"quoted\"\n\ttab\u{1} é 漢字 🙂 \\ /", width: 200.25, height: 40, fontSize: 16,
            color: 0xFF2F_6FED, transform: .scale(1.5, 1.5, pivotX: 3, pivotY: 4), link: "https://example.com/a?b=c", font: "lora",
            look: TextLook(bold: true, italic: true, underline: true, strike: true, align: .center), autoWidth: true
        )
        let sticker = StickerElement(id: id(3), pageId: p, z: 9, sticker: "arrows/curly", width: 80, height: 40.125, transform: .translation(1e-5, 1e7), tint: 0xFFD0_3A2F)
        let image = ImageElement(
            id: id(4), pageId: p, z: 10, blob: hash, width: 120, height: 90, transform: .scale(2, 2),
            erased: [Erasure(points: [10, 12, 40, 15.5], radius: 6), Erasure(points: [80, 70], radius: 3)]
        )
        let web = WebElement(id: id(5), pageId: p, z: 11, kind: .video, url: "https://youtu.be/dQw4w9WgXcQ", title: "A title", description: "", site: "youtu.be", image: hash, width: 320, height: 180)
        var table = TableElement.blank(id: id(6), pageId: p, z: 12, rows: 2, columns: 2, fontSize: 14, color: 0xFF1C_2120, transform: .identity)
            .withCell(0, 0, "a").withCell(1, 1, "ü")
        table.header = false
        let box = VectorElement(
            id: id(7), pageId: p, z: 13, kind: .diamond,
            style: VectorStyle(strokeColor: 0xFF1E_1E1E, fillColor: 0x80A5_D8FF, fillStyle: .crossHatch, strokeWidth: 4, strokeStyle: .dashed, roughness: 2, roundEdges: true, opacity: 60),
            seed: -123_456, width: 120, height: 80, transform: .rotation(0)
        )
        let line = VectorElement(
            id: id(8), pageId: p, z: 14, kind: .line, style: VectorStyle(strokeColor: 0xFF1E_1E1E, strokeWidth: 0.7, roughness: 0), seed: 7,
            points: [0, 0, 50.5, -30, 100, Float(bitPattern: 0x0080_0000)], lineType: .elbow, startHead: .dot, endHead: .bar
        )
        let elements: [PageElement] = [.stroke(stroke), .text(text), .sticker(sticker), .image(image), .web(web), .table(table), .vector(box), .vector(line)]
        return elements.enumerated().map { i, e in ElementRecord(id: e.id, pageId: p, stamp: 100 + Int64(i), element: e, origin: i % 2 == 0 ? id(99) : "") }
            + [ElementRecord(id: id(9), pageId: p, stamp: 113_246_811_234_567_891, element: nil, origin: id(98))]
    }

    static let notebook = NotebookRecord(
        id: b, title: "Organic Chemistry ✓", folderId: f, cover: 3, paper: Paper(template: .cornell, tone: .ivory),
        pageSize: PageSize(width: 595.28, height: 841.89), favorite: true, createdAt: 1_700_000_000_000, contentAt: 1_700_000_500_000, trashedAt: nil, stamp: 42
    )

    static let pages = [
        PageRecord(page: Page(id: p, notebookId: b, orderKey: OrderKey.first, size: .a4, paper: .default, pdf: nil), stamp: 11),
        PageRecord(page: Page(id: id(20), notebookId: b, orderKey: "V000V", size: .letter, paper: Paper(template: .dots, tone: .night), pdf: PdfRef(blobHash: hash, pageIndex: 2)), stamp: 12, deleted: true, origin: id(97)),
    ]

    static let folders = [
        FolderRecord(id: f, name: "Semester 2", parentId: nil, colour: 4, createdAt: 1, stamp: 21),
        FolderRecord(id: id(21), name: "Labs", parentId: f, colour: -1, createdAt: 2, stamp: 22, deleted: true),
    ]

    static var changes: FolderFormat.Changes {
        var trashed = notebook
        trashed.trashedAt = 5
        return FolderFormat.Changes(
            author: "Claude", folders: folders, notebooks: [trashed], pages: pages, elements: Array(pageRecords().prefix(2)),
            settings: [SettingRecord(key: "pen.colour", value: "#FF000000", stamp: 5, origin: id(96)), SettingRecord(key: "theme", value: nil, stamp: 6)],
            device: id(95)
        )
    }

    private func same(_ mine: Data, _ golden: String) throws {
        let theirs = try KotlinGolden.data(golden)
        #expect(String(decoding: mine, as: UTF8.self) == String(decoding: theirs, as: UTF8.self), "\(golden)")
        #expect(mine == theirs, "\(golden)")
    }

    @Test("a page of every kind is written as Android writes it")
    func page() throws {
        try same(FolderFormat.encodePage(FolderFormat.PageFile(pageId: Self.p, elements: Self.pageRecords())), "page.json")
    }

    @Test("a notebook, a library and changes are written as Android writes them")
    func others() throws {
        try same(FolderFormat.encodeNotebook(FolderFormat.NotebookFile(notebook: Self.notebook, pages: Self.pages)), "notebook.json")
        try same(FolderFormat.encodeLibrary(Self.folders), "library.json")
        try same(FolderFormat.encodeLibrary([]), "library-empty.json")
        try same(FolderFormat.encodeChanges(Self.changes), "changes.json")
        try same(FolderFormat.encodeChanges(Self.changes, compact: true), "changes-compact.json")
    }

    @Test("Android's files read back to the records that wrote them")
    func readsAndroid() throws {
        let page = try FolderFormat.decodePage(KotlinGolden.data("page.json"))
        let expected = Self.pageRecords()
        #expect(page.elements.count == expected.count)
        for (read, wrote) in zip(page.elements, expected) {
            if case let .stroke(stroke)? = wrote.element, case let .stroke(back)? = read.element {
                var same = back
                same.points = stroke.points
                #expect(same == stroke)
            } else {
                #expect(read == wrote)
            }
        }
        #expect(try FolderFormat.decodeNotebook(KotlinGolden.data("notebook.json")) == FolderFormat.NotebookFile(notebook: Self.notebook, pages: Self.pages))
        #expect(try FolderFormat.decodeLibrary(KotlinGolden.data("library.json")) == Self.folders)
        let changes = try FolderFormat.decodeChanges(KotlinGolden.data("changes-compact.json"))
        #expect(changes.settings == Self.changes.settings)
        #expect(changes.device == Self.changes.device)
        #expect(changes.notebooks == Self.changes.notebooks)
    }

    @Test("odd files from outside writers are read as Android reads them")
    func oddFiles() throws {
        try same(FolderFormat.encodePage(FolderFormat.decodePage(KotlinGolden.data("odd-page.json"))), "odd-page-read.json")
        try same(FolderFormat.encodeNotebook(FolderFormat.decodeNotebook(KotlinGolden.data("odd-notebook2.json"))), "odd-notebook-read.json")
        try same(FolderFormat.encodeChanges(FolderFormat.decodeChanges(KotlinGolden.data("odd-changes.json"))), "odd-changes-read.json")
        // A notebook whose folder is not an id is not read, and a notebook file without one is refused.
        #expect(throws: FolderFormatError.self) { try FolderFormat.decodeNotebook(KotlinGolden.data("odd-notebook.json")) }
    }

    @Test("JSON is read as kotlinx reads it")
    func jsonGrammar() throws {
        func reads(_ text: String) -> Bool { (try? JsonReader.parse(text)) != nil }
        for good in [#"{"a": foo}"#, #"{"a": 'x'}"#, #"{"a": 1, "a": 2}"#, "{\"a\": \"x\ty\"}", #"{"a": "é\/"}"#, " {\"a\": 1} \n", #"{"a": -}"#, #"{"a":1/2}"#, "123", "null", "[1 , 2 ]", #"{"ab":1}"#, "{\"a\": 1\u{a0}}"] {
            #expect(reads(good), "\(good)")
        }
        for bad in [#"{"a": foo bar}"#, "\u{FEFF}{\"a\": 1}", #"{"a": 1,}"#, "[1,]", "[,1]", "{a: 1}", #"{"a": "\x"}"#, #"{"a": 1} x"#, #"{"a" 1}"#, #"{"a": [1 2]}"#, #"{"a":}"#, #"{"a": "unterminated}"#, "", #"{"a": 1}}"#, "{\"a\":\u{1}}", "{\"a\":1\u{1}}", "[1]2]", #"{"a":[1]2]}"#, "[1]]", "[1,,2]", "{,}", "{]", "[}", #"{"a"::1}"#, #"{"a":"\u00G0"}"#, #"{"a":"\u00e"}"#, "{\"a\": 1\u{b}}"] {
            #expect(!reads(bad), "\(bad)")
        }
        let duplicate = try JsonReader.parse(#"{"a": 1, "a": 2}"#)
        #expect(duplicate.object?["a"] == .literal("2"))
        // Deep nesting is read up to a limit; past it, refused rather than risk the stack.
        func nested(_ depth: Int) -> String { String(repeating: "[", count: depth) + String(repeating: "]", count: depth) }
        #expect(reads(nested(JsonReader.maxDepth)))
        #expect(!reads(nested(JsonReader.maxDepth + 1)))
        #expect(!reads(nested(100_000)))
    }

    @Test("numbers in JSON are read as kotlinx reads them")
    func jsonNumbers() {
        func long(_ text: String) -> Int64? { KotlinxNumbers.long(text) }
        #expect(long("1e3") == 1000)
        #expect(long("1.0") == nil)
        #expect(long("-0") == 0)
        #expect(long("+5") == nil)
        #expect(long("01") == 1)
        #expect(long("9223372036854775808") == nil)
        #expect(long("9223372036854775807") == .max)
        #expect(long("-9223372036854775808") == .min)
        #expect(long("100e-2") == 1)
        #expect(long("150e-2") == nil)
        #expect(long("12 ") == 12)
        #expect(long(" 12") == 12)
        #expect(long("\"12\"") == 12)
        #expect(long("1e") == 1)
        #expect(long("1e-") == 1)
        #expect(long("-e5") == 0)
        #expect(long("-") == nil)
        #expect(long("e5") == nil)
        #expect(long("--1") == nil)
        #expect(long("1-") == nil)
        #expect(long("1e5e") == nil)
        #expect(long("1e30") == nil)
        #expect(long("12a") == nil)
        #expect(long("99999999999999999999") == nil)
        #expect(JsonValue.literal("TRUE").boolValue == true)
        #expect(JsonValue.string("false").boolValue == false)
        #expect(JsonValue.literal("yes").boolValue == nil)
        #expect(JsonValue.string("2147483648").intValue == nil)
        #expect(JsonValue.literal("-2147483648").intValue == -2_147_483_648)
    }

    @Test("JSON is written as kotlinx writes it")
    func jsonWriting() {
        var object = JsonObject()
        object["s"] = .string("q\"\\/\u{1}\u{1f}\u{7f}\u{80}é🙂\n\t\u{8}\u{c}\r")
        object["f"] = .number(Float(595))
        object["e"] = .array([])
        object["o"] = .object(JsonObject())
        object["n"] = .null
        var inner = JsonObject()
        inner["k"] = .bool(true)
        object["arr"] = .array([.number(1), .array([.number(Float(2))]), .object(inner)])
        object["l"] = .number(Int64(113_246_811_234_567_891))
        object["neg"] = .number(Float(-0.0))
        object["big"] = .number(Float(1e20))
        let pretty = """
            {
                "s": "q\\"\\\\/\\u0001\\u001f\u{7f}\u{80}é🙂\\n\\t\\b\\f\\r",
                "f": 595.0,
                "e": [],
                "o": {},
                "n": null,
                "arr": [
                    1,
                    [
                        2.0
                    ],
                    {
                        "k": true
                    }
                ],
                "l": 113246811234567891,
                "neg": -0.0,
                "big": 1.0E20
            }
            """
        #expect(JsonWriter.text(.object(object), pretty: true) == pretty)
        let compact = #"{"s":"q\"\\/\u0001\u001f"# + "\u{7f}\u{80}é🙂" + #"\n\t\b\f\r","f":595.0,"e":[],"o":{},"n":null,"arr":[1,[2.0],{"k":true}],"l":113246811234567891,"neg":-0.0,"big":1.0E20}"#
        #expect(JsonWriter.text(.object(object), pretty: false) == compact)
    }
}

/// The folder parts of Android's `VectorTest` and `WebAndTableTest`.
@Suite("Folder format: shapes, cards, tables and links")
struct FolderFormatElementTests {
    @Test("the folder format holds shapes in words")
    func shapes() throws {
        let page = VectorSamples.page
        let box = VectorSamples.box
        let line = VectorSamples.arrow(100, .elbow)
        let records = [ElementRecord(id: box.id, pageId: page, stamp: 3, element: .vector(box)), ElementRecord(id: line.id, pageId: page, stamp: 4, element: .vector(line))]
        let json = try FolderFormat.encodePage(FolderFormat.PageFile(pageId: page, elements: records))
        let text = String(decoding: json, as: UTF8.self)
        #expect(text.contains("\"type\": \"shape\""))
        #expect(text.contains("\"fillStyle\": \"cross-hatch\""))
        #expect(text.contains("\"lineType\": \"elbow\""))
        let back = try FolderFormat.decodePage(json).elements.map(\.element)
        #expect(back[0] == .vector(box))
        #expect(back[1] == .vector(line))
    }

    @Test("the folder format holds links, cards and tables in words")
    func linksCardsTables() throws {
        let page = WebAndTableSamples.page
        let stroke = StrokeElement(
            id: Ids.next(), pageId: page, z: 1, brush: BrushSpec(kind: .pen, colorArgb: 0xFF00_0000, size: 1.4),
            points: StrokePoints(x: [0, 10], y: [0, 10], t: [0, 8]), link: Links.toPage(Ids.next())
        )
        var linkedTable = WebAndTableSamples.table
        linkedTable.link = "https://example.com"
        let elements: [PageElement] = [.stroke(stroke), .web(WebAndTableSamples.card), .table(linkedTable)]
        let records = elements.map { ElementRecord(id: $0.id, pageId: page, stamp: 9, element: $0) }
        let json = try FolderFormat.encodePage(FolderFormat.PageFile(pageId: page, elements: records))
        let text = String(decoding: json, as: UTF8.self)
        #expect(text.contains("\"type\": \"web\""))
        #expect(text.contains("\"type\": \"table\""))
        #expect(text.contains("\"link\": \"bansho://page/"))
        let back = try FolderFormat.decodePage(json).elements.map(\.element)
        #expect(back[0]?.link == stroke.link)
        #expect(back[1] == .web(WebAndTableSamples.card))
        #expect(back[2] == .table(linkedTable))
    }
}

/// Android's `FolderLayoutTest`, case for case.
@Suite("Folder layout")
struct FolderLayoutTests {
    @Test("titles become safe directory names")
    func safeNames() {
        #expect(FolderLayout.notebookDirName("Organic Chemistry", taken: []) == "Organic Chemistry.bansho")
        #expect(FolderLayout.notebookDirName("  a/b: c?  ", taken: []) == "a b c.bansho")
        #expect(FolderLayout.notebookDirName("...", taken: []) == "Untitled.bansho")
        #expect(FolderLayout.notebookDirName(String(repeating: "x", count: 300), taken: []).count == 80 + ".bansho".count)
    }

    @Test("a taken name gets a number whatever its case")
    func takenNames() {
        let taken = ["biology.bansho", "Biology (2).bansho"]
        #expect(FolderLayout.notebookDirName("Biology", taken: taken) == "Biology (3).bansho")
        #expect(FolderLayout.dirFitsTitle("Biology (3).bansho", "Biology"))
        #expect(!FolderLayout.dirFitsTitle("Biology.bansho", "Physics"))
        #expect(!FolderLayout.dirFitsTitle("Biology ().bansho", "Biology"))
        #expect(FolderLayout.dirFitsTitle("Biology.bansho", "Biology"))
    }

    @Test("stored files are named by hash")
    func hashes() {
        let hash = String(repeating: "0123456789abcdef", count: 4)
        #expect(FolderLayout.fileName(hash, mime: "application/pdf") == "\(hash).pdf")
        #expect(FolderLayout.fileName(hash, mime: "IMAGE/HEIF") == "\(hash).heic")
        #expect(FolderLayout.fileName(hash, mime: nil) == hash)
        #expect(FolderLayout.hashOfFileName("\(hash).pdf") == hash)
        #expect(FolderLayout.hashOfFileName("notes.pdf") == nil)
    }

    @Test("change files sort in the order they were made")
    func changeNames() {
        let early = FolderLayout.changesFileName(9, "aaaa")
        let late = FolderLayout.changesFileName(10, "0000")
        #expect(early.kCompare(late) < 0)
        #expect(early == "00000000000000000009-aaaa.json")
    }

    @Test("only plain names are steps of a path")
    func safeSteps() {
        #expect(FolderLayout.isSafeName("Biology.bansho"))
        for bad in ["", ".", "..", "a/b", "a\\b", "a\u{0}b"] { #expect(!FolderLayout.isSafeName(bad), "\(bad)") }
    }
}

/// Android's `FolderViewTest`, case for case, on a real directory.
@Suite("Folder view")
struct FolderViewTests {
    let root: URL
    let tree: FileTree
    let book = Ids.next()
    let page = Ids.next()

    init() throws {
        root = FileManager.default.temporaryDirectory.appendingPathComponent("folder-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        tree = FileTree(root: root)
    }

    private func notebook(_ title: String, _ stamp: Int64) -> NotebookRecord {
        NotebookRecord(id: book, title: title, folderId: nil, cover: 0, paper: .default, pageSize: .a4, favorite: false, createdAt: 1, contentAt: 2, trashedAt: nil, stamp: stamp)
    }

    private func text(_ id: String, _ words: String, _ stamp: Int64, z: Int64 = 1) -> ElementRecord {
        ElementRecord(id: id, pageId: page, stamp: stamp, element: .text(TextElement(id: id, pageId: page, z: z, text: words, width: 100, height: 20, fontSize: 16, color: 0xFF00_0000)))
    }

    private func writeMirror(_ dir: String, title: String = "Biology", stamp: Int64 = 10, elements: [ElementRecord]) throws {
        let pages = [PageRecord(page: Page(id: page, notebookId: book, orderKey: OrderKey.first, size: .a4, paper: .default, pdf: nil), stamp: stamp)]
        try tree.write(FolderLayout.notebookPath(dir), FolderFormat.encodeNotebook(FolderFormat.NotebookFile(notebook: notebook(title, stamp), pages: pages)))
        try tree.write(FolderLayout.pagePath(dir, page), FolderFormat.encodePage(FolderFormat.PageFile(pageId: page, elements: elements)))
    }

    private func words(_ elements: [PageElement]) -> [String] {
        elements.compactMap { if case let .text(text) = $0 { text.text } else { nil } }
    }

    @Test("the inbox is laid over the copy and the newest row wins")
    func inboxOverCopy() throws {
        defer { try? FileManager.default.removeItem(at: root) }
        let kept = Ids.next()
        let edited = Ids.next()
        let erased = Ids.next()
        try writeMirror("Biology.bansho", elements: [text(kept, "kept", 5, z: 1), text(edited, "old words", 5, z: 2), text(erased, "doomed", 5, z: 3)])
        let added = Ids.next()
        try FolderView.writeChanges(tree, FolderFormat.Changes(author: "test", elements: [
            text(edited, "new words", 20, z: 2),
            ElementRecord(id: erased, pageId: page, stamp: 20, element: nil),
            text(added, "added", 21, z: 9),
            // Older than the copy the app holds: it changes nothing.
            text(kept, "stale", 1),
        ]))
        let view = try FolderView.read(tree)
        #expect(words(try view.elements(page)) == ["kept", "new words", "added"])
        #expect(view.latestStamp == 21)
        #expect(view.inbox.count == 1)
    }

    @Test("a notebook made outside the app is listed before the app has copied it")
    func outsideNotebook() throws {
        defer { try? FileManager.default.removeItem(at: root) }
        let made = NotebookRecord(id: Ids.next(), title: "From Claude", folderId: nil, cover: 2, paper: .default, pageSize: .a4, favorite: false, createdAt: 1, contentAt: 3, trashedAt: nil, stamp: 30)
        let first = PageRecord(page: Page(id: Ids.next(), notebookId: made.id, orderKey: OrderKey.first, size: .a4, paper: .default, pdf: nil), stamp: 30)
        try FolderView.writeChanges(tree, FolderFormat.Changes(author: "test", notebooks: [made], pages: [first]))
        let view = try FolderView.read(tree)
        #expect(view.liveNotebooks().map(\.title) == ["From Claude"])
        #expect(view.livePages(made.id).map(\.id) == [first.id])
        #expect(view.notebookDirs[made.id] == nil)
    }

    @Test("when two directories claim a notebook the newer copy is its home")
    func twoDirectories() throws {
        defer { try? FileManager.default.removeItem(at: root) }
        try writeMirror("Old name.bansho", title: "Old name", stamp: 10, elements: [])
        try writeMirror("New name.bansho", title: "New name", stamp: 11, elements: [])
        let view = try FolderView.read(tree)
        #expect(view.notebooks[book]?.title == "New name")
        #expect(view.notebookDirs[book] == "New name.bansho")
    }

    @Test("files that cannot be read are passed over")
    func unreadable() throws {
        defer { try? FileManager.default.removeItem(at: root) }
        try tree.write(["Broken.bansho", FolderLayout.notebook], Data("{ nope".utf8))
        try tree.write([FolderLayout.inbox, "00000000000000000001-half.json"], Data("{ \"format\": \"ban".utf8))
        let view = try FolderView.read(tree)
        #expect(view.notebooks.isEmpty)
        #expect(view.inbox.isEmpty)
    }

    @Test("the tree writes whole files, renames, deletes and refuses unsafe names")
    func fileTree() throws {
        defer { try? FileManager.default.removeItem(at: root) }
        try tree.write(["a.bansho", "pages", "x.json"], Data("one".utf8))
        try tree.write(["a.bansho", "pages", "x.json"], Data("two".utf8))
        #expect(try tree.read(["a.bansho", "pages", "x.json"]) == Data("two".utf8))
        #expect(try tree.read(["a.bansho", "pages", "missing.json"]) == nil)
        #expect(try tree.read(["a.bansho"]) == nil)
        // No half-written files are left behind, and names that start with a dot are not listed.
        try Data().write(to: root.appendingPathComponent(".hidden"))
        #expect(try tree.list(["a.bansho", "pages"]).map(\.name) == ["x.json"])
        #expect(try tree.list([]).map(\.name) == ["a.bansho"])
        #expect(try tree.list([]).first?.directory == true)
        #expect(try tree.list(["a.bansho", "pages"]).first?.size == 3)
        #expect(try tree.list(["nowhere"]).isEmpty)
        #expect(try tree.rename(["a.bansho"], newName: "b.bansho"))
        #expect(try !tree.rename(["a.bansho"], newName: "c.bansho"))
        #expect(try tree.delete(["b.bansho"]))
        #expect(try !tree.delete(["b.bansho"]))
        #expect(throws: FolderTreeError.self) { try tree.read(["..", "etc"]) }
        #expect(throws: FolderTreeError.self) { try tree.write(["a/b"], Data()) }
    }

    @Test("a file the pages use is found by its hash")
    func filePath() throws {
        defer { try? FileManager.default.removeItem(at: root) }
        try writeMirror("Biology.bansho", elements: [])
        let hash = String(repeating: "0123456789abcdef", count: 4)
        try tree.write(["Biology.bansho", FolderLayout.files, FolderLayout.fileName(hash, mime: "image/png")], Data([1, 2, 3]))
        let view = try FolderView.read(tree)
        #expect(try view.filePath(book, hash: hash) == ["Biology.bansho", "files", "\(hash).png"])
        #expect(try view.filePath(book, hash: String(repeating: "f", count: 64)) == nil)
        #expect(try view.filePath(Ids.next(), hash: hash) == nil)
    }
}
