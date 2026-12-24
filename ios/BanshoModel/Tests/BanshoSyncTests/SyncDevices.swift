import Foundation
@testable import BanshoModel
@testable import BanshoSync

/// A clock a test moves by hand.
final class TestClock: @unchecked Sendable {
    var now: Int64

    init(_ now: Int64) {
        self.now = now
    }
}

/// The same start as Android's SyncEngineTest: 2025-12-06, on the millisecond.
let syncStart: Int64 = HlcClock.millisOf(HlcClock.pack(1_765_000_000_000, 0))

/// One simulated device: a library of its own in a folder of its own, a clock
/// of its own, and the engine, syncing through whatever store the test hands it.
@MainActor
final class SyncDevice {
    let name: String
    let clock: TestClock
    let root: URL
    let library: DeviceLibrary
    let engine: SyncEngine
    var state: CloudState

    init(_ name: String, now: Int64 = syncStart, id: String = Ids.next(), appCode: Int = 1, platform: String = "test") {
        self.name = name
        clock = TestClock(now)
        root = FileManager.default.temporaryDirectory.appendingPathComponent("bansho-sync-\(UUID().uuidString)")
        let clock = clock
        library = DeviceLibrary(root: root, wallClock: { clock.now })
        let scratch = root.appendingPathComponent(".fetch")
        engine = SyncEngine(library: library, info: DeviceInfo(name: name, platform: platform, app: "1.0", appCode: appCode), scratch: { scratch }, wallClock: { clock.now })
        state = CloudState(device: id)
    }

    var now: Int64 {
        get { clock.now }
        set { clock.now = newValue }
    }

    @discardableResult
    func sync(_ store: RemoteStore, files: Bool = true, arrived: (Incoming) -> Void = { _ in }) async throws -> SyncOutcome {
        // Kept as it moves, as the app keeps it, so a sync that fails has still read what it read.
        let outcome = try await engine.sync(store: store, start: state, files: files, save: { self.state = $0 }, arrived: arrived)
        state = outcome.state
        return outcome
    }

    // MARK: What a person does, as Android's LibraryRepository and DocumentRepository do it

    @discardableResult
    func createFolder(_ name: String) -> Folder {
        let folder = Folder(id: Ids.next(nowMillis: now), name: name, parentId: nil, createdAt: now, updatedAt: now)
        library.saveFolder(folder)
        return folder
    }

    @discardableResult
    func createNotebook(_ title: String, folder: String? = nil, cover: Int = 1) -> Notebook {
        let notebook = Notebook(id: Ids.next(nowMillis: now), title: title, folderId: folder, cover: cover, paper: .default,
                                pageSize: .a4, favorite: false, createdAt: now, updatedAt: now, openedAt: now, trashedAt: nil)
        library.saveNotebook(notebook)
        library.savePage(Page(id: Ids.next(nowMillis: now), notebookId: notebook.id, orderKey: OrderKey.first, size: .a4, paper: .default, pdf: nil))
        return notebook
    }

    func renameNotebook(_ id: String, _ title: String) {
        guard var notebook = library.notebook(id) else { return }
        notebook.title = title
        library.saveNotebook(notebook)
    }

    func pages(_ notebookId: String) -> [Page] { library.pages(notebookId) }

    func elements(_ pageId: String) -> [PageElement] {
        guard let owner = library.pageOwner[pageId] else { return [] }
        return library.elements(pageId, in: owner)
    }

    /// Android's `applyEdit`: `removed` ids disappear and `saved` elements are written, page by page.
    func applyEdit(_ notebookId: String, removed: [String] = [], saved: [PageElement] = []) {
        var pagesTouched = Set(saved.map(\.pageId))
        var removedOn: [String: [String]] = [:]
        for id in removed {
            for page in library.pages[notebookId] ?? [] where library.records(onPage: page.id).contains(where: { $0.id == id }) {
                removedOn[page.id, default: []].append(id)
                pagesTouched.insert(page.id)
            }
        }
        for page in pagesTouched.sorted() {
            library.applyEdit(removed: removedOn[page] ?? [], saved: saved.filter { $0.pageId == page }, on: page, in: notebookId)
        }
    }

    func savePage(_ page: Page) { library.savePage(page) }

    func deletePage(_ page: Page) { library.deletePage(page.id, in: page.notebookId) }

    /// Everything that syncs, as text, with what only this device keeps left
    /// out: the same text Android's SyncEngineTest compares.
    func canonical() throws -> String {
        try canonicalLibrary(library, device: state.device)
    }

    func remove() {
        try? FileManager.default.removeItem(at: root)
    }
}

/// Every row a library holds, deleted ones too, each with the device that
/// made it (this one when none is named), in id order, as a set of changes.
@MainActor
func canonicalLibrary(_ library: DeviceLibrary, device: String) throws -> String {
    func mine(_ origin: String) -> String { origin.isEmpty ? device : origin }
    let elements = library.allElementPages().flatMap { library.allElements(onPage: $0) }
        .sorted { $0.id.utf8.lexicographicallyPrecedes($1.id.utf8) }
        .map { record -> ElementRecord in
            var record = record
            record.origin = mine(record.origin)
            return record
        }
    let changes = FolderFormat.Changes(
        author: "",
        folders: library.allFolders().map { var r = $0; r.origin = mine(r.origin); return r },
        notebooks: library.allNotebooks().map { var r = $0; r.contentAt = 0; r.origin = mine(r.origin); return r },
        pages: library.allPages().map { var r = $0; r.origin = mine(r.origin); return r },
        elements: elements,
        settings: library.allSettings().map { var r = $0; r.origin = mine(r.origin); return r }
    )
    return String(decoding: try FolderFormat.encodeChanges(changes), as: UTF8.self)
}

func stroke(_ pageId: String, z: Int64, id: String = Ids.next()) -> PageElement {
    .stroke(StrokeElement(
        id: id,
        pageId: pageId,
        z: z,
        brush: BrushSpec(kind: .pen, colorArgb: 0xFF1B_1C20, size: 1.4),
        points: StrokePoints(x: [10, 20], y: [10, 12], t: [0, 8])
    ))
}

func text(_ pageId: String, _ words: String, z: Int64 = 50, id: String = Ids.next()) -> PageElement {
    .text(TextElement(id: id, pageId: pageId, z: z, text: words, width: 160, height: 20, fontSize: 16, color: 0xFF1B_1C20))
}

extension PageElement {
    func moved(_ dx: Float, _ dy: Float) -> PageElement {
        withTransform(Affine(a: 1, b: 0, c: 0, d: 1, e: dx, f: dy))
    }
}

/// A store whose connection goes when one file is read or fetched.
final class BreakingStore: RemoteStore {
    private let store: MemoryStore
    private let name: String

    init(_ store: MemoryStore, at name: String) {
        self.store = store
        self.name = name
    }

    private func hold(_ asked: String) throws {
        if asked == name { throw URLError(.networkConnectionLost) }
    }

    func list() async throws -> [RemoteFile] { try await store.list() }

    func read(_ name: String) async throws -> Data {
        try hold(name)
        return try await store.read(name)
    }

    func download(_ name: String, to target: URL) async throws {
        try hold(name)
        try await store.download(name, to: target)
    }

    func write(_ name: String, _ bytes: Data) async throws { try await store.write(name, bytes) }
    func upload(_ name: String, from source: URL) async throws { try await store.upload(name, from: source) }
    func delete(_ name: String) async throws { try await store.delete(name) }
}
