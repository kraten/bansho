import CryptoKit
import Foundation

/// A library as a device keeps it, in exactly the files of the
/// linked-folder format (`docs/spec/folder-format.md`), so a
/// library written here reads on Android, in the connector for Claude and on
/// the web, and syncs (`docs/spec/sync-format.md`).
///
/// ```
/// bansho.json                     the library's folders
/// Organic Chemistry.bansho/       one directory per notebook
///     notebook.json               the notebook and its pages
///     pages/<page id>.json        what is on each page
///     files/<sha-256>.<ext>       pictures and PDFs the pages use
/// ```
///
/// Every row (folder, notebook, page, each thing on a page, each setting
/// that syncs) carries the clock stamp of its last change, as Android's
/// rows do, and a deletion is kept as a record, so an older copy arriving
/// later by sync cannot bring a deleted thing back. A row made or changed
/// here and not yet sent carries no `by`; sending it gives it this device's
/// id. When ink changes, the notebook's time of change moves but its stamp
/// does not, so ink written on one device never undoes a rename made on
/// another.
///
/// What only this device needs is kept beside the library in files whose
/// names start with a dot, which readers skip: when notebooks were opened,
/// the settings that sync, the rows of notebooks that have no directory
/// (deleted ones, and those still on their way), and what is left to send.
public final class DeviceLibrary {
    public let root: URL
    let tree: FileTree
    let clock: HlcClock
    let wallClock: @Sendable () -> Int64
    public internal(set) var folders: [String: FolderRecord] = [:]
    /// Every notebook's row, deleted ones too.
    public internal(set) var notebooks: [String: NotebookRecord] = [:]
    /// Each notebook's pages, deleted ones too, by notebook id.
    var pages: [String: [PageRecord]] = [:]
    /// The notebook each page belongs to.
    var pageOwner: [String: String] = [:]
    /// The directory each live notebook lives in, by its id.
    var dirs: [String: String] = [:]
    var opened: [String: Int64] = [:]
    var settings: [String: SettingRecord] = [:]
    /// Element records of pages that have no page file to live in: their
    /// notebook was deleted, or has not arrived yet.
    var detachedElements: [String: [ElementRecord]] = [:]
    /// Pages whose element records may include some not sent yet.
    var pagesToSend: Set<String> = []
    /// Every row goes out again with the next sync: the store is new to this device.
    var resending = false
    /// Recently read page files, by page id.
    var pageCache: [String: [ElementRecord]] = [:]
    var pageCacheOrder: [String] = []
    /// The stored files each page file names, as of when the file was last read.
    var fileRefs: [String: (modified: Date, hashes: Set<String>)] = [:]
    /// Where each stored file is, in any notebook, once looked for.
    var fileIndex: [String: URL]?
    /// True when a file could not be written; the editor says so.
    public internal(set) var writeFailed = false
    /// Called after every change made on this device, so sync can follow.
    public var onChange: (() -> Void)?

    public static let openedFile = ".opened.json"
    static let settingsFile = ".settings.json"
    static let detachedFile = ".detached.json"
    static let syncFile = ".sync.json"
    static let pageCacheSize = 12

    public init(root: URL, wallClock: @escaping @Sendable () -> Int64 = HlcClock.systemMillis) {
        self.root = root
        self.wallClock = wallClock
        try? FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        tree = FileTree(root: root)
        clock = HlcClock(wallClock: wallClock)
        load()
    }

    // MARK: Reading

