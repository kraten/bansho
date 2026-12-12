import Foundation

/// A linked folder read whole: the copy the app keeps there, with every set
/// of changes waiting in the inbox laid over it, the newest copy of each row
/// winning. This is the library as it will be once the app has brought the
/// changes in. The same as Android's `FolderView`.
///
/// Folders, notebooks and pages are read at once; what is on a page is read
/// when it is asked for, since that is most of the folder. Not safe to share
/// between threads: it remembers what it has read.
public final class FolderView {
    /// One set of changes in the inbox.
    public struct InboxFile: Equatable, Sendable {
        public var name: String
        public var changes: FolderFormat.Changes

        public init(name: String, changes: FolderFormat.Changes) {
            self.name = name
            self.changes = changes
        }
    }

    private let tree: any FolderTree
    public let folders: [String: FolderRecord]
    public let notebooks: [String: NotebookRecord]
    public let pages: [String: PageRecord]
    /// For each notebook the app has copied, the directory its copy is in.
    public let notebookDirs: [String: String]
    /// The sets of changes waiting for the app, oldest first.
    public let inbox: [InboxFile]

    private let inboxElements: [String: [ElementRecord]]
    private var fileNames: [String: [String]] = [:]

    /// The largest stamp among the rows read so far: new changes must be stamped above it.
    public private(set) var latestStamp: Int64

    private init(
        tree: any FolderTree,
        folders: [String: FolderRecord],
        notebooks: [String: NotebookRecord],
        pages: [String: PageRecord],
        notebookDirs: [String: String],
        inbox: [InboxFile]
    ) {
        self.tree = tree
        self.folders = folders
        self.notebooks = notebooks
        self.pages = pages
        self.notebookDirs = notebookDirs
        self.inbox = inbox
        inboxElements = Dictionary(grouping: inbox.flatMap(\.changes.elements), by: \.pageId)
        latestStamp = (folders.values.map(\.stamp) + notebooks.values.map(\.stamp) + pages.values.map(\.stamp)).max() ?? 0
    }

    /// Notebooks that are neither deleted nor in the trash, most recently
    /// changed first; notebooks changed at the same moment by id.
    public func liveNotebooks() -> [NotebookRecord] {
        notebooks.values.filter { !$0.deleted && $0.trashedAt == nil }.sorted { a, b in
            a.contentAt != b.contentAt ? a.contentAt > b.contentAt : a.id.kLess(b.id)
        }
    }

    /// The pages of a notebook in order: by order key, then by id.
    public func livePages(_ notebookId: String) -> [Page] {
        pages.values
            .filter { !$0.deleted && $0.page.notebookId.kEquals(notebookId) }
            .map(\.page)
            .sorted { a, b in
                let order = a.orderKey.kCompare(b.orderKey)
                return order != 0 ? order < 0 : a.id.kLess(b.id)
            }
    }

    /// Every copy of every row ever on a page, newest of each.
    public func elementRecords(_ pageId: String) throws -> [String: ElementRecord] {
        var merged: [String: ElementRecord] = [:]
        if let notebookId = pages[pageId]?.page.notebookId, let dir = notebookDirs[notebookId],
           let stored = try tree.read(FolderLayout.pagePath(dir, pageId)) {
            // A page file that cannot be read is treated as empty: the app writes it again.
            if let file = try? FolderFormat.decodePage(stored) { merged.fold(file.elements) }
        }
        merged.fold(inboxElements[pageId] ?? [])
        if let newest = merged.values.map(\.stamp).max() { latestStamp = max(latestStamp, newest) }
        return merged
    }

    /// What is on a page now, bottom first: by z, then by id.
    public func elements(_ pageId: String) throws -> [PageElement] {
        try elementRecords(pageId).values
            .compactMap(\.element)
            .sorted { a, b in a.z != b.z ? a.z < b.z : a.id.kLess(b.id) }
    }

    /// The path of the stored file with `hash` that a notebook's pages use,
    /// or nil when the app has not copied it into the folder.
    public func filePath(_ notebookId: String, hash: String) throws -> [String]? {
        guard let dir = notebookDirs[notebookId] else { return nil }
        let names: [String]
        if let known = fileNames[dir] {
            names = known
        } else {
            names = try tree.list([dir, FolderLayout.files]).filter { !$0.directory }.map(\.name)
            fileNames[dir] = names
        }
        guard let name = names.first(where: { FolderLayout.hashOfFileName($0).map { $0.kEquals(hash) } ?? false }) else { return nil }
        return [dir, FolderLayout.files, name]
    }

    /// Reads the folder. Files that cannot be read are passed over, never fatal.
    /// - Throws: only what the tree itself throws.
    public static func read(_ tree: any FolderTree) throws -> FolderView {
        var folders: [String: FolderRecord] = [:]
        if let bytes = try tree.read([FolderLayout.library]) {
            // Unreadable: no folders, then; notebooks still list, at the top of the library.
            if let read = try? FolderFormat.decodeLibrary(bytes) { folders.fold(read) }
        }

        var notebooks: [String: NotebookRecord] = [:]
        var pages: [String: PageRecord] = [:]
        var dirs: [String: String] = [:]
        for entry in try tree.list([]) {
            guard entry.directory, entry.name.kEndsWith(FolderLayout.notebookSuffix) else { continue }
            guard let bytes = try tree.read(FolderLayout.notebookPath(entry.name)),
                  let file = try? FolderFormat.decodeNotebook(bytes)
            else { continue }
            let id = file.notebook.id
            // Two directories can claim one notebook for a moment, while a sync tool catches up
            // with a rename. The newer copy of the notebook decides which one is its home.
            let previous = notebooks[id]
            if previous == nil || file.notebook.stamp > previous!.stamp { dirs[id] = entry.name }
            notebooks.fold([file.notebook])
            pages.fold(file.pages)
        }

        let inbox = try readInbox(tree)
        for set in inbox {
            folders.fold(set.changes.folders)
            notebooks.fold(set.changes.notebooks)
            pages.fold(set.changes.pages)
        }
        return FolderView(tree: tree, folders: folders, notebooks: notebooks, pages: pages, notebookDirs: dirs, inbox: inbox)
    }

    /// The sets of changes in the inbox that can be read, oldest first.
    public static func readInbox(_ tree: any FolderTree) throws -> [InboxFile] {
        try tree.list([FolderLayout.inbox])
            .filter { !$0.directory && $0.name.kEndsWith(".json") }
            .sorted { $0.name.kLess($1.name) }
            .compactMap { entry in
                guard let bytes = try tree.read([FolderLayout.inbox, entry.name]) else { return nil }
                // Perhaps still arriving through a sync tool. It is read again next time.
                guard let changes = try? FolderFormat.decodeChanges(bytes) else { return nil }
                return InboxFile(name: entry.name, changes: changes)
            }
    }

    /// Puts a set of changes in the inbox for the app to bring in, and returns its file name.
    @discardableResult
    public static func writeChanges(_ tree: any FolderTree, _ changes: FolderFormat.Changes) throws -> String {
        var generator = SystemRandomNumberGenerator()
        let word = (0..<4).map { _ in String(format: "%02x", UInt8.random(in: 0...255, using: &generator)) }.joined()
        let name = FolderLayout.changesFileName(changes.latestStamp, word)
        try tree.write([FolderLayout.inbox, name], FolderFormat.encodeChanges(changes))
        return name
    }
}
