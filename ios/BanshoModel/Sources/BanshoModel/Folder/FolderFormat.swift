import Foundation

/// Why a file of a linked folder could not be read. Android's
/// `MalformedFolderFileException` and its `NewerFormatException`.
public enum FolderFormatError: Error, Equatable, Sendable {
    /// Not JSON, not a Bansho file, or not the kind of file asked for.
    case malformed(String)
    /// Written by a newer Bansho, in a version of the format this one does not know.
    case newerVersion(Int)
}

/// The files of a linked folder, as JSON. See `docs/spec/folder-format.md`.
/// The same as Android's `FolderFormat`, down to the bytes it writes.
///
/// Every file opens with the same three fields, so a reader can tell what it
/// is holding before it reads anything else:
///
/// ```
/// { "format": "bansho", "kind": "notebook", "version": 1, ... }
/// ```
///
/// Reading is forgiving below the file: one record that cannot be understood
/// is skipped, the way a damaged row is skipped in the database, and never
/// takes the rest of the file with it.
public enum FolderFormat {
    public static let format = "bansho"
    public static let version = 1

    public static let kindLibrary = "library"
    public static let kindNotebook = "notebook"
    public static let kindPage = "page"
    public static let kindChanges = "changes"

    /// A notebook's file: its own row and the rows of its pages, deleted ones included.
    public struct NotebookFile: Equatable, Sendable {
        public var notebook: NotebookRecord
        public var pages: [PageRecord]

        public init(notebook: NotebookRecord, pages: [PageRecord]) {
            self.notebook = notebook
            self.pages = pages
        }
    }

    /// A page's file: everything that is or was on it.
    public struct PageFile: Equatable, Sendable {
        public var pageId: String
        public var elements: [ElementRecord]

        public init(pageId: String, elements: [ElementRecord]) {
            self.pageId = pageId
            self.elements = elements
        }
    }

    /// A set of changes written by something other than the app, for the app
    /// to bring in. Each set is a file of its own that is never changed after
    /// it is written, so two writers never touch the same file.
    ///
    /// The same kind of file carries a device's changes in a sync store, with
    /// `device` and `settings` filled in: see `docs/spec/sync-format.md`.
    public struct Changes: Equatable, Sendable {
        /// Who made the changes, in words, for anyone looking at the folder.
        public var author: String
        public var folders: [FolderRecord]
        public var notebooks: [NotebookRecord]
        public var pages: [PageRecord]
        public var elements: [ElementRecord]
        public var settings: [SettingRecord]
        /// In a sync store, the id of the device that wrote the set; empty elsewhere.
        public var device: String

        public init(
            author: String,
            folders: [FolderRecord] = [],
            notebooks: [NotebookRecord] = [],
            pages: [PageRecord] = [],
            elements: [ElementRecord] = [],
            settings: [SettingRecord] = [],
            device: String = ""
        ) {
            self.author = author
            self.folders = folders
            self.notebooks = notebooks
            self.pages = pages
            self.elements = elements
            self.settings = settings
            self.device = device
        }

        public var isEmpty: Bool {
            folders.isEmpty && notebooks.isEmpty && pages.isEmpty && elements.isEmpty && settings.isEmpty
        }

        /// How many records the set holds.
        public var size: Int { folders.count + notebooks.count + pages.count + elements.count + settings.count }

        /// The largest stamp in the set, or 0 when it is empty.
        public var latestStamp: Int64 {
            let stamps = folders.map(\.stamp) + notebooks.map(\.stamp) + pages.map(\.stamp) + elements.map(\.stamp) + settings.map(\.stamp)
            return stamps.max() ?? 0
        }
    }

    // MARK: - Files

    /// `bansho.json`: the library's folders.
    public static func encodeLibrary(_ folders: [FolderRecord]) -> Data {
        document(kindLibrary) { root in
            root["folders"] = .array(folders.map(folderJson))
        }
    }

    public static func decodeLibrary(_ bytes: Data) throws -> [FolderRecord] {
        try open(bytes, kindLibrary).array("folders").compactMap(readFolder)
    }

    /// `<Title>.bansho/notebook.json`: a notebook and its pages.
    public static func encodeNotebook(_ file: NotebookFile) -> Data {
        document(kindNotebook) { root in
            root["notebook"] = notebookJson(file.notebook)
            root["pages"] = .array(file.pages.map(pageJson))
        }
    }

