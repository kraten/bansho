/// How a web address is shown on a page. The raw value is what gets stored.
/// The same as Android's `WebKind`.
public enum WebKind: Int, Sendable, CaseIterable {
    /// The address as a line of linked words: no preview.
    case link = 1
    /// A card with the page's title, its words and picture, as a preview.
    case card = 2
    /// A video, shown with its picture, played on the page when asked.
    case video = 3

    public var id: Int { rawValue }

    public static func from(id: Int) -> WebKind? { WebKind(rawValue: id) }

    /// The name the linked-folder format uses.
    public var name: String {
        switch self {
        case .link: "link"
        case .card: "card"
        case .video: "video"
        }
    }
}

/// A web address placed on a page: a link, a preview card or a video. The
/// same as Android's `WebElement`.
///
/// What a preview shows (title, description, site and picture) was fetched
/// once, when the address was added, and is kept with the note, so the card
/// reads the same offline and on every device. The picture is a file in the
/// blob store, named by its hash.
public struct WebElement: Equatable, Hashable, Sendable {
    public var id: String
    public var pageId: String
    public var z: Int64
    public var kind: WebKind
    public var url: String
    public var title: String
    public var description: String
    public var site: String
    /// The preview's picture: 64 hex digits, or nil for none.
    public var image: String?
    public var width: Float
    public var height: Float
    public var transform: Affine
    public var link: String?

    public init(
        id: String,
        pageId: String,
        z: Int64,
        kind: WebKind,
        url: String,
        title: String,
        description: String = "",
        site: String = "",
        image: String? = nil,
        width: Float,
        height: Float,
        transform: Affine = .identity,
        link: String? = nil
    ) {
        self.id = id
        self.pageId = pageId
        self.z = z
        self.kind = kind
        self.url = url
        self.title = title
        self.description = description
        self.site = site
        self.image = image
        self.width = width
        self.height = height
        self.transform = transform
        self.link = link
    }

    public var bounds: Bounds { Bounds(0, 0, width, height).transformed(transform) }

    public static let minSide: Float = 8
    public static let maxSide: Float = 4000
    /// Limits on the words kept, in UTF-16 units as Android counts them.
    public static let maxTitle = 300
    public static let maxDescription = 600
    public static let maxSite = 120
}

/// Binary encoding of what a ``WebElement`` stores besides its place,
/// version 1. Specified in `docs/spec/web-and-table-format.md`.
///
/// ```
/// byte   version      always 1
/// byte   kind         WebKind id
/// float  width
/// float  height
/// string url, title, description, site, image   each a 16-bit length and UTF-8
/// ```
public enum WebCodec {
    public static let version = 1

    public static func encode(_ element: WebElement) -> [UInt8] {
        var out = ByteCodec.Writer()
        out.byte(version)
        out.byte(element.kind.id)
        out.float(element.width)
        out.float(element.height)
        out.string(element.url)
        out.string(element.title.kTake(WebElement.maxTitle))
        out.string(element.description.kTake(WebElement.maxDescription))
        out.string(element.site.kTake(WebElement.maxSite))
        out.string(element.image ?? "")
        return out.bytes
    }

    /// - Throws: ``ElementCodecError/malformed(_:)`` when the bytes are not a web card this version can read.
    public static func decode(_ bytes: [UInt8], id: String, pageId: String, z: Int64, transform: Affine, link: String?) throws -> WebElement {
        var input = ByteCodec.Reader(bytes)
        guard try input.byte() == version else { throw ElementCodecError.malformed("unknown version") }
        guard let kind = WebKind.from(id: try input.byte()) else { throw ElementCodecError.malformed("unknown kind") }
        let width = try input.float()
        let height = try input.float()
        let url = try input.string()
        let title = try input.string()
        let description = try input.string()
        let site = try input.string()
        let imageText = try input.string()
        let image = imageText.isEmpty ? nil : imageText
        try input.end()
        guard width.isFinite, height.isFinite, width > 0, height > 0 else { throw ElementCodecError.malformed("a box of \(width) by \(height)") }
        guard Links.isWeb(url), Links.isValid(url) else { throw ElementCodecError.malformed("not a web address") }
        if let image, !ImageElement.isValidHash(image) { throw ElementCodecError.malformed("not a picture's hash") }
        return WebElement(
            id: id,
            pageId: pageId,
            z: z,
            kind: kind,
            url: url,
            title: title.kTake(WebElement.maxTitle),
            description: description.kTake(WebElement.maxDescription),
            site: site.kTake(WebElement.maxSite),
            image: image,
            width: width.kCoerceIn(WebElement.minSide, WebElement.maxSide),
            height: height.kCoerceIn(WebElement.minSide, WebElement.maxSide),
            transform: transform,
            link: link
        )
    }
}
