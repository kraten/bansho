/// A folder in the library. Folders nest through `parentId`. The same as
/// Android's `Folder`.
public struct Folder: Equatable, Hashable, Sendable {
    public var id: String
    public var name: String
    public var parentId: String?
    public var createdAt: Int64
    public var updatedAt: Int64
    /// Index into the folder colours, kept as a number like a notebook's
    /// cover, or ``autoColour`` to let the folder's id choose one.
    public var colour: Int

    /// The colour of a folder nobody has painted: picked by its id, so it never changes on its own.
    public static let autoColour = -1

    public init(id: String, name: String, parentId: String?, createdAt: Int64, updatedAt: Int64, colour: Int = Folder.autoColour) {
        self.id = id
        self.name = name
        self.parentId = parentId
        self.createdAt = createdAt
        self.updatedAt = updatedAt
        self.colour = colour
    }
}

/// A notebook: an ordered run of pages that share a default paper. The same
/// as Android's `Notebook`.
public struct Notebook: Equatable, Hashable, Sendable {
    public var id: String
    public var title: String
    public var folderId: String?
    /// Index into the cover palette, kept as a number so a palette refresh
    /// never has to rewrite stored notebooks.
    public var cover: Int
    public var paper: Paper
    public var pageSize: PageSize
    public var favorite: Bool
    public var createdAt: Int64
    public var updatedAt: Int64
    public var openedAt: Int64
    /// When the notebook was moved to the trash, or nil.
    public var trashedAt: Int64?

    public init(
        id: String,
        title: String,
        folderId: String?,
        cover: Int,
        paper: Paper,
        pageSize: PageSize,
        favorite: Bool,
        createdAt: Int64,
        updatedAt: Int64,
        openedAt: Int64,
        trashedAt: Int64?
    ) {
        self.id = id
        self.title = title
        self.folderId = folderId
        self.cover = cover
        self.paper = paper
        self.pageSize = pageSize
        self.favorite = favorite
        self.createdAt = createdAt
        self.updatedAt = updatedAt
        self.openedAt = openedAt
        self.trashedAt = trashedAt
    }
}

/// A page of an imported PDF used as a page background.
public struct PdfRef: Equatable, Hashable, Sendable {
    /// The PDF's file: the SHA-256 of its bytes, as 64 lower-case hex digits.
    public var blobHash: String
    /// The page of the PDF, from 0.
    public var pageIndex: Int

    public init(blobHash: String, pageIndex: Int) {
        self.blobHash = blobHash
        self.pageIndex = pageIndex
    }
}

/// One page. `orderKey` sorts pages inside a notebook (see ``OrderKey``);
/// ties are broken by `id` so the order is the same on every device.
public struct Page: Equatable, Hashable, Sendable {
    public var id: String
    public var notebookId: String
    public var orderKey: String
    public var size: PageSize
    public var paper: Paper
    public var pdf: PdfRef?

    public init(id: String, notebookId: String, orderKey: String, size: PageSize, paper: Paper, pdf: PdfRef?) {
        self.id = id
        self.notebookId = notebookId
        self.orderKey = orderKey
        self.size = size
        self.paper = paper
        self.pdf = pdf
    }
}

/// Anything placed on a page: Android's sealed `Element`, as an enum.
public enum PageElement: Equatable, Hashable, Sendable {
    case stroke(StrokeElement)
    case sticker(StickerElement)
    case text(TextElement)
    case image(ImageElement)
    case vector(VectorElement)
    case web(WebElement)
    case table(TableElement)

    public var id: String {
        switch self {
        case let .stroke(e): e.id
        case let .sticker(e): e.id
        case let .text(e): e.id
        case let .image(e): e.id
        case let .vector(e): e.id
        case let .web(e): e.id
        case let .table(e): e.id
        }
    }

    public var pageId: String {
        switch self {
        case let .stroke(e): e.pageId
        case let .sticker(e): e.pageId
        case let .text(e): e.pageId
        case let .image(e): e.pageId
        case let .vector(e): e.pageId
        case let .web(e): e.pageId
        case let .table(e): e.pageId
        }
    }

    /// Stacking order within the page: larger draws on top.
    public var z: Int64 {
        switch self {
        case let .stroke(e): e.z
        case let .sticker(e): e.z
        case let .text(e): e.z
        case let .image(e): e.z
        case let .vector(e): e.z
        case let .web(e): e.z
        case let .table(e): e.z
        }
    }

    /// Maps the element's own coordinates to page coordinates.
    public var transform: Affine {
        switch self {
        case let .stroke(e): e.transform
        case let .sticker(e): e.transform
        case let .text(e): e.transform
        case let .image(e): e.transform
        case let .vector(e): e.transform
        case let .web(e): e.transform
        case let .table(e): e.transform
        }
    }

