/// One row of a library, as a linked folder keeps it: what it is, plus the
/// clock stamp that decides which copy is newest when two copies meet.
/// Android's `Record`.
///
/// A record with `deleted` set is a deletion, kept so that an older copy of
/// the row arriving later cannot bring it back.
public protocol LibraryRecord: Sendable {
    var id: String { get }
    var stamp: Int64 { get }
    var deleted: Bool { get }
    /// The id of the device that made this version, or empty when it is not
    /// known. It only matters when two versions carry the same stamp: see ``Records/wins(stamp:origin:over:currentOrigin:)``.
    var origin: String { get }
}

public struct FolderRecord: LibraryRecord, Equatable, Hashable {
    public var id: String
    public var name: String
    public var parentId: String?
    /// Index into the folder colours, or -1 for the colour the folder's id picks.
    public var colour: Int
    public var createdAt: Int64
    public var stamp: Int64
    public var deleted: Bool
    public var origin: String

    public init(id: String, name: String, parentId: String?, colour: Int, createdAt: Int64, stamp: Int64, deleted: Bool = false, origin: String = "") {
        self.id = id
        self.name = name
        self.parentId = parentId
        self.colour = colour
        self.createdAt = createdAt
        self.stamp = stamp
        self.deleted = deleted
        self.origin = origin
    }
}

/// A notebook's own row. Its pages and their ink are records of their own.
public struct NotebookRecord: LibraryRecord, Equatable, Hashable {
    public var id: String
    public var title: String
    public var folderId: String?
    public var cover: Int
    public var paper: Paper
    public var pageSize: PageSize
    public var favorite: Bool
    public var createdAt: Int64
    /// When ink or pages last changed, in wall-clock milliseconds.
    public var contentAt: Int64
    /// When the notebook was put in the trash, or nil.
    public var trashedAt: Int64?
    public var stamp: Int64
    public var deleted: Bool
    public var origin: String

    public init(
        id: String,
        title: String,
        folderId: String?,
        cover: Int,
        paper: Paper,
        pageSize: PageSize,
        favorite: Bool,
        createdAt: Int64,
        contentAt: Int64,
        trashedAt: Int64?,
        stamp: Int64,
        deleted: Bool = false,
        origin: String = ""
    ) {
        self.id = id
        self.title = title
        self.folderId = folderId
        self.cover = cover
        self.paper = paper
        self.pageSize = pageSize
        self.favorite = favorite
        self.createdAt = createdAt
        self.contentAt = contentAt
        self.trashedAt = trashedAt
        self.stamp = stamp
        self.deleted = deleted
        self.origin = origin
    }
}

public struct PageRecord: LibraryRecord, Equatable, Hashable {
    public var page: Page
    public var stamp: Int64
    public var deleted: Bool
    public var origin: String

    public init(page: Page, stamp: Int64, deleted: Bool = false, origin: String = "") {
        self.page = page
        self.stamp = stamp
        self.deleted = deleted
        self.origin = origin
    }

    public var id: String { page.id }
}

/// Something on a page, or the deletion of it.
public struct ElementRecord: LibraryRecord, Equatable, Hashable {
    public var id: String
    public var pageId: String
    public var stamp: Int64
    /// What is on the page, or nil when this records that it was removed.
    public var element: PageElement?
    public var origin: String

    public init(id: String, pageId: String, stamp: Int64, element: PageElement?, origin: String = "") {
        self.id = id
        self.pageId = pageId
        self.stamp = stamp
        self.element = element
        self.origin = origin
    }

    public var deleted: Bool { element == nil }
}

/// One setting the person wants the same on every device, keyed by name. See
/// `docs/spec/sync-format.md` for the keys. The folder format carries these in
/// a set of changes, so they are read and written here.
public struct SettingRecord: LibraryRecord, Equatable, Hashable {
    public var key: String
    /// The setting as text, or nil when it went back to its default.
    public var value: String?
    public var stamp: Int64
    public var origin: String

    public init(key: String, value: String?, stamp: Int64, origin: String = "") {
        self.key = key
        self.value = value
        self.stamp = stamp
        self.origin = origin
    }

    public var id: String { key }
    public var deleted: Bool { value == nil }
}

/// Which copy of a row is the row. Android's top-level `wins`, `newer` and `fold`.
public enum Records {
    /// Whether a version stamped `stamp` by `origin` replaces one stamped
    /// `currentStamp` by `currentOrigin`: the larger stamp wins, and of two
    /// equal stamps, made by two devices in the same millisecond, the larger
    /// origin as text. Every device that sees both versions keeps the same
    /// one, whichever arrives first; a version that comes round again changes nothing.
    public static func wins(stamp: Int64, origin: String, over currentStamp: Int64, currentOrigin: String) -> Bool {
        stamp > currentStamp || (stamp == currentStamp && origin.kCompare(currentOrigin) > 0)
    }

    /// The newer of two copies of a row, by ``wins(stamp:origin:over:currentOrigin:)``.
    public static func newer<T: LibraryRecord>(_ existing: T?, _ incoming: T) -> T {
        guard let existing else { return incoming }
        return wins(stamp: incoming.stamp, origin: incoming.origin, over: existing.stamp, currentOrigin: existing.origin) ? incoming : existing
    }
}

extension Dictionary where Key == String, Value: LibraryRecord {
    /// Folds copies of rows into the map, keeping the newest copy of each.
    public mutating func fold<S: Sequence>(_ records: S) where S.Element == Value {
        for record in records { self[record.id] = Records.newer(self[record.id], record) }
    }
}