    /// Reads the whole library: the folders, every notebook's record and pages, and what only this device keeps.
    public func load() {
        folders = [:]
        notebooks = [:]
        pages = [:]
        pageOwner = [:]
        dirs = [:]
        settings = [:]
        detachedElements = [:]
        pageCache = [:]
        pageCacheOrder = []
        fileIndex = nil
        if let bytes = try? tree.read([FolderLayout.library]), let records = try? FolderFormat.decodeLibrary(bytes) {
            for record in records {
                folders[record.id] = Records.newer(folders[record.id], record)
                clock.observe(record.stamp)
            }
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
            for page in file.pages { clock.observe(page.stamp) }
        }
        if let bytes = try? tree.read([Self.detachedFile]), let kept = try? FolderFormat.decodeChanges(bytes) {
            for record in kept.notebooks where dirs[record.id] == nil {
                notebooks[record.id] = Records.newer(notebooks[record.id], record)
                clock.observe(record.stamp)
            }
            for record in kept.pages where dirs[record.page.notebookId] == nil {
                var list = pages[record.page.notebookId] ?? []
                if let index = list.firstIndex(where: { $0.id == record.id }) {
                    list[index] = Records.newer(list[index], record)
                } else {
                    list.append(record)
                }
                pages[record.page.notebookId] = list
                clock.observe(record.stamp)
            }
            for record in kept.elements {
                detachedElements[record.pageId, default: []].append(record)
                clock.observe(record.stamp)
            }
        }
        for (notebookId, list) in pages {
            for page in list { pageOwner[page.id] = notebookId }
        }
        if let bytes = try? tree.read([Self.settingsFile]), let kept = try? FolderFormat.decodeChanges(bytes) {
            for record in kept.settings {
                settings[record.key] = Records.newer(settings[record.key], record)
                clock.observe(record.stamp)
            }
        }
        if let bytes = try? tree.read([Self.syncFile]), let state = try? JSONDecoder().decode(SyncState.self, from: bytes) {
            clock.observe(state.latest)
            pagesToSend = Set(state.pagesToSend)
            resending = state.resending
        } else if !pageOwner.isEmpty {
            // A library kept from before sync: none of its ink has been sent, so every page may hold some.
            pagesToSend = Set(pageOwner.keys)
            writeSyncState()
        }
        if let bytes = try? tree.read([Self.openedFile]),
           let saved = try? JSONDecoder().decode([String: Int64].self, from: bytes) {
            opened = saved
        }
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
        notebooks.values.filter { !$0.deleted && dirs[$0.id] != nil }.map(notebook(from:))
    }

    public func notebook(_ id: String) -> Notebook? {
        guard let record = notebooks[id], !record.deleted, dirs[id] != nil else { return nil }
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
        guard pageOwner[pageId] == notebookId || pageOwner[pageId] == nil else { return [] }
        return records(onPage: pageId).compactMap(\.element).sorted { $0.z < $1.z }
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
        changed()
    }

    public func deleteFolder(_ id: String) {
        guard var record = folders[id] else { return }
        record.deleted = true
        record.stamp = clock.tick()
        record.origin = ""
        folders[id] = record
        writeLibrary()
        changed()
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
        let wasDetached = dirs[notebook.id] == nil
        attach(notebook.id)
        writeNotebook(notebook.id)
        if wasDetached { writeDetached() }
        writeSyncState()
        changed()
    }

    /// Adds a notebook together with all its pages and the file they use,
    /// copied from `file`, so one of thousands of pages is written once and is
    /// never there half made. False, with nothing left behind, when it could
    /// not be kept.
    public func addNotebook(_ notebook: Notebook, pages added: [Page], file: URL, hash: String, mime: String) -> Bool {
        guard notebooks[notebook.id] == nil else { return false }
        let id = notebook.id
        notebooks[id] = NotebookRecord(
            id: id, title: notebook.title, folderId: notebook.folderId, cover: notebook.cover,
            paper: notebook.paper, pageSize: notebook.pageSize, favorite: notebook.favorite,
            createdAt: notebook.createdAt, contentAt: notebook.updatedAt, trashedAt: notebook.trashedAt,
            stamp: clock.tick()
        )
        let records = added.map { PageRecord(page: $0, stamp: clock.tick()) }
        placeDirectory(id, title: notebook.title)
        guard let record = notebooks[id], let dir = dirs[id] else { return false }
        do {
            try tree.copyFrom([dir, FolderLayout.files, FolderLayout.fileName(hash, mime: mime)], source: file)
            try tree.write(FolderLayout.notebookPath(dir), FolderFormat.encodeNotebook(FolderFormat.NotebookFile(notebook: record, pages: records)))
        } catch {
            _ = try? tree.delete([dir])
            dirs[id] = nil
            notebooks[id] = nil
            return false
        }
        pages[id] = records
        for page in added { pageOwner[page.id] = id }
        fileIndex = nil
        markOpened(id, at: notebook.openedAt)
        writeSyncState()
        changed()
        return true
    }