    /// The area the element covers on the page, used for culling and hit tests.
    public var bounds: Bounds {
        switch self {
        case let .stroke(e): e.bounds
        case let .sticker(e): e.bounds
        case let .text(e): e.bounds
        case let .image(e): e.bounds
        case let .vector(e): e.bounds
        case let .web(e): e.bounds
        case let .table(e): e.bounds
        }
    }

    /// Where touching the element takes the reader: a web address, or a page
    /// (see ``Links``); nil for nowhere.
    public var link: String? {
        switch self {
        case let .stroke(e): e.link
        case let .sticker(e): e.link
        case let .text(e): e.link
        case let .image(e): e.link
        case let .vector(e): e.link
        case let .web(e): e.link
        case let .table(e): e.link
        }
    }

    /// The same element leading to `link` instead, or to nowhere when nil.
    public func withLink(_ link: String?) -> PageElement {
        switch self {
        case var .stroke(e): e.link = link; return .stroke(e)
        case var .sticker(e): e.link = link; return .sticker(e)
        case var .text(e): e.link = link; return .text(e)
        case var .image(e): e.link = link; return .image(e)
        case var .vector(e): e.link = link; return .vector(e)
        case var .web(e): e.link = link; return .web(e)
        case var .table(e): e.link = link; return .table(e)
        }
    }

    /// The same element with another stacking value.
    public func withZ(_ z: Int64) -> PageElement {
        switch self {
        case var .stroke(e): e.z = z; return .stroke(e)
        case var .sticker(e): e.z = z; return .sticker(e)
        case var .text(e): e.z = z; return .text(e)
        case var .image(e): e.z = z; return .image(e)
        case var .vector(e): e.z = z; return .vector(e)
        case var .web(e): e.z = z; return .web(e)
        case var .table(e): e.z = z; return .table(e)
        }
    }

    /// The same element placed by another transform.
    public func withTransform(_ transform: Affine) -> PageElement {
        switch self {
        case var .stroke(e): e.transform = transform; return .stroke(e)
        case var .sticker(e): e.transform = transform; return .sticker(e)
        case var .text(e): e.transform = transform; return .text(e)
        case var .image(e): e.transform = transform; return .image(e)
        case var .vector(e): e.transform = transform; return .vector(e)
        case var .web(e): e.transform = transform; return .web(e)
        case var .table(e): e.transform = transform; return .table(e)
        }
    }
}

/// A picture from the app's sticker shelf, placed on a page. The same as
/// Android's `StickerElement`.
///
/// The element stores which picture it is, not the picture: the art comes
/// with the app. A note written on one device therefore shows the same
/// sticker on another, and a sticker this version does not know is kept,
/// untouched, for a version that does.
public struct StickerElement: Equatable, Hashable, Sendable {
    public var id: String
    public var pageId: String
    public var z: Int64
    /// Which picture: `<pack>/<name>`, as the shelf lists it.
    public var sticker: String
    /// The picture's box, in page points, before `transform`. The drawing is fitted to it.
    public var width: Float
    public var height: Float
    public var transform: Affine
    /// The colour the drawing is done in, as ARGB, or ``noTint`` to leave it
    /// as it was drawn. Only art of a single colour (the arrows) takes a tint.
    public var tint: UInt32
    public var link: String?

    public init(
        id: String,
        pageId: String,
        z: Int64,
        sticker: String,
        width: Float,
        height: Float,
        transform: Affine = .identity,
        tint: UInt32 = StickerElement.noTint,
        link: String? = nil
    ) {
        self.id = id
        self.pageId = pageId
        self.z = z
        self.sticker = sticker
        self.width = width
        self.height = height
        self.transform = transform
        self.tint = tint
        self.link = link
    }

    public var bounds: Bounds { Bounds(0, 0, width, height).transformed(transform) }

    /// The value of `tint` that means: as drawn.
    public static let noTint: UInt32 = 0

    /// Limits on the stored box. A bad row must never produce a sticker too small to find or absurdly large.
    public static let minSide: Float = 1
    public static let maxSide: Float = 4000

    public static let maxKeyLength = 96

    /// True for a well-formed sticker name: two words of lower-case letters,
    /// digits and single hyphens, joined by one slash. Nothing else is ever
    /// accepted from storage, because the name ends up as part of a file name.
    public static func isValidKey(_ key: String) -> Bool {
        let units = Array(key.utf16)
        guard units.count <= maxKeyLength, let slash = units.firstIndex(of: 0x2F) else { return false }
        return isWord(units[..<slash]) && isWord(units[(slash + 1)...])
    }

    /// `[a-z0-9]+(-[a-z0-9]+)*`
    private static func isWord(_ units: ArraySlice<UInt16>) -> Bool {
        var previousWasLetter = false
        for unit in units {
            if (unit >= 0x61 && unit <= 0x7A) || (unit >= 0x30 && unit <= 0x39) {
                previousWasLetter = true
            } else if unit == 0x2D, previousWasLetter {
                previousWasLetter = false
            } else {
                return false
            }
        }
        return previousWasLetter
    }
}

