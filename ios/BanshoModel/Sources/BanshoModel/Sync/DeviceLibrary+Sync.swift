import CryptoKit
import Foundation

/// What sync reads from and writes to the library on this device: Android's
/// `SyncDao` and `SyncEngine.apply`, over the files of a ``DeviceLibrary``.
extension DeviceLibrary: SyncLibrary {
    // MARK: Bringing rows in

    public func apply(_ changes: FolderFormat.Changes, device: String, fallback: String) -> Incoming {
        if changes.isEmpty { return Incoming() }
        var incoming = Incoming()
        var latest: Int64 = 0
        var changedAt: [String: Int64] = [:]
        var notebookFiles: Set<String> = []
        var libraryChanged = false
        var settingsChanged = false
        var detachedChanged = false

        func by(_ origin: String) -> String { origin.isEmpty ? fallback : origin }
        func beats(_ stamp: Int64, _ origin: String, _ current: some LibraryRecord) -> Bool {
            Records.wins(stamp: stamp, origin: by(origin), over: current.stamp, currentOrigin: current.origin.isEmpty ? device : current.origin)
        }

        for record in changes.settings {
            if let current = settings[record.key], !beats(record.stamp, record.origin, current) { continue }
            var kept = record
            kept.origin = by(record.origin)
            settings[record.key] = kept
            incoming.settings.insert(record.key)
            settingsChanged = true
            latest = max(latest, record.stamp)
        }
        for record in changes.folders {
            if let current = folders[record.id], !beats(record.stamp, record.origin, current) { continue }
            var kept = record
            kept.origin = by(record.origin)
            folders[record.id] = kept
            incoming.folders.insert(record.id)
            libraryChanged = true
            latest = max(latest, record.stamp)
        }
        for record in changes.notebooks {
            let current = notebooks[record.id]
            if let current, !beats(record.stamp, record.origin, current) { continue }
            var kept = record
            kept.origin = by(record.origin)
            // It moves up the recent list, never down.
            kept.contentAt = max(current?.contentAt ?? 0, record.contentAt)
            notebooks[record.id] = kept
            if kept.deleted {
                if dirs[record.id] != nil {
                    detach(record.id)
                }
                detachedChanged = true
                notebookFiles.remove(record.id)
            } else {
                let wasDetached = dirs[record.id] == nil
                attach(record.id)
                if wasDetached { detachedChanged = true }
                notebookFiles.insert(record.id)
            }
            incoming.notebooks.insert(record.id)
            latest = max(latest, record.stamp)
        }
        var moveIn: Set<String> = []
        for record in changes.pages {
            let owner = pageOwner[record.id]
            let current = owner.flatMap { pages[$0]?.first(where: { $0.id == record.id }) }
            if let current, !beats(record.stamp, record.origin, current) { continue }
            var kept = record
            kept.origin = by(record.origin)
            let notebook = record.page.notebookId
            if let owner, owner != notebook {
                pages[owner]?.removeAll { $0.id == record.id }
                if dirs[owner] != nil { notebookFiles.insert(owner) } else { detachedChanged = true }
            }
            var list = pages[notebook] ?? []
            if let index = list.firstIndex(where: { $0.id == record.id }) { list[index] = kept } else { list.append(kept) }
            pages[notebook] = list
            pageOwner[record.id] = notebook
            if dirs[notebook] != nil {
                notebookFiles.insert(notebook)
                if detachedElements[record.id] != nil { moveIn.insert(record.id) }
            } else {
                detachedChanged = true
            }
            incoming.notebooks.insert(notebook)
            incoming.pageLists.insert(notebook)
            changedAt[notebook] = max(changedAt[notebook] ?? 0, HlcClock.millisOf(record.stamp))
            latest = max(latest, record.stamp)
        }
        var byPage: [String: [ElementRecord]] = [:]
        var pageOrder: [String] = []
        for record in changes.elements {
            if byPage[record.pageId] == nil { pageOrder.append(record.pageId) }
            byPage[record.pageId, default: []].append(record)
        }
        for pageId in pageOrder {
            var list = records(onPage: pageId)
            let placed = pageOwner[pageId].flatMap { dirs[$0] } != nil
            var mergedDetached = false
            if placed, moveIn.contains(pageId), let detached = detachedElements.removeValue(forKey: pageId) {
                merge(detached, into: &list)
                moveIn.remove(pageId)
                detachedChanged = true
                mergedDetached = true
            }
            var index: [String: Int] = [:]
            for (at, record) in list.enumerated() { index[record.id] = at }
            var newest: Int64 = 0
            var touched = false
            for record in byPage[pageId] ?? [] {
                if let at = index[record.id], !beats(record.stamp, record.origin, list[at]) { continue }
                var kept = record
                kept.origin = by(record.origin)
                if let at = index[record.id] {
                    list[at] = kept
                } else {
                    index[record.id] = list.count
                    list.append(kept)
                }
                touched = true
                newest = max(newest, HlcClock.millisOf(record.stamp))
                latest = max(latest, record.stamp)
            }
            guard touched else {
                if mergedDetached { writePage(pageId, list) }
                continue
            }
            if placed {
                writePage(pageId, list)
            } else {
                detachedElements[pageId] = list
                detachedChanged = true
            }
            forgetFiles(pageId)
            incoming.pages.insert(pageId)
            if let owner = pageOwner[pageId] {
                incoming.notebooks.insert(owner)
                changedAt[owner] = max(changedAt[owner] ?? 0, newest)
            }
        }
        for pageId in moveIn {
            placeDetached(pageId)
            detachedChanged = true
        }
        for (notebook, time) in changedAt {
            guard var record = notebooks[notebook] else { continue }
            if time > record.contentAt {
                record.contentAt = time
                notebooks[notebook] = record
            }
            if dirs[notebook] != nil { notebookFiles.insert(notebook) }
        }
        if libraryChanged { writeLibrary() }
        for notebook in notebookFiles.sorted() { writeNotebook(notebook) }
        if detachedChanged { writeDetached() }
        if settingsChanged { writeSettings() }
        if latest > 0 { clock.observe(latest) }
        writeSyncState()
        return incoming
    }