    /// The pages of another notebook, if any are in the file, are left out.
    public static func decodeNotebook(_ bytes: Data) throws -> NotebookFile {
        let root = try open(bytes, kindNotebook)
        guard let notebook = root["notebook"].flatMap({ $0.object == nil ? nil : readNotebook($0) }) else {
            throw FolderFormatError.malformed("the notebook file has no notebook in it")
        }
        let pages = root.array("pages").compactMap(readPage).filter { $0.page.notebookId.kEquals(notebook.id) }
        return NotebookFile(notebook: notebook, pages: pages)
    }

    /// `<Title>.bansho/pages/<page id>.json`: everything that is or was on a page.
    /// - Throws: a stroke whose samples cannot be stored (time that goes back).
    public static func encodePage(_ file: PageFile) throws -> Data {
        let elements = try file.elements.map(elementJson)
        return document(kindPage) { root in
            root["page"] = .string(file.pageId)
            root["elements"] = .array(elements)
        }
    }

    /// Elements of another page, if any are in the file, are left out.
    public static func decodePage(_ bytes: Data) throws -> PageFile {
        let root = try open(bytes, kindPage)
        guard let pageId = root.string("page"), Ids.isValid(pageId) else {
            throw FolderFormatError.malformed("the page file does not say which page it is")
        }
        let elements = root.array("elements").compactMap { readElement($0, defaultPage: pageId) }.filter { $0.pageId.kEquals(pageId) }
        return PageFile(pageId: pageId, elements: elements)
    }

    /// A set of changes. `compact` leaves out the spaces that make it easy to read by eye.
    public static func encodeChanges(_ changes: Changes, compact: Bool = false) throws -> Data {
        let elements = try changes.elements.map(elementJson)
        return document(kindChanges, compact: compact) { root in
            root["author"] = .string(changes.author)
            if !changes.device.isEmpty { root["device"] = .string(changes.device) }
            root["folders"] = .array(changes.folders.map(folderJson))
            root["notebooks"] = .array(changes.notebooks.map(notebookJson))
            root["pages"] = .array(changes.pages.map(pageJson))
            root["elements"] = .array(elements)
            if !changes.settings.isEmpty { root["settings"] = .array(changes.settings.map(settingJson)) }
        }
    }

    public static func decodeChanges(_ bytes: Data) throws -> Changes {
        let root = try open(bytes, kindChanges)
        return Changes(
            author: root.string("author") ?? "",
            folders: root.array("folders").compactMap(readFolder),
            notebooks: root.array("notebooks").compactMap(readNotebook),
            pages: root.array("pages").compactMap(readPage),
            elements: root.array("elements").compactMap { readElement($0, defaultPage: nil) },
            settings: root.array("settings").compactMap(readSetting),
            device: root.string("device").flatMap { Ids.isValid($0) ? $0 : nil } ?? ""
        )
    }

    /// A Bansho file of `kind`: the three fields every file opens with, then the body.
    static func document(_ kind: String, compact: Bool = false, body: (inout JsonObject) -> Void) -> Data {
        var root = JsonObject()
        root["format"] = .string(format)
        root["kind"] = .string(kind)
        root["version"] = .number(version)
        body(&root)
        return Data((JsonWriter.text(.object(root), pretty: !compact) + "\n").utf8)
    }

    /// Opens a Bansho file, refusing one that is not of `kind` or is of a newer version.
    static func open(_ bytes: Data, _ kind: String) throws -> JsonObject {
        let parsed: JsonValue
        do {
            parsed = try JsonReader.parse(bytes)
        } catch let error as JsonError {
            throw FolderFormatError.malformed("not JSON: \(error.message)")
        }
        guard let root = parsed.object else { throw FolderFormatError.malformed("not a JSON object") }
        guard root.string("format") == format else { throw FolderFormatError.malformed("not a Bansho file") }
        let found = root.string("kind")
        guard found == kind else { throw FolderFormatError.malformed("expected a \(kind) file, found \(found ?? "nothing")") }
        guard let version = root.int("version") else { throw FolderFormatError.malformed("no version") }
        if version > Self.version { throw FolderFormatError.newerVersion(version) }
        return root
    }

    // MARK: - Rows

    private static func stamp(_ record: some LibraryRecord, into object: inout JsonObject) {
        object["id"] = .string(record.id)
        // As text: stamps are larger than a JavaScript number holds exactly.
        object["stamp"] = .string(String(record.stamp))
        if record.deleted { object["deleted"] = .bool(true) }
        if !record.origin.isEmpty { object["by"] = .string(record.origin) }
    }