/// Typed words on a page, in a box of a set width. The words wrap within it
/// and the box grows down as they do. The same as Android's `TextElement`.
public struct TextElement: Equatable, Hashable, Sendable {
    public var id: String
    public var pageId: String
    public var z: Int64
    public var text: String
    /// The box's width, in page points, before `transform`.
    public var width: Float
    /// The box's height as the words were last laid out, so the element's
    /// place is known before anything is measured again.
    public var height: Float
    /// The size of the letters, in page points.
    public var fontSize: Float
    /// The colour of the letters, as ARGB.
    public var color: UInt32
    public var transform: Affine
    public var link: String?
    /// The font the words are set in: an id from ``TextFonts``, or the
    /// platform's plain sans for ``TextFonts/defaultId``.
    public var font: String
    /// Bold, italic, underline, strike-through and alignment, for all of the words.
    public var look: TextLook
    /// True while the box grows and shrinks with its words, as a new box does
    /// until its width is set by hand; `width` is then as wide as the longest
    /// line, up to the page's edge.
    public var autoWidth: Bool

    public init(
        id: String,
        pageId: String,
        z: Int64,
        text: String,
        width: Float,
        height: Float,
        fontSize: Float,
        color: UInt32,
        transform: Affine = .identity,
        link: String? = nil,
        font: String = TextFonts.defaultId,
        look: TextLook = .plain,
        autoWidth: Bool = false
    ) {
        self.id = id
        self.pageId = pageId
        self.z = z
        self.text = text
        self.width = width
        self.height = height
        self.fontSize = fontSize
        self.color = color
        self.transform = transform
        self.link = link
        self.font = font
        self.look = look
        self.autoWidth = autoWidth
    }

    public var bounds: Bounds { Bounds(0, 0, width, height).transformed(transform) }

    /// Limits on what is stored. A bad row must never make a box too small to find, or absurd.
    public static let minSide: Float = 4
    public static let maxSide: Float = 4000
    public static let minFontSize: Float = 4
    public static let maxFontSize: Float = 400

    /// The most text one box holds, in bytes of UTF-8: some ten pages of prose.
    public static let maxTextBytes = 20_000
}

/// A picture brought in from outside, placed on a page. The picture itself is
/// a file in the blob store, named by the SHA-256 of its bytes; the element
/// keeps only that name and the box it is drawn into. The same as Android's
/// `ImageElement`.
public struct ImageElement: Equatable, Hashable, Sendable {
    public var id: String
    public var pageId: String
    public var z: Int64
    /// The picture's hash: exactly 64 lower-case hex digits.
    public var blob: String
    /// The box, in page points, before `transform`. The picture fills it.
    public var width: Float
    public var height: Float
    public var transform: Affine
    public var link: String?
    /// Where the eraser has cleared the picture, oldest first. The picture's file is never changed.
    public var erased: [Erasure]

    public init(
        id: String,
        pageId: String,
        z: Int64,
        blob: String,
        width: Float,
        height: Float,
        transform: Affine = .identity,
        link: String? = nil,
        erased: [Erasure] = []
    ) {
        self.id = id
        self.pageId = pageId
        self.z = z
        self.blob = blob
        self.width = width
        self.height = height
        self.transform = transform
        self.link = link
        self.erased = erased
    }

    public var bounds: Bounds { Bounds(0, 0, width, height).transformed(transform) }

    public static let minSide: Float = 1
    public static let maxSide: Float = 4000

    /// At most this many points of erasing are kept on one picture, all its erasures together.
    public static let maxErasedPoints = 20_000

    /// Hashes become file names, so only exactly 64 lower-case hex digits are ever accepted.
    public static func isValidHash(_ hash: String) -> Bool {
        let units = Array(hash.utf16)
        return units.count == 64 && units.allSatisfy { ($0 >= 0x30 && $0 <= 0x39) || ($0 >= 0x61 && $0 <= 0x66) }
    }
}

/// A path the eraser took across a picture, in the picture's own box (0 to
/// its width across, 0 to its height down): the picture is cleared along it,
/// `radius` to either side, with round ends. The picture's file is never
/// changed, so erasing can be undone and a copy of the picture elsewhere is
/// untouched. The same as Android's `Erasure`.
public struct Erasure: Equatable, Hashable, Sendable {
    /// x and y in turn; one point clears a dot.
    public let points: [Float]
    public let radius: Float

    public init(points: [Float], radius: Float) {
        precondition(points.count >= 2 && points.count % 2 == 0, "an erasure needs whole points")
        precondition(radius > 0 && radius.isFinite, "an erasure needs a width")
        self.points = points
        self.radius = radius
    }

    public var pointCount: Int { points.count / 2 }

    public static func == (l: Erasure, r: Erasure) -> Bool {
        l.radius == r.radius && kSameFloats(l.points, r.points)
    }

    public func hash(into hasher: inout Hasher) {
        hasher.combine(points.count)
        hasher.combine(radius)
    }
}
