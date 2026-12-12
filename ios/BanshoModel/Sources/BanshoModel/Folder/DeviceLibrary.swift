import CryptoKit
import Foundation

/// A library as a device keeps it, in exactly the files of the
/// linked-folder format (`docs/spec/folder-format.md`), so a
/// library written here reads on Android, in the connector for Claude and on
/// the web, and is ready for sync.
///
/// ```
/// bansho.json                     the library's folders
/// Organic Chemistry.bansho/       one directory per notebook
///     notebook.json               the notebook and its pages
///     pages/<page id>.json        what is on each page
///     files/<sha-256>.<ext>       pictures and PDFs the pages use
/// ```
///
/// Every change is stamped by the hybrid logical clock, as Android stamps its
/// rows, and written at once. Deletions are kept as records, so an older copy
/// arriving later by sync cannot bring a deleted thing back. When a
/// notebook was last opened is the device's own business and is kept beside
/// the library in a file whose name starts with a dot, which readers skip.
public final class DeviceLibrary {
    public let root: URL
    private let tree: FileTree
    private let clock: HlcClock
    public private(set) var folders: [String: FolderRecord] = [:]
    public private(set) var notebooks: [String: NotebookRecord] = [:]
    private var pages: [String: [PageRecord]] = [:]
    /// The directory each notebook lives in, by its id.
    private var dirs: [String: String] = [:]
    private var opened: [String: Int64] = [:]
    /// True when a file could not be written; the editor says so.
    public private(set) var writeFailed = false

    public static let openedFile = ".opened.json"

    public init(root: URL) {
        self.root = root
        try? FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        tree = FileTree(root: root)
        clock = HlcClock()
        load()
    }

    // MARK: Reading

    /// Reads the whole library: the folders, and every notebook's record and pages.
    public func load() {
        folders = [:]
        notebooks = [:]
        pages = [:]
        dirs = [:]
        if let bytes = try? tree.read([FolderLayout.library]), let records = try? FolderFormat.decodeLibrary(bytes) {
            for record in records { keepNewer(&folders, record) }
        }
        for entry in (try? tree.list([])) ?? [] where entry.directory && entry.name.hasSuffix(FolderLayout.notebookSuffix) && !entry.name.hasPrefix(".") {
            guard let bytes = try? tree.read(FolderLayout.notebookPath(entry.name)),
                  let file = try? FolderFormat.decodeNotebook(bytes) else { continue }
            let id = file.notebook.id
            if let current = notebooks[id], !Records.wins(stamp: file.notebook.stamp, origin: file.notebook.origin, over: current.stamp, currentOrigin: current.origin) {
                continue
            }
            notebooks[id] = file.notebook
            pages[id] = file.pages
            dirs[id] = entry.name
            clock.observe(file.notebook.stamp)
        }
        for record in folders.values { clock.observe(record.stamp) }
        if let bytes = try? tree.read([Self.openedFile]),
           let saved = try? JSONDecoder().decode([String: Int64].self, from: bytes) {
            opened = saved
        }
    }

    private func keepNewer(_ map: inout [String: FolderRecord], _ record: FolderRecord) {
        map[record.id] = Records.newer(map[record.id], record)
        clock.observe(record.stamp)
    }

    /// The folders that are not deleted.
    public var liveFolders: [Folder] {
        folders.values.filter { !$0.deleted }.map { record in
            Folder(id: record.id, name: record.name, parentId: record.parentId, createdAt: record.createdAt,
                   updatedAt: HlcClock.millisOf(record.stamp), colour: record.colour)
        }
    }

    /// The notebooks that are not deleted, the trashed among them.
    public var liveNotebooks: [Notebook] {
        notebooks.values.filter { !$0.deleted }.map(notebook(from:))
    }

    public func notebook(_ id: String) -> Notebook? {
        guard let record = notebooks[id], !record.deleted else { return nil }
        return notebook(from: record)
    }

    private func notebook(from record: NotebookRecord) -> Notebook {
        Notebook(
            id: record.id,
            title: record.title,
            folderId: record.folderId,
            cover: record.cover,
            paper: record.paper,
            pageSize: record.pageSize,
            favorite: record.favorite,
            createdAt: record.createdAt,
            updatedAt: record.contentAt,
            openedAt: opened[record.id] ?? record.contentAt,
            trashedAt: record.trashedAt
        )
    }

    /// A notebook's pages in order (by order key, then id), deleted ones left out.
    public func pages(_ notebookId: String) -> [Page] {
        (pages[notebookId] ?? []).filter { !$0.deleted }.map(\.page).sorted { a, b in
            let order = OrderKey.compare(a.orderKey, b.orderKey)
            return order != 0 ? order < 0 : a.id.utf8.lexicographicallyPrecedes(b.id.utf8)
        }
    }

    /// Everything on a page, live elements only, in stacking order.
    public func elements(_ pageId: String, in notebookId: String) -> [PageElement] {
        guard let dir = dirs[notebookId],
              let bytes = try? tree.read(FolderLayout.pagePath(dir, pageId)),
              let file = try? FolderFormat.decodePage(bytes) else { return [] }
        return file.elements.compactMap(\.element).sorted { $0.z < $1.z }
    }

    /// Where a stored file of a notebook is, if it is there.
    public func fileURL(_ hash: String, in notebookId: String) -> URL? {
        guard let dir = dirs[notebookId] else { return nil }
        let files = root.appendingPathComponent(dir).appendingPathComponent(FolderLayout.files)
        guard let names = try? FileManager.default.contentsOfDirectory(atPath: files.path) else { return nil }
        guard let name = names.first(where: { FolderLayout.hashOfFileName($0) == hash }) else { return nil }
        return files.appendingPathComponent(name)
    }