    /// Notes when a notebook was opened on this device.
    public func markOpened(_ id: String, at millis: Int64) {
        opened[id] = millis
        if let bytes = try? JSONEncoder().encode(opened) { write([Self.openedFile], bytes) }
    }

    /// Deletes a notebook for good: its directory goes, and its record, its
    /// pages and everything on them stay as deletions, as Android's
    /// `deleteNotebookForever` leaves them.
    public func deleteNotebookForever(_ id: String) {
        guard var record = notebooks[id] else { return }
        record.deleted = true
        record.stamp = clock.tick()
        record.origin = ""
        notebooks[id] = record
        let pagesStamp = clock.tick()
        var list = pages[id] ?? []
        for index in list.indices where !list[index].deleted {
            list[index].deleted = true
            list[index].stamp = pagesStamp
            list[index].origin = ""
        }
        pages[id] = list
        detach(id)
        let elementsStamp = clock.tick()
        for page in list {
            guard var records = detachedElements[page.id] else { continue }
            var touched = false
            for index in records.indices where records[index].element != nil {
                records[index] = ElementRecord(id: records[index].id, pageId: page.id, stamp: elementsStamp, element: nil)
                touched = true
            }
            detachedElements[page.id] = records
            if touched { pagesToSend.insert(page.id) }
        }
        writeDetached()
        writeSyncState()
        changed()
    }

    // MARK: Writing pages

    public func savePage(_ page: Page) {
        var list = pages[page.notebookId] ?? []
        let record = PageRecord(page: page, stamp: clock.tick())
        if let index = list.firstIndex(where: { $0.id == page.id }) { list[index] = record } else { list.append(record) }
        pages[page.notebookId] = list
        pageOwner[page.id] = page.notebookId
        if dirs[page.notebookId] != nil {
            if detachedElements[page.id] != nil { placeDetached(page.id) }
            touch(page.notebookId)
        } else {
            writeDetached()
        }
        writeSyncState()
        changed()
    }

    /// Deletes a page. What is on it stays, so the deletion can be undone, as on Android.
    public func deletePage(_ pageId: String, in notebookId: String) {
        guard var list = pages[notebookId], let index = list.firstIndex(where: { $0.id == pageId }) else { return }
        list[index].deleted = true
        list[index].stamp = clock.tick()
        list[index].origin = ""
        pages[notebookId] = list
        if dirs[notebookId] != nil { touch(notebookId) } else { writeDetached() }
        writeSyncState()
        changed()
    }

    /// Makes a page hold exactly `elements`: each one that changed gets a new
    /// stamp, each one no longer there becomes a deletion, and the rest keep
    /// their stamps.
    public func saveElements(_ elements: [PageElement], on pageId: String, in notebookId: String) {
        let wanted = Set(elements.map(\.id))
        let removed = records(onPage: pageId).filter { $0.element != nil && !wanted.contains($0.id) }.map(\.id)
        applyEdit(removed: removed, saved: elements, on: pageId, in: notebookId)
    }

    /// One edit to a page's ink, as Android's `applyEdit`: the `removed` ids
    /// become deletions and the `saved` elements are written. An element
    /// saved exactly as it is held keeps its stamp. Anything else on the page,
    /// such as what another device added since the page was read, is left alone.
    public func applyEdit(removed: [String], saved: [PageElement], on pageId: String, in notebookId: String) {
        guard dirs[notebookId] != nil else { return }
        if pageOwner[pageId] == nil { pageOwner[pageId] = notebookId }
        var list = records(onPage: pageId)
        var index: [String: Int] = [:]
        for (at, record) in list.enumerated() { index[record.id] = at }
        var changedAny = false
        let gone = Set(removed)
        if !gone.isEmpty {
            let stamp = clock.tick()
            for id in removed {
                guard let at = index[id], list[at].element != nil else { continue }
                list[at] = ElementRecord(id: id, pageId: pageId, stamp: stamp, element: nil)
                changedAny = true
            }
        }
        if !saved.isEmpty {
            let stamp = clock.tick()
            for element in saved where !gone.contains(element.id) {
                if let at = index[element.id] {
                    if list[at].element == element { continue }
                    list[at] = ElementRecord(id: element.id, pageId: pageId, stamp: stamp, element: element)
                } else {
                    index[element.id] = list.count
                    list.append(ElementRecord(id: element.id, pageId: pageId, stamp: stamp, element: element))
                }
                changedAny = true
            }
        }
        guard changedAny else { return }
        writePage(pageId, list)
        pagesToSend.insert(pageId)
        touch(notebookId)
        writeSyncState()
        changed()
    }