    private static func settingJson(_ record: SettingRecord) -> JsonValue {
        var object = JsonObject()
        object["key"] = .string(record.key)
        object["stamp"] = .string(String(record.stamp))
        if !record.origin.isEmpty { object["by"] = .string(record.origin) }
        if let value = record.value { object["value"] = .string(value) } else { object["deleted"] = .bool(true) }
        return .object(object)
    }

    private static func readSetting(_ element: JsonValue) -> SettingRecord? {
        guard let object = element.object,
              let key = object.string("key"), !key.isEmpty, key.kLength <= maxSettingKey,
              let stamp = stampOf(object["stamp"])
        else { return nil }
        let value: String?
        if object.bool("deleted") == true {
            value = nil
        } else {
            guard let text = object.string("value") else { return nil }
            value = text.kTake(maxSettingValue)
        }
        return SettingRecord(key: key, value: value, stamp: stamp, origin: origin(object))
    }

    private static func folderJson(_ record: FolderRecord) -> JsonValue {
        var object = JsonObject()
        stamp(record, into: &object)
        object["name"] = .string(record.name)
        object["parent"] = .optionalString(record.parentId)
        object["colour"] = .number(record.colour)
        object["created"] = .number(record.createdAt)
        return .object(object)
    }

    private static func readFolder(_ element: JsonValue) -> FolderRecord? {
        guard let object = element.object, let stamped = stamped(object),
              let name = object.string("name"),
              let parent = optionalId(object, "parent")
        else { return nil }
        return FolderRecord(
            id: stamped.id,
            name: name.kTake(maxName),
            parentId: parent,
            colour: object.int("colour") ?? -1,
            createdAt: object.long("created") ?? 0,
            stamp: stamped.stamp,
            deleted: stamped.deleted,
            origin: stamped.origin
        )
    }

    private static func notebookJson(_ record: NotebookRecord) -> JsonValue {
        var object = JsonObject()
        stamp(record, into: &object)
        object["title"] = .string(record.title)
        object["folder"] = .optionalString(record.folderId)
        object["cover"] = .number(record.cover)
        object["paper"] = .string(record.paper.template.id)
        object["tone"] = .string(record.paper.tone.id)
        object["width"] = .number(record.pageSize.width)
        object["height"] = .number(record.pageSize.height)
        object["favorite"] = .bool(record.favorite)
        object["created"] = .number(record.createdAt)
        object["changed"] = .number(record.contentAt)
        object["trashed"] = record.trashedAt.map { .number($0) } ?? .null
        return .object(object)
    }

    private static func readNotebook(_ element: JsonValue) -> NotebookRecord? {
        guard let object = element.object, let stamped = stamped(object),
              let title = object.string("title"),
              let folder = optionalId(object, "folder")
        else { return nil }
        let cover = object.int("cover") ?? 0
        let paper = paper(object)
        guard let pageSize = pageSize(object) else { return nil }
        return NotebookRecord(
            id: stamped.id,
            title: title.kTake(maxName),
            folderId: folder,
            cover: cover,
            paper: paper,
            pageSize: pageSize,
            favorite: object.bool("favorite") ?? false,
            createdAt: object.long("created") ?? 0,
            contentAt: object.long("changed") ?? 0,
            trashedAt: object.long("trashed"),
            stamp: stamped.stamp,
            deleted: stamped.deleted,
            origin: stamped.origin
        )
    }

    private static func pageJson(_ record: PageRecord) -> JsonValue {
        var object = JsonObject()
        stamp(record, into: &object)
        let page = record.page
        object["notebook"] = .string(page.notebookId)
        object["order"] = .string(page.orderKey)
        object["width"] = .number(page.size.width)
        object["height"] = .number(page.size.height)
        object["paper"] = .string(page.paper.template.id)
        object["tone"] = .string(page.paper.tone.id)
        if let pdf = page.pdf {
            var ref = JsonObject()
            ref["file"] = .string(pdf.blobHash)
            ref["page"] = .number(pdf.pageIndex)
            object["pdf"] = .object(ref)
        }
        return .object(object)
    }

    private static func readPage(_ element: JsonValue) -> PageRecord? {
        guard let object = element.object, let stamped = stamped(object),
              let notebook = object.string("notebook"), Ids.isValid(notebook),
              let order = object.string("order"), !order.isEmpty, order.kLength <= maxOrderKey
        else { return nil }
        var pdf: PdfRef?
        if let ref = object.object("pdf"),
           let hash = ref.string("file"), ImageElement.isValidHash(hash),
           let index = ref.int("page"), index >= 0 {
            pdf = PdfRef(blobHash: hash, pageIndex: index)
        }
        guard let size = pageSize(object) else { return nil }
        let page = Page(id: stamped.id, notebookId: notebook, orderKey: order, size: size, paper: paper(object), pdf: pdf)
        return PageRecord(page: page, stamp: stamped.stamp, deleted: stamped.deleted, origin: stamped.origin)
    }