    // MARK: Sending

    public var hasUnsent: Bool {
        if resending { return true }
        if settings.values.contains(where: { $0.origin.isEmpty }) { return true }
        if folders.values.contains(where: { $0.origin.isEmpty }) { return true }
        if notebooks.values.contains(where: { $0.origin.isEmpty }) { return true }
        if pages.values.contains(where: { $0.contains { $0.origin.isEmpty } }) { return true }
        return !pagesToSend.isEmpty
    }

    public func unsentSettings() -> [SettingRecord] {
        allSettings().filter { resending || $0.origin.isEmpty }
    }

    public func unsentFolders() -> [FolderRecord] {
        allFolders().filter { resending || $0.origin.isEmpty }
    }

    public func unsentNotebooks() -> [NotebookRecord] {
        allNotebooks().filter { resending || $0.origin.isEmpty }
    }

    public func unsentPages() -> [PageRecord] {
        allPages().filter { resending || $0.origin.isEmpty }
    }

    public func pagesWithUnsentElements() -> [String] {
        resending ? allElementPages() : pagesToSend.sorted { $0.utf8.lexicographicallyPrecedes($1.utf8) }
    }

    public func unsentElements(onPage pageId: String) -> [ElementRecord] {
        let records = allElements(onPage: pageId)
        if resending { return records }
        let unsent = records.filter { $0.origin.isEmpty }
        if unsent.isEmpty, pagesToSend.remove(pageId) != nil { writeSyncState() }
        return unsent
    }