    /// Keeps a picture or a PDF with the notebook, named by the SHA-256 of its bytes; returns the hash.
    public func storeFile(_ data: Data, mime: String?, in notebookId: String) -> String? {
        guard let dir = dirs[notebookId] else { return nil }
        let hash = SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined()
        if fileURL(hash, in: notebookId) == nil {
            write([dir, FolderLayout.files, FolderLayout.fileName(hash, mime: mime)], data)
            fileIndex = nil
        }
        return hash
    }

    // MARK: Settings that sync

    /// Records settings the person just changed on this device, nil meaning
    /// back to the default. A value that is already recorded is left alone.
    /// Android's `SyncedSettings.record`.
    public func recordSettings(_ changes: [String: String?]) {
        var touched = false
        for (name, value) in changes.sorted(by: { $0.key < $1.key }) {
            let existing = settings[name]
            if existing == nil && value == nil { continue }
            if let existing, existing.deleted == (value == nil), existing.value == value { continue }
            settings[name] = SettingRecord(key: name, value: value, stamp: clock.tick())
            touched = true
        }
        guard touched else { return }
        writeSettings()
        writeSyncState()
        changed()
    }

    /// Records settings this device had chosen before it synced, so they reach
    /// other devices too, but stamped below any change made anywhere since.
    /// Names already recorded are left alone. Android's `SyncedSettings.seed`.
    public func seedSettings(_ values: [String: String]) {
        var touched = false
        for (name, value) in values where settings[name] == nil {
            settings[name] = SettingRecord(key: name, value: value, stamp: 1)
            touched = true
        }
        if touched { writeSettings() }
    }

    /// The values of `names` as recorded, nil for one gone back to its default or never recorded.
    public func settingValues(_ names: [String]) -> [String: String?] {
        var out: [String: String?] = [:]
        for name in names { out[name] = .some(settings[name].flatMap { $0.deleted ? nil : $0.value }) }
        return out
    }

    // MARK: Keeping things in place

    /// Gives a live notebook its directory, bringing back its pages and
    /// everything on them if it had none.
    func attach(_ id: String) {
        guard let record = notebooks[id] else { return }
        let wasDetached = dirs[id] == nil
        placeDirectory(id, title: record.title)
        guard wasDetached else { return }
        for page in pages[id] ?? [] where detachedElements[page.id] != nil {
            placeDetached(page.id)
        }
    }

    /// Takes a notebook's directory away, keeping its pages and everything on them as detached rows.
    func detach(_ id: String) {
        guard let dir = dirs[id] else { return }
        for page in pages[id] ?? [] {
            let records = records(onPage: page.id)
            if !records.isEmpty { detachedElements[page.id] = records }
            forgetPage(page.id)
        }
        _ = try? tree.delete([dir])
        dirs[id] = nil
        fileIndex = nil
    }

    /// Moves a page's detached element records into its page file.
    func placeDetached(_ pageId: String) {
        guard let detached = detachedElements.removeValue(forKey: pageId) else { return }
        var list = records(onPage: pageId)
        merge(detached, into: &list)
        writePage(pageId, list)
    }

    /// Lays `incoming` over `list`, the newer copy of each record winning.
    func merge(_ incoming: [ElementRecord], into list: inout [ElementRecord]) {
        var index: [String: Int] = [:]
        for (at, record) in list.enumerated() { index[record.id] = at }
        for record in incoming {
            if let at = index[record.id] {
                list[at] = Records.newer(list[at], record)
            } else {
                index[record.id] = list.count
                list.append(record)
            }
        }
    }