    private static func elementJson(_ record: ElementRecord) throws -> JsonValue {
        var object = JsonObject()
        stamp(record, into: &object)
        object["page"] = .string(record.pageId)
        guard let element = record.element else { return .object(object) }
        object["z"] = .number(element.z)
        if element.transform != .identity {
            object["transform"] = .array(element.transform.values.map { .number($0) })
        }
        if let link = element.link { object["link"] = .string(link) }
        switch element {
        case let .stroke(stroke):
            object["type"] = .string(typeStroke)
            object["brush"] = .string(stroke.brush.kind.name)
            object["color"] = .string(colour(stroke.brush.colorArgb))
            object["size"] = .number(stroke.brush.size)
            if let shape = stroke.shape { object["shape"] = .string(shape.name) }
            object["samples"] = .string(Data(try StrokeCodec.encode(stroke.points)).base64EncodedString())
        case let .text(text):
            object["type"] = .string(typeText)
            object["text"] = .string(text.text)
            object["width"] = .number(text.width)
            object["height"] = .number(text.height)
            object["fontSize"] = .number(text.fontSize)
            object["color"] = .string(colour(text.color))
            if !text.font.isEmpty { object["font"] = .string(text.font) }
            if text.autoWidth { object["autoWidth"] = .bool(true) }
            if text.look.bold { object["bold"] = .bool(true) }
            if text.look.italic { object["italic"] = .bool(true) }
            if text.look.underline { object["underline"] = .bool(true) }
            if text.look.strike { object["strike"] = .bool(true) }
            if text.look.align != .start { object["align"] = .string(text.look.align.name) }
        case let .sticker(sticker):
            object["type"] = .string(typeSticker)
            object["sticker"] = .string(sticker.sticker)
            object["width"] = .number(sticker.width)
            object["height"] = .number(sticker.height)
            if sticker.tint != StickerElement.noTint { object["tint"] = .string(colour(sticker.tint)) }
        case let .image(image):
            object["type"] = .string(typeImage)
            object["file"] = .string(image.blob)
            object["width"] = .number(image.width)
            object["height"] = .number(image.height)
            if !image.erased.isEmpty {
                object["erased"] = .array(image.erased.map { erasure in
                    var entry = JsonObject()
                    entry["radius"] = .number(erasure.radius)
                    entry["points"] = .array((0..<erasure.pointCount).map { i in
                        .array([.number(erasure.points[2 * i]), .number(erasure.points[2 * i + 1])])
                    })
                    return .object(entry)
                })
            }
        case let .web(web):
            object["type"] = .string(typeWeb)
            object["kind"] = .string(web.kind.name)
            object["url"] = .string(web.url)
            object["title"] = .string(web.title)
            if !web.description.isEmpty { object["description"] = .string(web.description) }
            if !web.site.isEmpty { object["site"] = .string(web.site) }
            if let image = web.image { object["image"] = .string(image) }
            object["width"] = .number(web.width)
            object["height"] = .number(web.height)
        case let .table(table):
            object["type"] = .string(typeTable)
            object["rows"] = .number(table.rows)
            object["columns"] = .number(table.columns)
            object["columnWidths"] = .array(table.columnWidths.map { .number($0) })
            object["rowHeights"] = .array(table.rowHeights.map { .number($0) })
            object["cells"] = .array((0..<table.rows).map { r in .array((0..<table.columns).map { c in .string(table.cell(r, c)) }) })
            object["fontSize"] = .number(table.fontSize)
            object["header"] = .bool(table.header)
            object["color"] = .string(colour(table.color))
        case let .vector(vector):
            object["type"] = .string(typeShape)
            object["kind"] = .string(vector.kind.name)
            if vector.kind.isBox {
                object["width"] = .number(vector.width)
                object["height"] = .number(vector.height)
            } else {
                object["points"] = .array((0..<vector.pointCount).map { i in
                    .array([.number(vector.points[2 * i]), .number(vector.points[2 * i + 1])])
                })
                object["lineType"] = .string(vector.lineType.name)
                object["startHead"] = .string(vector.startHead.name)
                object["endHead"] = .string(vector.endHead.name)
            }
            let style = vector.style
            object["stroke"] = .string(colour(style.strokeColor))
            if style.hasFill {
                object["fill"] = .string(colour(style.fillColor))
                object["fillStyle"] = .string(style.fillStyle.name)
            }
            object["strokeWidth"] = .number(style.strokeWidth)
            object["strokeStyle"] = .string(style.strokeStyle.name)
            object["roughness"] = .number(style.roughness)
            if style.roundEdges { object["roundEdges"] = .bool(true) }
            object["opacity"] = .number(style.opacity)
            object["seed"] = .number(Int(vector.seed))
        }
        return .object(object)
    }