    // MARK: Writing folders

    public func saveFolder(_ folder: Folder) {
        folders[folder.id] = FolderRecord(
            id: folder.id, name: folder.name, parentId: folder.parentId, colour: folder.colour,
            createdAt: folder.createdAt, stamp: clock.tick()
        )
        writeLibrary()
    }

    public func deleteFolder(_ id: String) {
        guard var record = folders[id] else { return }
        record.deleted = true
        record.stamp = clock.tick()
        folders[id] = record
        writeLibrary()
    }

    private func writeLibrary() {
        let records = folders.values.sorted { $0.id.utf8.lexicographicallyPrecedes($1.id.utf8) }
        write([FolderLayout.library], FolderFormat.encodeLibrary(records))
    }

    // MARK: Writing notebooks

    /// Saves a notebook's own record, keeping its pages; makes its directory
    /// the first time, and renames it when the title no longer fits it.
    public func saveNotebook(_ notebook: Notebook) {
        let record = NotebookRecord(
            id: notebook.id, title: notebook.title, folderId: notebook.folderId, cover: notebook.cover,
            paper: notebook.paper, pageSize: notebook.pageSize, favorite: notebook.favorite,
            createdAt: notebook.createdAt, contentAt: notebook.updatedAt, trashedAt: notebook.trashedAt,
            stamp: clock.tick()
        )
        notebooks[notebook.id] = record
        placeDirectory(notebook.id, title: notebook.title)
        writeNotebook(notebook.id)
    }

    /// Notes when a notebook was opened on this device.
    public func markOpened(_ id: String, at millis: Int64) {
        opened[id] = millis
        if let bytes = try? JSONEncoder().encode(opened) { write([Self.openedFile], bytes) }
    }

    /// Deletes a notebook for good: its directory goes, its record stays as a deletion.
    public func deleteNotebookForever(_ id: String) {
        guard var record = notebooks[id] else { return }
        if let dir = dirs[id] { _ = try? tree.delete([dir]) }
        record.deleted = true
        record.stamp = clock.tick()
        notebooks[id] = record
        pages[id] = nil
        dirs[id] = nil
    }

    private func placeDirectory(_ id: String, title: String) {
        if let dir = dirs[id] {
            if FolderLayout.dirFitsTitle(dir, title) { return }
            let taken = takenNames(except: dir)
            let wanted = FolderLayout.notebookDirName(title, taken: taken)
            if (try? tree.rename([dir], newName: wanted)) == true { dirs[id] = wanted }
            return
        }
        dirs[id] = FolderLayout.notebookDirName(title, taken: takenNames(except: nil))
    }

    private func takenNames(except: String?) -> [String] {
        let listed = ((try? tree.list([])) ?? []).map(\.name)
        return (listed + Array(dirs.values)).filter { $0 != except }
    }

    private func writeNotebook(_ id: String) {
        guard let record = notebooks[id], let dir = dirs[id] else { return }
        let file = FolderFormat.NotebookFile(notebook: record, pages: pages[id] ?? [])
        write(FolderLayout.notebookPath(dir), FolderFormat.encodeNotebook(file))
    }

    // MARK: Writing pages

    public func savePage(_ page: Page) {
        var list = pages[page.notebookId] ?? []
        let record = PageRecord(page: page, stamp: clock.tick())
        if let index = list.firstIndex(where: { $0.id == page.id }) { list[index] = record } else { list.append(record) }
        pages[page.notebookId] = list
        touch(page.notebookId)
    }

    public func deletePage(_ pageId: String, in notebookId: String) {
        guard var list = pages[notebookId], let index = list.firstIndex(where: { $0.id == pageId }) else { return }
        list[index].deleted = true
        list[index].stamp = clock.tick()
        pages[notebookId] = list
        if let dir = dirs[notebookId] { _ = try? tree.delete(FolderLayout.pagePath(dir, pageId)) }
        touch(notebookId)
    }

    /// Writes everything on a page, replacing the page's file.
    public func saveElements(_ elements: [PageElement], on pageId: String, in notebookId: String) {
        guard let dir = dirs[notebookId] else { return }
        let stamp = clock.tick()
        let records = elements.map { ElementRecord(id: $0.id, pageId: pageId, stamp: stamp, element: $0) }
        do {
            let bytes = try FolderFormat.encodePage(FolderFormat.PageFile(pageId: pageId, elements: records))
            write(FolderLayout.pagePath(dir, pageId), bytes)
        } catch {
            writeFailed = true
        }
        touch(notebookId)
    }

    /// Keeps a picture or a PDF with the notebook, named by the SHA-256 of its bytes; returns the hash.
    public func storeFile(_ data: Data, mime: String?, in notebookId: String) -> String? {
        guard let dir = dirs[notebookId] else { return nil }
        let hash = SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined()
        if fileURL(hash, in: notebookId) == nil {
            write([dir, FolderLayout.files, FolderLayout.fileName(hash, mime: mime)], data)
        }
        return hash
    }

    /// The notebook's ink or pages changed now: its record says so, and its file is written again.
    private func touch(_ notebookId: String) {
        guard var record = notebooks[notebookId] else { return }
        record.contentAt = HlcClock.systemMillis()
        record.stamp = clock.tick()
        notebooks[notebookId] = record
        writeNotebook(notebookId)
    }

    private func write(_ path: [String], _ bytes: Data) {
        do {
            try tree.write(path, bytes)
        } catch {
            writeFailed = true
        }
    }
}
