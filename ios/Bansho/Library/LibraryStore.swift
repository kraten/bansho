import BanshoModel
import Foundation
import Observation
import SwiftUI
import os

// The library's notebooks and folders, and everything done to them, as
// Android's LibraryRepository and LibraryViewModel do it: titles cleaned the
// same way, the trash emptied of what has sat there 30 days, a notebook
// restored into its folder only while that folder is still there, a deleted
// folder's contents moving up to its parent, a copy made beside the original.

/// A notebook as the library shows it: its own row, how long it runs, and
/// when it was last written in. Android's `NotebookSummary`.
struct NotebookSummary: Identifiable, Equatable, Sendable {
    var notebook: Notebook
    var pageCount: Int
    var firstPageId: String?
    /// When ink or pages last changed, in wall-clock milliseconds.
    var contentAt: Int64

    var id: String { notebook.id }
}

/// Everything the library holds, as storage hands it over.
struct LibraryContents: Sendable {
    var notebooks: [NotebookSummary]
    var folders: [Folder]

    static let empty = LibraryContents(notebooks: [], folders: [])
}

/// Where the library is kept. The store changes its own copy first and then
/// tells storage, so the screen never waits.
@MainActor
protocol LibraryPersistence: AnyObject {
    /// Every notebook, those in the trash included, and every folder.
    func load() throws -> LibraryContents
    /// Writes a notebook's own row (and when it was last written in). A
    /// notebook storage has not seen before starts with one blank page of its
    /// paper and size.
    func saveNotebook(_ notebook: NotebookSummary) throws
    /// Writes a new notebook whose pages stand on the pages of a PDF, and keeps a copy of the PDF with it.
    func importNotebook(_ notebook: NotebookSummary, pages: [Page], pdf: PdfImporter.Taken) throws
    /// Writes the whole list of folders; one missing from it is deleted.
    func saveFolders(_ folders: [Folder]) throws
    /// Removes a notebook for good, its pages and ink with it.
    func deleteNotebook(id: String) throws
    /// Writes `copy` as a new notebook holding a full copy of the pages and ink of `sourceId`, under new ids.
    func duplicateNotebook(_ sourceId: String, as copy: NotebookSummary) throws
}

/// The library kept in memory only: for snapshots, previews, and until the
/// app keeps its notebooks on the device.
@MainActor
final class InMemoryLibraryPersistence: LibraryPersistence {
    private(set) var contents: LibraryContents

    init(_ contents: LibraryContents = .empty) {
        self.contents = contents
    }

    func load() throws -> LibraryContents { contents }

    func saveNotebook(_ notebook: NotebookSummary) throws {
        if let index = contents.notebooks.firstIndex(where: { $0.id == notebook.id }) {
            contents.notebooks[index] = notebook
        } else {
            contents.notebooks.append(notebook)
        }
    }

    func importNotebook(_ notebook: NotebookSummary, pages: [Page], pdf: PdfImporter.Taken) throws {
        try saveNotebook(notebook)
    }

    func saveFolders(_ folders: [Folder]) throws {
        contents.folders = folders
    }

    func deleteNotebook(id: String) throws {
        contents.notebooks.removeAll { $0.id == id }
    }

    func duplicateNotebook(_ sourceId: String, as copy: NotebookSummary) throws {
        try saveNotebook(copy)
    }
}

/// The three views of the library.
enum LibrarySection: CaseIterable, Sendable {
    case notebooks
    case favourites
    case trash
}

/// The order notebooks stand in.
enum LibrarySort: String, CaseIterable, Sendable {
    case recent
    case name
    case created
}

/// Whether the app is light or dark, as chosen in the library's menu.
enum Appearance: String, CaseIterable, Sendable {
    /// As the system is set, and changing when it does.
    case system
    case light
    case dark

    /// The scheme to put in force at the root, or nil to follow the system.
    var scheme: ColorScheme? {
        switch self {
        case .system: nil
        case .light: .light
        case .dark: .dark
        }
    }
}

/// What a new notebook starts as, and how the shelf is sorted: remembered from last time.
struct LibraryPrefs: Equatable, Sendable {
    var sort: LibrarySort = .recent
    var paper: Paper = .default
    var landscape = false
    var letterSize = false
    var cover = 0
}

/// A folder on the shelf, and what it holds.
struct FolderItem: Identifiable, Equatable, Sendable {
    var folder: Folder
    /// How many notebooks stand directly in the folder.
    var notebookCount: Int
    /// When a notebook in the folder was last written in, or, for a folder that holds none, when it last changed.
    var changedAt: Int64
    /// How many folders stand directly in the folder.
    var folderCount: Int