    private static func readElement(_ element: JsonValue, defaultPage: String?) -> ElementRecord? {
        guard let object = element.object, let stamped = stamped(object) else { return nil }
        let pageField = object.string("page").flatMap { Ids.isValid($0) ? $0 : nil }
        guard let pageId = pageField ?? defaultPage else { return nil }
        if stamped.deleted { return ElementRecord(id: stamped.id, pageId: pageId, stamp: stamped.stamp, element: nil, origin: stamped.origin) }
        let id = stamped.id
        let z = object.long("z") ?? 0
        guard let transform = transform(object) else { return nil }
        let model: PageElement
        switch object.string("type") {
        case typeStroke:
            guard let kind = object.string("brush").flatMap(BrushKind.init(name:)),
                  let rawSize = object.float("size"), rawSize > 0,
                  let colour = colour(object, "color"),
                  let samples = object.string("samples"),
                  let bytes = javaBase64(samples),
                  let points = try? StrokeCodec.decode(bytes),
                  points.size != 0
            else { return nil }
            let size = rawSize.kCoerceIn(BrushSpec.minSize, BrushSpec.maxSize)
            let shape = object.string("shape").flatMap(ShapeKind.init(name:))
            model = .stroke(StrokeElement(id: id, pageId: pageId, z: z, brush: BrushSpec(kind: kind, colorArgb: colour, size: size), points: points, transform: transform, shape: shape))
        case typeText:
            guard let text = object.string("text"), text.utf8.count <= TextElement.maxTextBytes,
                  let width = object.float("width")
            else { return nil }
            let height = object.float("height")?.kCoerceIn(TextElement.minSide, TextElement.maxSide) ?? TextElement.minSide
            guard let fontSize = object.float("fontSize") else { return nil }
            // Letters are never drawn invisible.
            let color = colour(object, "color").flatMap { $0 >> 24 != 0 ? $0 : nil } ?? opaqueBlack
            let alignName = object.string("align")
            model = .text(TextElement(
                id: id,
                pageId: pageId,
                z: z,
                text: text,
                width: width.kCoerceIn(TextElement.minSide, TextElement.maxSide),
                height: height,
                fontSize: fontSize.kCoerceIn(TextElement.minFontSize, TextElement.maxFontSize),
                color: color,
                transform: transform,
                // A font not carried here, or none, is the plain sans.
                font: object.string("font").map(TextFonts.known) ?? TextFonts.defaultId,
                look: TextLook(
                    bold: object.bool("bold") == true,
                    italic: object.bool("italic") == true,
                    underline: object.bool("underline") == true,
                    strike: object.bool("strike") == true,
                    align: TextAlign.allCases.first { alignName.map($0.name.kEquals) ?? false } ?? .start
                ),
                autoWidth: object.bool("autoWidth") == true
            ))
        case typeSticker:
            guard let sticker = object.string("sticker"), StickerElement.isValidKey(sticker),
                  let width = object.float("width"), let height = object.float("height")
            else { return nil }
            model = .sticker(StickerElement(
                id: id,
                pageId: pageId,
                z: z,
                sticker: sticker,
                width: width.kCoerceIn(StickerElement.minSide, StickerElement.maxSide),
                height: height.kCoerceIn(StickerElement.minSide, StickerElement.maxSide),
                transform: transform,
                tint: colour(object, "tint") ?? StickerElement.noTint
            ))
        case typeImage:
            guard let blob = object.string("file"), ImageElement.isValidHash(blob),
                  let width = object.float("width"), let height = object.float("height")
            else { return nil }
            model = .image(ImageElement(
                id: id,
                pageId: pageId,
                z: z,
                blob: blob,
                width: width.kCoerceIn(ImageElement.minSide, ImageElement.maxSide),
                height: height.kCoerceIn(ImageElement.minSide, ImageElement.maxSide),
                transform: transform,
                erased: readErased(object)
            ))
        case typeShape:
            guard let shape = readShape(object, id, pageId, z, transform) else { return nil }
            model = .vector(shape)
        case typeWeb:
            guard let web = readWeb(object, id, pageId, z, transform) else { return nil }
            model = .web(web)
        case typeTable:
            guard let table = readTable(object, id, pageId, z, transform) else { return nil }
            model = .table(table)
        default:
            // A kind this version does not know.
            return nil
        }
        let linked = Links.sanitize(object.string("link")).map { model.withLink($0) } ?? model
        return ElementRecord(id: id, pageId: pageId, stamp: stamped.stamp, element: linked, origin: stamped.origin)
    }