    public func markSent(_ changes: FolderFormat.Changes, device: String) {
        var settingsChanged = false
        for record in changes.settings {
            guard var current = settings[record.key], current.stamp == record.stamp, current.origin.isEmpty else { continue }
            current.origin = device
            settings[record.key] = current
            settingsChanged = true
        }
        var libraryChanged = false
        for record in changes.folders {
            guard var current = folders[record.id], current.stamp == record.stamp, current.origin.isEmpty else { continue }
            current.origin = device
            folders[record.id] = current
            libraryChanged = true
        }
        var notebookFiles: Set<String> = []
        var detachedChanged = false
        func noteFile(_ notebook: String) {
            if dirs[notebook] != nil { notebookFiles.insert(notebook) } else { detachedChanged = true }
        }
        for record in changes.notebooks {
            guard var current = notebooks[record.id], current.stamp == record.stamp, current.origin.isEmpty else { continue }
            current.origin = device
            notebooks[record.id] = current
            noteFile(record.id)
        }
        for record in changes.pages {
            guard let owner = pageOwner[record.id], var list = pages[owner],
                  let index = list.firstIndex(where: { $0.id == record.id }),
                  list[index].stamp == record.stamp, list[index].origin.isEmpty else { continue }
            list[index].origin = device
            pages[owner] = list
            noteFile(owner)
        }
        var byPage: [String: [ElementRecord]] = [:]
        for record in changes.elements { byPage[record.pageId, default: []].append(record) }
        for (pageId, sent) in byPage {
            var list = allElements(onPage: pageId)
            var index: [String: Int] = [:]
            for (at, record) in list.enumerated() { index[record.id] = at }
            var touched = false
            for record in sent {
                guard let at = index[record.id], list[at].stamp == record.stamp, list[at].origin.isEmpty else { continue }
                list[at].origin = device
                touched = true
            }
            if touched {
                if pageOwner[pageId].flatMap({ dirs[$0] }) != nil {
                    writePage(pageId, list)
                } else {
                    detachedElements[pageId] = list
                    detachedChanged = true
                }
            }
            if !list.contains(where: { $0.origin.isEmpty }) { pagesToSend.remove(pageId) }
        }
        if settingsChanged { writeSettings() }
        if libraryChanged { writeLibrary() }
        for notebook in notebookFiles.sorted() { writeNotebook(notebook) }
        if detachedChanged { writeDetached() }
        writeSyncState()
    }

    public func finishResending() {
        guard resending else { return }
        resending = false
        writeSyncState()
    }

    public func resendAll() {
        resending = true
        writeSyncState()
    }

    // MARK: Every row

    public func allSettings() -> [SettingRecord] {
        settings.values.sorted { $0.key.utf8.lexicographicallyPrecedes($1.key.utf8) }
    }

    public func allFolders() -> [FolderRecord] {
        folders.values.sorted { $0.id.utf8.lexicographicallyPrecedes($1.id.utf8) }
    }

    public func allNotebooks() -> [NotebookRecord] {
        notebooks.values.sorted { $0.id.utf8.lexicographicallyPrecedes($1.id.utf8) }
    }

    public func allPages() -> [PageRecord] {
        pages.values.flatMap { $0 }.sorted { $0.id.utf8.lexicographicallyPrecedes($1.id.utf8) }
    }

    public func allElementPages() -> [String] {
        var ids = Set(detachedElements.keys)
        for (notebook, list) in pages where dirs[notebook] != nil {
            for page in list where !allElements(onPage: page.id).isEmpty { ids.insert(page.id) }
        }
        return ids.sorted { $0.utf8.lexicographicallyPrecedes($1.utf8) }
    }

    public func allElements(onPage pageId: String) -> [ElementRecord] {
        records(onPage: pageId)
    }

    // MARK: Stored files

    public func liveFiles() -> Set<String> {
        // Only notebooks with a directory can keep files: the rest have none to show.
        var out: Set<String> = []
        for (notebook, list) in pages where dirs[notebook] != nil {
            for page in list {
                if !page.deleted, let pdf = page.page.pdf { out.insert(pdf.blobHash) }
                out.formUnion(filesNamed(onPage: page.id))
            }
        }
        return out
    }

    public func hasFile(_ hash: String) -> Bool {
        fileURL(hash) != nil
    }

    public func fileURL(_ hash: String) -> URL? {
        if fileIndex == nil {
            var index: [String: URL] = [:]
            for notebook in dirs.keys.sorted(by: >) {
                guard let dir = dirs[notebook] else { continue }
                let files = root.appendingPathComponent(dir).appendingPathComponent(FolderLayout.files)
                for name in (try? FileManager.default.contentsOfDirectory(atPath: files.path)) ?? [] {
                    if let hash = FolderLayout.hashOfFileName(name) { index[hash] = files.appendingPathComponent(name) }
                }
            }
            fileIndex = index
        }
        guard let url = fileIndex?[hash] else { return nil }
        if FileManager.default.fileExists(atPath: url.path) { return url }
        fileIndex = nil
        return nil
    }