    var id: String { folder.id }
}

/// One folder in the tree of every folder, and how deep it lies: 0 at the top of the library.
struct FolderNode: Equatable, Sendable {
    var folder: Folder
    var depth: Int
}

/// What the library shows: Android's `LibraryUiState`, worked out from
/// everything stored and the view in force.
struct LibraryShelf: Equatable, Sendable {
    var loading = true
    var section: LibrarySection = .notebooks
    /// Folders from the top of the library down to the open one. Empty at the top.
    var path: [Folder] = []
    var folders: [FolderItem] = []
    var notebooks: [NotebookSummary] = []
    /// Every folder, by name, for the "move to folder" list.
    var allFolders: [Folder] = []
    var query = ""
    var trashCount = 0
    /// True when the whole library holds no notebook and no folder at all.
    var libraryEmpty = false
    /// How many notebooks the library holds outside the trash, wherever they stand.
    var liveNotebooks = 0

    var currentFolder: Folder? { path.last }
    var searching: Bool { !query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
    /// True when "new notebook" and "import" make sense here.
    var canCreate: Bool { section == .notebooks && !searching }
    /// Nothing at all on show.
    var nothing: Bool { !loading && notebooks.isEmpty && folders.isEmpty }

    /// Works out what the library shows. A pure function, as Android's `buildLibraryState` is.
    static func build(
        notebooks: [NotebookSummary],
        folders: [Folder],
        sort: LibrarySort,
        section: LibrarySection,
        folderId: String?,
        query: String
    ) -> LibraryShelf {
        let trashed = notebooks.filter { $0.notebook.trashedAt != nil }
        let live = notebooks.filter { $0.notebook.trashedAt == nil }
        let byId = Dictionary(folders.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        func orTop(_ id: String?) -> String? { id.flatMap { byId[$0] != nil ? $0 : nil } }

        // Walk up from the open folder. A folder that has vanished simply drops the view back to the top.
        var path: [Folder] = []
        var cursor = folderId.flatMap { byId[$0] }
        var seen = Set<String>()
        while let folder = cursor, seen.insert(folder.id).inserted {
            path.insert(folder, at: 0)
            cursor = folder.parentId.flatMap { byId[$0] }
        }
        let current = path.last?.id

        let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
        let shown: [NotebookSummary]
        var shownFolders: [FolderItem] = []
        if section == .trash {
            shown = trashed.sorted { ($0.notebook.trashedAt ?? 0) > ($1.notebook.trashedAt ?? 0) }
        } else if !trimmed.isEmpty {
            // Search looks through the whole library, not just the open folder.
            shown = sorted(live.filter { $0.notebook.title.localizedCaseInsensitiveContains(trimmed) }, by: sort)
        } else if section == .favourites {
            shown = sorted(live.filter(\.notebook.favorite), by: sort)
        } else {
            shown = sorted(live.filter { orTop($0.notebook.folderId) == current }, by: sort)
            shownFolders = folders
                .filter { orTop($0.parentId) == current }
                .sorted { $0.name.lowercased() < $1.name.lowercased() }
                .map { folder in
                    let inside = live.filter { $0.notebook.folderId == folder.id }
                    return FolderItem(
                        folder: folder,
                        notebookCount: inside.count,
                        changedAt: inside.map(\.contentAt).max() ?? folder.updatedAt,
                        folderCount: folders.filter { $0.parentId == folder.id }.count
                    )
                }
        }
        return LibraryShelf(
            loading: false,
            section: section,
            path: section == .notebooks ? path : [],
            folders: shownFolders,
            notebooks: shown,
            allFolders: folders.sorted { $0.name.lowercased() < $1.name.lowercased() },
            query: query,
            trashCount: trashed.count,
            libraryEmpty: live.isEmpty && folders.isEmpty,
            liveNotebooks: live.count
        )
    }

    private static func sorted(_ items: [NotebookSummary], by sort: LibrarySort) -> [NotebookSummary] {
        switch sort {
        case .recent: items.sorted { $0.contentAt > $1.contentAt }
        case .name: items.sorted { $0.notebook.title.lowercased() < $1.notebook.title.lowercased() }
        case .created: items.sorted { $0.notebook.createdAt > $1.notebook.createdAt }
        }
    }
}

/// Every folder in the order a tree is read: each folder, then the folders
/// inside it, by name. A folder whose parent has gone stands at the top, and
/// so does one caught in a loop of folders inside each other, which only a
/// damaged copy of the library could hold.
func folderTree(_ folders: [Folder]) -> [FolderNode] {
    let ids = Set(folders.map(\.id))
    var inside: [String?: [Folder]] = [:]
    for folder in folders {
        let parent = folder.parentId.flatMap { ids.contains($0) ? $0 : nil }
        inside[parent, default: []].append(folder)
    }
    var out: [FolderNode] = []
    var seen = Set<String>()
    func walk(_ parent: String?, _ depth: Int) {
        for folder in (inside[parent] ?? []).sorted(by: { $0.name.lowercased() < $1.name.lowercased() }) {
            guard seen.insert(folder.id).inserted else { continue }
            out.append(FolderNode(folder: folder, depth: depth))
            walk(folder.id, depth + 1)
        }
    }
    walk(nil, 0)
    for folder in folders.sorted(by: { $0.name.lowercased() < $1.name.lowercased() }) where seen.insert(folder.id).inserted {
        out.append(FolderNode(folder: folder, depth: 0))
        walk(folder.id, 1)
    }
    return out
}

/// A folder and every folder inside it, however deep: the places that folder can never be moved into.
func folderAndInside(_ folders: [Folder], _ id: String) -> Set<String> {
    var inside: [String: [String]] = [:]
    for folder in folders {
        if let parent = folder.parentId { inside[parent, default: []].append(folder.id) }
    }
    var out = Set<String>()
    var waiting = [id]
    while let next = waiting.popLast() {
        if out.insert(next).inserted { waiting.append(contentsOf: inside[next] ?? []) }
    }
    return out
}

/// The one source of truth for the library's notebooks and folders, and the
/// view of them on screen.
@MainActor
@Observable
final class LibraryStore {
    /// Every notebook, those in the trash included.
    private(set) var notebooks: [NotebookSummary] = []
    private(set) var folders: [Folder] = []
    private(set) var loaded = false

    /// The view of the library in force.
    private(set) var section: LibrarySection = .notebooks
    private(set) var folderId: String?
    private(set) var query = ""

    private(set) var prefs: LibraryPrefs
    private(set) var appearance: Appearance

    /// A PDF is being brought in.
    private(set) var importing = false
    /// Why the last PDF did not come in, until that has been read.
    var importFailure: PdfImporter.Failure?

    @ObservationIgnored private let persistence: any LibraryPersistence
    @ObservationIgnored private let defaults: UserDefaults?
    @ObservationIgnored private let clock: () -> Int64
    @ObservationIgnored private let log = Logger(subsystem: "app.bansho", category: "library")

    /// Names are at most this long.
    static let maxTitleLength = 120
    /// How long a notebook stays in the trash before it goes for good.
    static let trashRetentionMillis: Int64 = 30 * 24 * 60 * 60 * 1000

    /// - Parameters:
    ///   - defaults: where the sort, the last new notebook's choices and the
    ///     appearance are kept, or nil to keep them only while the store lives.
    ///   - clock: the time now, in wall-clock milliseconds.
    init(
        persistence: any LibraryPersistence,
        defaults: UserDefaults? = .standard,
        clock: @escaping () -> Int64 = { Int64((Date().timeIntervalSince1970 * 1000).rounded()) }
    ) {
        self.persistence = persistence
        self.defaults = defaults
        self.clock = clock
        prefs = Self.readPrefs(defaults)
        appearance = defaults?.string(forKey: Keys.appearance).flatMap(Appearance.init(rawValue:)) ?? .system
    }

    /// What the library shows now.
    var shelf: LibraryShelf {
        guard loaded else { return LibraryShelf() }
        return LibraryShelf.build(
            notebooks: notebooks,
            folders: folders,
            sort: prefs.sort,
            section: section,
            folderId: folderId,
            query: query
        )
    }

    /// Reads everything from storage, then lets go of what has sat in the trash too long.
    func load() {
        do {
            let contents = try persistence.load()
            notebooks = contents.notebooks
            folders = contents.folders
        } catch {
            log.error("Could not read the library: \(error.localizedDescription)")
        }
        loaded = true
        expireTrash()
    }

    func notebook(_ id: String) -> NotebookSummary? { notebooks.first { $0.id == id } }

    func folder(_ id: String) -> Folder? { folders.first { $0.id == id } }

    // MARK: The view

    func showSection(_ section: LibrarySection) {
        self.section = section
        query = ""
    }

    func openFolder(_ id: String?) {
        folderId = id
        section = .notebooks
        query = ""
    }

    /// Steps back: out of a search, then out of favourites or the trash, then
    /// up out of the open folder. False when already at the top.
    @discardableResult
    func goUp() -> Bool {
        let now = shelf
        if now.searching {
            query = ""
        } else if section != .notebooks {
            section = .notebooks
        } else if let current = now.currentFolder {
            folderId = current.parentId
        } else {
            return false
        }
        return true
    }

    func search(_ query: String) {
        self.query = query
    }

    func setSort(_ sort: LibrarySort) {
        prefs.sort = sort
        writePrefs()
    }

    func setAppearance(_ appearance: Appearance) {
        self.appearance = appearance
        defaults?.set(appearance.rawValue, forKey: Keys.appearance)
    }

    // MARK: Notebooks

    /// Starts a notebook in the open folder, remembers the choices for next
    /// time, and returns its id.
    @discardableResult
    func createNotebook(title: String, paper: Paper, landscape: Bool, letterSize: Bool, cover: Int) -> String {
        let now = clock()
        let base: PageSize = letterSize ? .letter : .a4
        let notebook = NotebookSummary(
            notebook: Notebook(
                id: Ids.next(nowMillis: now),
                title: Self.cleanTitle(title, fallback: S.untitled),
                folderId: shelf.currentFolder?.id,
                cover: cover,
                paper: paper,
                pageSize: landscape ? base.rotated() : base,
                favorite: false,
                createdAt: now,
                updatedAt: now,
                openedAt: now,
                trashedAt: nil
            ),
            pageCount: 1,
            firstPageId: nil,
            contentAt: now
        )
        notebooks.append(notebook)
        save(notebook)
        prefs.paper = paper
        prefs.landscape = landscape
        prefs.letterSize = letterSize
        prefs.cover = cover
        writePrefs()
        return notebook.id
    }

    /// Brings in a PDF as a notebook in the open folder, named after the file,
    /// with a page of plain white paper for each page of the PDF. Returns the
    /// notebook's id, or nil when it did not come in, and `importFailure` says why.
    func importPdf(_ url: URL) async -> String? {
        if importing { return nil }
        importing = true
        importFailure = nil
        defer { importing = false }
        let folderId = shelf.currentFolder?.id
        let cover = prefs.cover
        do {
            let pdf = try await PdfImporter.take(url).get()
            defer { try? FileManager.default.removeItem(at: pdf.file) }
            let now = clock()
            let paper = Paper(template: .blank, tone: .white)
            let id = Ids.next(nowMillis: now)
            var key = OrderKey.first
            var pages: [Page] = []
            for (index, size) in pdf.sizes.enumerated() {
                if index > 0 { key = try OrderKey.after(key) }
                pages.append(Page(id: Ids.next(nowMillis: now), notebookId: id, orderKey: key, size: size, paper: paper, pdf: PdfRef(blobHash: pdf.hash, pageIndex: index)))
            }
            let notebook = NotebookSummary(
                notebook: Notebook(
                    id: id, title: Self.cleanTitle(pdf.name ?? "", fallback: S.untitled), folderId: folderId, cover: cover, paper: paper,
                    pageSize: pages[0].size, favorite: false, createdAt: now, updatedAt: now, openedAt: now, trashedAt: nil
                ),
                pageCount: pages.count,
                firstPageId: pages[0].id,
                contentAt: now
            )
            try persistence.importNotebook(notebook, pages: pages, pdf: pdf)
            notebooks.append(notebook)
            return id
        } catch {
            log.error("Could not bring in a PDF: \(error.localizedDescription)")
            importFailure = error as? PdfImporter.Failure ?? .unreadable
            return nil
        }
    }

    #if DEBUG
    /// Shows a PDF as being brought in, or as one that could not be, for a picture of it.
    func stage(importing: Bool = false, failure: PdfImporter.Failure? = nil) {
        self.importing = importing
        importFailure = failure
    }
    #endif

    func rename(_ id: String, to title: String) {
        edit(id) { $0.title = Self.cleanTitle(title, fallback: S.untitled) }
    }

    func setFavourite(_ id: String, _ favourite: Bool) {
        edit(id) { $0.favorite = favourite }
    }

    func setCover(_ id: String, _ cover: Int) {
        edit(id) { $0.cover = cover }
    }

    func move(_ id: String, to folderId: String?) {
        edit(id) { $0.folderId = folderId }
    }

    func trash(_ id: String) {
        let now = clock()
        edit(id) { $0.trashedAt = now }
    }

    func restore(_ id: String) {
        let folders = Set(self.folders.map(\.id))
        edit(id) { notebook in
            notebook.trashedAt = nil
            // If the folder it lived in has since been deleted, it returns to the top level.
            if let folder = notebook.folderId, !folders.contains(folder) { notebook.folderId = nil }
        }
    }

    /// Notes that a notebook was opened just now.
    func markOpened(_ id: String) {
        // Opening is not an edit: the notebook's row keeps its time of change.
        guard let index = notebooks.firstIndex(where: { $0.id == id }) else { return }
        notebooks[index].notebook.openedAt = clock()
        save(notebooks[index])
    }

    /// Removes a notebook for good. Its pages and ink go with it.
    func deleteForever(_ id: String) {
        guard notebooks.contains(where: { $0.id == id }) else { return }
        notebooks.removeAll { $0.id == id }
        attempt { try persistence.deleteNotebook(id: id) }
    }

    func emptyTrash() {
        for notebook in notebooks where notebook.notebook.trashedAt != nil {
            deleteForever(notebook.id)
        }
    }

    /// Deletes notebooks that have sat in the trash longer than `retention`.
    func expireTrash(retention: Int64 = LibraryStore.trashRetentionMillis) {
        let cutoff = clock() - retention
        for notebook in notebooks where (notebook.notebook.trashedAt ?? .max) < cutoff {
            deleteForever(notebook.id)
        }
    }

    /// A full copy, the same pages and ink under new ids, placed beside the original. Returns its id.
    @discardableResult
    func duplicate(_ id: String, title: String) -> String? {
        guard let source = notebook(id) else { return nil }
        let now = clock()
        var copy = source
        copy.notebook.id = Ids.next(nowMillis: now)
        copy.notebook.title = Self.cleanTitle(title, fallback: S.untitled)
        copy.notebook.favorite = false
        copy.notebook.createdAt = now
        copy.notebook.updatedAt = now
        copy.notebook.openedAt = now
        copy.notebook.trashedAt = nil
        copy.contentAt = now
        copy.firstPageId = nil
        notebooks.append(copy)
        attempt { try persistence.duplicateNotebook(id, as: copy) }
        return copy.id
    }

    // MARK: Folders

    /// Makes a folder in the open folder and returns its id.
    @discardableResult
    func createFolder(name: String) -> String {
        let now = clock()
        let folder = Folder(
            id: Ids.next(nowMillis: now),
            name: Self.cleanTitle(name, fallback: S.folderDefaultName),
            parentId: shelf.currentFolder?.id,
            createdAt: now,
            updatedAt: now
        )
        folders.append(folder)
        saveFolders()
        return folder.id
    }

    func renameFolder(_ id: String, to name: String) {
        editFolder(id) { $0.name = Self.cleanTitle(name, fallback: S.folderDefaultName) }
    }

    /// Paints a folder one of the folder colours, or, given `Folder.autoColour`, hands the choice back to its id.
    func setFolderColour(_ id: String, _ colour: Int) {
        editFolder(id) { $0.colour = max(colour, Folder.autoColour) }
    }

    /// Moves a folder, and everything in it, into another folder, or to the
    /// top of the library when `parentId` is nil. A folder never goes into
    /// itself or into a folder inside it, and never into a folder that is not
    /// there: such a move is refused, and false returned.
    @discardableResult
    func moveFolder(_ id: String, to parentId: String?) -> Bool {
        guard let folder = folder(id) else { return false }
        if let parentId {
            let byId = Dictionary(folders.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
            guard byId[parentId] != nil else { return false }
            // Walk up from where it would go. Meeting the folder itself on the way means a loop.
            var cursor: String? = parentId
            var seen = Set<String>()
            while let at = cursor, seen.insert(at).inserted {
                if at == id { return false }
                cursor = byId[at]?.parentId
            }
        }
        if folder.parentId != parentId {
            editFolder(id) { $0.parentId = parentId }
        }
        return true
    }

    /// Deletes a folder without deleting anything inside it: its notebooks and folders move up to its parent.
    func deleteFolder(_ id: String) {
        guard let folder = folder(id) else { return }
        for notebook in notebooks where notebook.notebook.folderId == id {
            edit(notebook.id) { $0.folderId = folder.parentId }
        }
        let now = clock()
        for index in folders.indices where folders[index].parentId == id {
            folders[index].parentId = folder.parentId
            folders[index].updatedAt = now
        }
        folders.removeAll { $0.id == id }
        saveFolders()
    }

    // MARK: Names

    /// Trims, strips control characters and caps the length of a name.
    static func cleanTitle(_ raw: String, fallback: String) -> String {
        let kept = String(String.UnicodeScalarView(raw.unicodeScalars.filter { !isControl($0) }))
        let trimmed = kept.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleaned = String(trimmed.utf16.count > maxTitleLength ? prefixUTF16(trimmed, maxTitleLength) : trimmed)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        return cleaned.isEmpty ? fallback : cleaned
    }

    /// Java's `isISOControl`: U+0000 to U+001F and U+007F to U+009F.
    private static func isControl(_ scalar: Unicode.Scalar) -> Bool {
        scalar.value <= 0x1F || (0x7F...0x9F).contains(scalar.value)
    }

    /// The first `count` UTF-16 units, as Kotlin's `take` counts, never splitting a character.
    private static func prefixUTF16(_ text: String, _ count: Int) -> String {
        var out = ""
        var used = 0
        for character in text {
            let size = character.utf16.count
            if used + size > count { break }
            out.append(character)
            used += size
        }
        return out
    }

    // MARK: Keeping

    private func edit(_ id: String, _ change: (inout Notebook) -> Void) {
        guard let index = notebooks.firstIndex(where: { $0.id == id }) else { return }
        change(&notebooks[index].notebook)
        notebooks[index].notebook.updatedAt = clock()
        save(notebooks[index])
    }

    private func editFolder(_ id: String, _ change: (inout Folder) -> Void) {
        guard let index = folders.firstIndex(where: { $0.id == id }) else { return }
        change(&folders[index])
        folders[index].updatedAt = clock()
        saveFolders()
    }

    private func save(_ notebook: NotebookSummary) {
        attempt { try persistence.saveNotebook(notebook) }
    }

    private func saveFolders() {
        attempt { try persistence.saveFolders(folders) }
    }

    /// Storage failing is logged; the library on screen stays as it is, and the next change tries again.
    private func attempt(_ work: () throws -> Void) {
        do {
            try work()
        } catch {
            log.error("Could not save the library: \(error.localizedDescription)")
        }
    }

    private enum Keys {
        static let appearance = "appearance"
        static let sort = "library.sort"
        static let template = "library.paper.template"
        static let tone = "library.paper.tone"
        static let landscape = "library.landscape"
        static let letterSize = "library.letterSize"
        static let cover = "library.cover"
    }

    private static func readPrefs(_ defaults: UserDefaults?) -> LibraryPrefs {
        guard let defaults else { return LibraryPrefs() }
        var prefs = LibraryPrefs()
        prefs.sort = defaults.string(forKey: Keys.sort).flatMap(LibrarySort.init(rawValue:)) ?? .recent
        if let template = defaults.string(forKey: Keys.template), let tone = defaults.string(forKey: Keys.tone) {
            prefs.paper = Paper(template: .from(id: template), tone: .from(id: tone))
        }
        prefs.landscape = defaults.bool(forKey: Keys.landscape)
        prefs.letterSize = defaults.bool(forKey: Keys.letterSize)
        prefs.cover = floorMod(defaults.integer(forKey: Keys.cover), coverColors.count)
        return prefs
    }

    private func writePrefs() {
        guard let defaults else { return }
        let prefs = prefs
        SyncedSettings.recording(defaults) { Self.writePrefs(prefs, to: defaults) }
    }

    /// Writes the library's choices under the names the settings that sync read them by.
    static func writePrefs(_ prefs: LibraryPrefs, to defaults: UserDefaults) {
        defaults.set(prefs.sort.rawValue, forKey: Keys.sort)
        defaults.set(prefs.paper.template.id, forKey: Keys.template)
        defaults.set(prefs.paper.tone.id, forKey: Keys.tone)
        defaults.set(prefs.landscape, forKey: Keys.landscape)
        defaults.set(prefs.letterSize, forKey: Keys.letterSize)
        defaults.set(prefs.cover, forKey: Keys.cover)
    }

    /// Reads the library's choices again, after another device changed them.
    func reloadPrefs() {
        prefs = Self.readPrefs(defaults)
    }
}