    /// An enum read by its folder-format name, or `fallback`.
    private static func named<T: CaseIterable>(_ object: JsonObject, _ key: String, _ name: (T) -> String, _ fallback: T) -> T {
        guard let text = object.string(key) else { return fallback }
        return T.allCases.first { name($0).kEquals(text) } ?? fallback
    }

    private static func readShape(_ object: JsonObject, _ id: String, _ pageId: String, _ z: Int64, _ transform: Affine) -> VectorElement? {
        guard let kindName = object.string("kind"),
              let kind = VectorKind.allCases.first(where: { $0.name.kEquals(kindName) }),
              let strokeColor = colour(object, "stroke")
        else { return nil }
        let style = VectorStyle(
            strokeColor: strokeColor,
            fillColor: colour(object, "fill") ?? 0,
            fillStyle: named(object, "fillStyle", \VectorFillStyle.name, .solid),
            strokeWidth: object.float("strokeWidth") ?? VectorStyle.defaultWidth,
            strokeStyle: named(object, "strokeStyle", \VectorStrokeStyle.name, .solid),
            roughness: object.int("roughness") ?? 1,
            roundEdges: object.bool("roundEdges") ?? false,
            opacity: object.int("opacity") ?? 100
        ).sane()
        let seed = Int32(object.int("seed") ?? 1)
        if kind.isBox {
            guard let width = object.float("width"), let height = object.float("height") else { return nil }
            return VectorElement(
                id: id, pageId: pageId, z: z, kind: kind, style: style, seed: seed,
                width: width.kCoerceIn(VectorElement.minSide, VectorElement.maxSide),
                height: height.kCoerceIn(VectorElement.minSide, VectorElement.maxSide),
                transform: transform
            )
        }
        guard let list = object["points"]?.array else { return nil }
        var points: [Float] = []
        for point in list {
            // One point that cannot be read and the line is not read.
            guard let pair = point.array, let x = pair.first?.floatValue, x.isFinite,
                  pair.count > 1, let y = pair[1].floatValue, y.isFinite
            else { return nil }
            points += [x, y]
        }
        guard points.count >= 4, points.count <= VectorElement.maxPoints * 2 else { return nil }
        return VectorElement(
            id: id,
            pageId: pageId,
            z: z,
            kind: kind,
            style: style,
            seed: seed,
            points: points,
            lineType: named(object, "lineType", \LineType.name, .straight),
            startHead: named(object, "startHead", \LineHead.name, .none),
            endHead: named(object, "endHead", \LineHead.name, .none),
            transform: transform
        )
    }

    private static func readWeb(_ object: JsonObject, _ id: String, _ pageId: String, _ z: Int64, _ transform: Affine) -> WebElement? {
        guard let kindName = object.string("kind"),
              let kind = WebKind.allCases.first(where: { $0.name.kEquals(kindName) }),
              let url = object.string("url"), Links.isWeb(url), Links.isValid(url)
        else { return nil }
        let title = (object.string("title") ?? "").kTake(WebElement.maxTitle)
        let description = (object.string("description") ?? "").kTake(WebElement.maxDescription)
        let site = (object.string("site") ?? "").kTake(WebElement.maxSite)
        let image = object.string("image").flatMap { ImageElement.isValidHash($0) ? $0 : nil }
        guard let width = object.float("width"), let height = object.float("height") else { return nil }
        return WebElement(
            id: id,
            pageId: pageId,
            z: z,
            kind: kind,
            url: url,
            title: title,
            description: description,
            site: site,
            image: image,
            width: width.kCoerceIn(WebElement.minSide, WebElement.maxSide),
            height: height.kCoerceIn(WebElement.minSide, WebElement.maxSide),
            transform: transform
        )
    }