    @discardableResult
    public func keepFile(_ hash: String, from url: URL) -> Incoming {
        let mime = Self.sniffMime(url)
        var incoming = Incoming()
        for (notebook, dir) in dirs where fileURL(hash, in: notebook) == nil && notebookUses(notebook, hash) {
            let target = [dir, FolderLayout.files, FolderLayout.fileName(hash, mime: mime)]
            do {
                try tree.copyFrom(target, source: url)
                incoming.files[notebook] = [hash]
            } catch {
                writeFailed = true
            }
        }
        fileIndex = nil
        return incoming
    }

    /// Copies a stored file into every live notebook that uses it but lacks
    /// it, from another notebook that has it: files are kept per notebook.
    @discardableResult
    public func spreadFiles() -> Incoming {
        var incoming = Incoming()
        for hash in liveFiles() {
            guard let source = fileURL(hash) else { continue }
            incoming = incoming + keepFile(hash, from: source)
        }
        return incoming
    }

    public func nextStamp() -> Int64 {
        let stamp = clock.tick()
        writeSyncState()
        return stamp
    }

    private func notebookUses(_ notebook: String, _ hash: String) -> Bool {
        for page in pages[notebook] ?? [] {
            if !page.deleted, page.page.pdf?.blobHash == hash { return true }
            if filesNamed(onPage: page.id).contains(hash) { return true }
        }
        return false
    }

    /// The stored files live things on a page use, read again only when its page file changed.
    private func filesNamed(onPage pageId: String) -> Set<String> {
        guard let owner = pageOwner[pageId], let dir = dirs[owner] else {
            return Self.files(in: detachedElements[pageId] ?? [])
        }
        let path = root.appendingPathComponent(dir).appendingPathComponent(FolderLayout.pages).appendingPathComponent(FolderLayout.pageFileName(pageId))
        guard let modified = (try? FileManager.default.attributesOfItem(atPath: path.path))?[.modificationDate] as? Date else {
            return []
        }
        if let known = fileRefs[pageId], known.modified == modified { return known.hashes }
        let hashes = Self.files(in: records(onPage: pageId))
        fileRefs[pageId] = (modified, hashes)
        return hashes
    }

    private func forgetFiles(_ pageId: String) {
        fileRefs[pageId] = nil
    }

    private static func files(in records: [ElementRecord]) -> Set<String> {
        var out: Set<String> = []
        for record in records {
            switch record.element {
            case let .image(image)?: out.insert(image.blob)
            case let .web(web)?: if let image = web.image { out.insert(image) }
            default: break
            }
        }
        return out
    }

    /// What a stored file is, read from its first bytes, for whoever opens it later. Android's `sniffMime`.
    static func sniffMime(_ url: URL) -> String {
        guard let handle = try? FileHandle(forReadingFrom: url) else { return "application/octet-stream" }
        defer { try? handle.close() }
        let head = [UInt8]((try? handle.read(upToCount: 16)) ?? Data())
        return sniffMime(head)
    }

    static func sniffMime(_ head: [UInt8]) -> String {
        func starts(_ bytes: UInt8...) -> Bool { head.count >= bytes.count && bytes.indices.allSatisfy { head[$0] == bytes[$0] } }
        if starts(0x25, 0x50, 0x44, 0x46) { return "application/pdf" }
        if starts(0x89, 0x50, 0x4E, 0x47) { return "image/png" }
        if starts(0xFF, 0xD8, 0xFF) { return "image/jpeg" }
        if starts(0x47, 0x49, 0x46, 0x38) { return "image/gif" }
        if head.count >= 12, starts(0x52, 0x49, 0x46, 0x46), head[8] == 0x57, head[9] == 0x45, head[10] == 0x42, head[11] == 0x50 {
            return "image/webp"
        }
        return "application/octet-stream"
    }
}