    func placeDirectory(_ id: String, title: String) {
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

    // MARK: Page files

    /// Every element record of a page, deleted ones too: from its page file,
    /// or from the detached rows when it has none.
    func records(onPage pageId: String) -> [ElementRecord] {
        if let cached = pageCache[pageId] { return cached }
        guard let owner = pageOwner[pageId], let dir = dirs[owner] else { return detachedElements[pageId] ?? [] }
        guard let bytes = try? tree.read(FolderLayout.pagePath(dir, pageId)),
              let file = try? FolderFormat.decodePage(bytes) else { return [] }
        remember(pageId, file.elements)
        return file.elements
    }

    func writePage(_ pageId: String, _ records: [ElementRecord]) {
        guard let owner = pageOwner[pageId], let dir = dirs[owner] else {
            detachedElements[pageId] = records
            writeDetached()
            return
        }
        do {
            let bytes = try FolderFormat.encodePage(FolderFormat.PageFile(pageId: pageId, elements: records))
            write(FolderLayout.pagePath(dir, pageId), bytes)
            remember(pageId, records)
        } catch {
            writeFailed = true
        }
    }

    private func remember(_ pageId: String, _ records: [ElementRecord]) {
        pageCache[pageId] = records
        pageCacheOrder.removeAll { $0 == pageId }
        pageCacheOrder.append(pageId)
        while pageCacheOrder.count > Self.pageCacheSize {
            pageCache[pageCacheOrder.removeFirst()] = nil
        }
    }

    func forgetPage(_ pageId: String) {
        pageCache[pageId] = nil
        pageCacheOrder.removeAll { $0 == pageId }
        fileRefs[pageId] = nil
    }

    // MARK: Files of the library

    /// The notebook's ink or pages changed now: it says so, and its file is written again. Its stamp stays.
    func touch(_ notebookId: String) {
        guard var record = notebooks[notebookId] else { return }
        record.contentAt = wallClock()
        notebooks[notebookId] = record
        writeNotebook(notebookId)
    }

    func writeLibrary() {
        let records = folders.values.sorted { $0.id.utf8.lexicographicallyPrecedes($1.id.utf8) }
        write([FolderLayout.library], FolderFormat.encodeLibrary(records))
    }

    func writeNotebook(_ id: String) {
        guard let record = notebooks[id], let dir = dirs[id] else { return }
        let file = FolderFormat.NotebookFile(notebook: record, pages: pages[id] ?? [])
        write(FolderLayout.notebookPath(dir), FolderFormat.encodeNotebook(file))
    }

    /// The rows of notebooks that have no directory, and of pages that have no page file.
    func writeDetached() {
        let homeless = notebooks.values.filter { dirs[$0.id] == nil }.sorted { $0.id.utf8.lexicographicallyPrecedes($1.id.utf8) }
        let loosePages = pages.filter { dirs[$0.key] == nil }.flatMap(\.value).sorted { $0.id.utf8.lexicographicallyPrecedes($1.id.utf8) }
        let looseElements = detachedElements.keys.sorted().flatMap { detachedElements[$0] ?? [] }
        if homeless.isEmpty && loosePages.isEmpty && looseElements.isEmpty {
            _ = try? tree.delete([Self.detachedFile])
            return
        }
        let changes = FolderFormat.Changes(author: "", notebooks: homeless, pages: loosePages, elements: looseElements)
        if let bytes = try? FolderFormat.encodeChanges(changes, compact: true) { write([Self.detachedFile], bytes) }
    }

    func writeSettings() {
        let records = settings.values.sorted { $0.key.utf8.lexicographicallyPrecedes($1.key.utf8) }
        if let bytes = try? FolderFormat.encodeChanges(FolderFormat.Changes(author: "", settings: records), compact: true) {
            write([Self.settingsFile], bytes)
        }
    }

    struct SyncState: Codable {
        var latest: Int64
        var pagesToSend: [String]
        var resending: Bool
    }

    func writeSyncState() {
        let state = SyncState(latest: clock.latest, pagesToSend: pagesToSend.sorted(), resending: resending)
        if let bytes = try? JSONEncoder().encode(state) { write([Self.syncFile], bytes) }
    }

    func changed() {
        onChange?()
    }

    func write(_ path: [String], _ bytes: Data) {
        do {
            try tree.write(path, bytes)
        } catch {
            writeFailed = true
        }
    }
}