    /// Where a picture has been erased. A damaged erasure is passed over, and
    /// erasing past the most a picture keeps is left out: the picture itself
    /// is still read.
    private static func readErased(_ object: JsonObject) -> [Erasure] {
        var erased: [Erasure] = []
        var total = 0
        for item in object.array("erased") {
            guard let erasure = item.object,
                  let radius = erasure.float("radius"), radius > 0,
                  let list = erasure["points"]?.array
            else { continue }
            var points: [Float] = []
            for point in list {
                // A point that cannot be read is passed over.
                guard let pair = point.array, let x = pair.first?.floatValue, x.isFinite,
                      pair.count > 1, let y = pair[1].floatValue, y.isFinite
                else { continue }
                points += [x, y]
            }
            if points.isEmpty || total + points.count / 2 > ImageElement.maxErasedPoints { continue }
            total += points.count / 2
            erased.append(Erasure(points: points, radius: radius))
        }
        return erased
    }

    private static func readTable(_ object: JsonObject, _ id: String, _ pageId: String, _ z: Int64, _ transform: Affine) -> TableElement? {
        guard let rows = object.int("rows"), (1...TableElement.maxRows).contains(rows),
              let columns = object.int("columns"), (1...TableElement.maxColumns).contains(columns)
        else { return nil }
        func floats(_ key: String, _ count: Int) -> [Float]? {
            guard let list = object[key]?.array else { return nil }
            var values: [Float] = []
            for item in list {
                guard item.isPrimitive, let value = item.floatValue, value.isFinite, value > 0 else { return nil }
                values.append(value)
            }
            return values.count == count ? values : nil
        }
        guard let widths = floats("columnWidths", columns),
              let heights = floats("rowHeights", rows),
              let grid = object["cells"]?.array, grid.count == rows
        else { return nil }
        var cells: [String] = []
        cells.reserveCapacity(rows * columns)
        for row in grid {
            guard let line = row.array, line.count == columns else { return nil }
            for cell in line {
                guard case let .string(text) = cell else { return nil }
                cells.append(text)
            }
        }
        guard let fontSize = object.float("fontSize") else { return nil }
        return TableElement(
            id: id,
            pageId: pageId,
            z: z,
            rows: rows,
            columns: columns,
            columnWidths: widths.map { $0.kCoerceIn(TableElement.minColumn, TableElement.maxColumn) },
            rowHeights: heights,
            cells: cells,
            fontSize: fontSize.kCoerceIn(TextElement.minFontSize, TextElement.maxFontSize),
            header: object.bool("header") ?? true,
            color: colour(object, "color").flatMap { $0 >> 24 != 0 ? $0 : nil } ?? opaqueBlack,
            transform: transform
        )
    }

    // MARK: - Values

    /// A colour as `#AARRGGBB`, the way it is stored: alpha first.
    public static func colour(_ argb: UInt32) -> String {
        let hex = Array("0123456789ABCDEF".utf8)
        var out: [UInt8] = [UInt8(ascii: "#")]
        for shift in stride(from: 28, through: 0, by: -4) { out.append(hex[Int((argb >> UInt32(shift)) & 0xF)]) }
        return String(decoding: out, as: UTF8.self)
    }

    /// Reads `#AARRGGBB`, or `#RRGGBB` as an opaque colour. Nil for anything else.
    public static func parseColour(_ text: String) -> UInt32? {
        let units = Array(text.utf16)
        guard units.first == 0x23 else { return nil }
        let digits = units.dropFirst()
        guard digits.count == 6 || digits.count == 8 else { return nil }
        var value: UInt32 = 0
        for unit in digits {
            let digit: UInt32
            switch unit {
            case 0x30...0x39: digit = UInt32(unit - 0x30)
            case 0x61...0x66: digit = UInt32(unit - 0x61 + 10)
            case 0x41...0x46: digit = UInt32(unit - 0x41 + 10)
            default: return nil
            }
            value = value << 4 | digit
        }
        return digits.count == 6 ? value | opaqueBlack : value
    }

    private struct Stamped {
        let id: String
        let stamp: Int64
        let deleted: Bool
        let origin: String
    }

    private static func stamped(_ object: JsonObject) -> Stamped? {
        guard let id = object.string("id"), Ids.isValid(id), let stamp = stampOf(object["stamp"]) else { return nil }
        return Stamped(id: id, stamp: stamp, deleted: object.bool("deleted") ?? false, origin: origin(object))
    }

    /// A stamp, written as text or as a number; nil unless it is positive.
    private static func stampOf(_ value: JsonValue?) -> Int64? {
        guard let value, value.isPrimitive else { return nil }
        guard let stamp = value.longValue ?? value.content.flatMap(kToLongOrNull), stamp > 0 else { return nil }
        return stamp
    }

    /// The device that made a version: a well-formed id, or empty.
    private static func origin(_ object: JsonObject) -> String {
        object.string("by").flatMap { Ids.isValid($0) ? $0 : nil } ?? ""
    }

    private static func colour(_ object: JsonObject, _ key: String) -> UInt32? {
        object.string(key).flatMap(parseColour)
    }

    /// An id that may be absent: `.some(nil)` for a JSON null or a missing
    /// key, `.some(id)` for an id, and nil when something is there that is not one.
    private static func optionalId(_ object: JsonObject, _ key: String) -> String?? {
        switch object[key] {
        case nil, .null?:
            return .some(nil)
        case let .string(text)? where Ids.isValid(text):
            return .some(text)
        default:
            return nil
        }
    }

    private static func paper(_ object: JsonObject) -> Paper {
        Paper(
            template: PaperTemplate.from(id: object.string("paper") ?? PaperTemplate.blank.id),
            tone: PaperTone.from(id: object.string("tone") ?? PaperTone.white.id)
        )
    }

    private static func pageSize(_ object: JsonObject) -> PageSize? {
        guard let width = object.float("width"), let height = object.float("height") else { return nil }
        return PageSize(width: width.kCoerceIn(PageSize.minSide, PageSize.maxSide), height: height.kCoerceIn(PageSize.minSide, PageSize.maxSide))
    }

    private static func transform(_ object: JsonObject) -> Affine? {
        guard let value = object["transform"] else { return .identity }
        guard let list = value.array else { return nil }
        var numbers: [Float] = []
        for item in list {
            guard item.isPrimitive, let number = item.floatValue else { return nil }
            numbers.append(number)
        }
        guard numbers.count == 6, numbers.allSatisfy(\.isFinite), let transform = Affine(values: numbers),
              transform.inverse() != nil
        else { return nil }
        return transform
    }

    /// `java.util.Base64.getDecoder()`: the standard alphabet, padding
    /// allowed but not needed, nothing else. Nil where Java throws.
    static func javaBase64(_ text: String) -> [UInt8]? {
        var out: [UInt8] = []
        var bits: UInt32 = 0
        var shift = 18
        let units = Array(text.utf16)
        var i = 0
        while i < units.count {
            let unit = units[i]
            i += 1
            let value: UInt32
            switch unit {
            case 0x41...0x5A: value = UInt32(unit - 0x41)
            case 0x61...0x7A: value = UInt32(unit - 0x61 + 26)
            case 0x30...0x39: value = UInt32(unit - 0x30 + 52)
            case 0x2B: value = 62
            case 0x2F: value = 63
            case 0x3D:
                // Padding ends the data: "xx==" or "xxx=", and nothing may follow.
                if shift == 6 {
                    guard i < units.count, units[i] == 0x3D else { return nil }
                    i += 1
                } else if shift == 18 {
                    return nil
                }
                return finish(&out, bits, shift, rest: units.count - i)
            default:
                return nil
            }
            bits |= value << UInt32(shift)
            shift -= 6
            if shift < 0 {
                out += [UInt8(truncatingIfNeeded: bits >> 16), UInt8(truncatingIfNeeded: bits >> 8), UInt8(truncatingIfNeeded: bits)]
                bits = 0
                shift = 18
            }
        }
        return finish(&out, bits, shift, rest: 0)
    }

    private static func finish(_ out: inout [UInt8], _ bits: UInt32, _ shift: Int, rest: Int) -> [UInt8]? {
        switch shift {
        case 6: out.append(UInt8(truncatingIfNeeded: bits >> 16))
        case 0: out += [UInt8(truncatingIfNeeded: bits >> 16), UInt8(truncatingIfNeeded: bits >> 8)]
        case 12: return nil
        default: break
        }
        return rest == 0 ? out : nil
    }

    private static let typeStroke = "stroke"
    private static let typeText = "text"
    private static let typeSticker = "sticker"
    private static let typeImage = "image"
    private static let typeShape = "shape"
    private static let typeWeb = "web"
    private static let typeTable = "table"

    private static let opaqueBlack: UInt32 = 0xFF00_0000

    /// Longest title or folder name kept.
    private static let maxName = 200
    private static let maxOrderKey = 64
    private static let maxSettingKey = 120
    private static let maxSettingValue = 4_000
}
