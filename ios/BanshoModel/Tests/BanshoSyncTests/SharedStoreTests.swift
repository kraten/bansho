import Foundation
import Testing
@testable import BanshoModel
@testable import BanshoSync

/// One store shared by an Android device and an iPad. Android's
/// `SharedStoreTest` writes a store with Android's own engine into
/// `docs/spec/fixtures/sync/android/`, with the library it holds as text.
/// Here an iPad reads that store, adds its own changes, and writes the store
/// as it then stands into `docs/spec/fixtures/sync/ios/`, which Android's test
/// reads back. A fixture is written when it is missing and read when it is
/// there: delete the directory to write it afresh.
@MainActor
@Suite("One store, an Android device and an iPad", .serialized)
final class SharedStoreTests {
    static let ios = "0193a000-0000-7000-8000-0000000000b1"
    static let iosReader = "0193a000-0000-7000-8000-0000000000b2"
    static let pictureHash = "4353a1de7e0dcc4e87350e22d5c9ee9f3e70e8ce9c31533ec991bee8870c4814"
    static let picture = Data([0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4])

    var devices: [SyncDevice] = []

    deinit {
        let devices = devices
        Task { @MainActor in devices.forEach { $0.remove() } }
    }

    func device(_ name: String, id: String, now: Int64 = syncStart) -> SyncDevice {
        let device = SyncDevice(name, now: now, id: id, platform: "ios")
        devices.append(device)
        return device
    }

    static func fixtures(_ file: String = #filePath) -> URL {
        var dir = URL(fileURLWithPath: file).deletingLastPathComponent()
        while !FileManager.default.fileExists(atPath: dir.appendingPathComponent("docs/spec/sync-format.md").path) {
            dir = dir.deletingLastPathComponent()
        }
        return dir.appendingPathComponent("docs/spec/fixtures/sync")
    }

    static func read(_ dir: URL) throws -> MemoryStore {
        let store = MemoryStore()
        let base = dir.standardizedFileURL.path + "/"
        let walker = FileManager.default.enumerator(at: dir, includingPropertiesForKeys: [.isRegularFileKey])
        var files: [String: Data] = [:]
        while let url = walker?.nextObject() as? URL {
            guard (try url.resourceValues(forKeys: [.isRegularFileKey])).isRegularFile == true else { continue }
            files[String(url.standardizedFileURL.path.dropFirst(base.count))] = try Data(contentsOf: url)
        }
        store.files = files
        return store
    }

    static func write(_ store: MemoryStore, to dir: URL) throws {
        for (name, bytes) in store.files {
            let url = dir.appendingPathComponent(name)
            try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
            try bytes.write(to: url)
        }
    }

    @Test("an iPad reads the store Android wrote, exactly as Android holds it")
    func iosReadsWhatAndroidWrote() async throws {
        let written = Self.fixtures().appendingPathComponent("android")
        let store = try Self.read(written.appendingPathComponent("store"))
        try #require(!store.files.isEmpty, "Android's SharedStoreTest writes this store")
        let reader = device("iPad", id: Self.iosReader)
        try await reader.sync(store)

        let expected = try String(contentsOf: written.appendingPathComponent("library.json"), encoding: .utf8)
        #expect(try reader.canonical() == expected)
        let notebook = try #require(reader.library.liveNotebooks.first)
        #expect(notebook.title == "Biology")
        let url = try #require(reader.library.fileURL(Self.pictureHash, in: notebook.id))
        #expect(try Data(contentsOf: url) == Self.picture)
        // Every kind of thing Android put on the page reads here.
        let page = try #require(reader.library.pages(notebook.id).first)
        let kinds = Set(reader.elements(page.id).map { element -> String in
            switch element {
            case .stroke: "stroke"
            case .text: "text"
            case .image: "image"
            case .sticker: "sticker"
            case .vector: "shape"
            case .web: "web"
            case .table: "table"
            }
        })
        #expect(kinds == ["stroke", "text", "image", "sticker", "shape", "web", "table"])
        #expect(reader.library.settingValues(["library.sort"]) == ["library.sort": "name"])
    }

    @Test("an iPad writes into the same store, and reads back what it wrote")
    func iosWritesIntoTheSameStore() async throws {
        let out = Self.fixtures().appendingPathComponent("ios")
        if !FileManager.default.fileExists(atPath: out.appendingPathComponent("store").path) {
            let store = try Self.read(Self.fixtures().appendingPathComponent("android/store"))
            try #require(!store.files.isEmpty, "Android's SharedStoreTest writes the store this starts from")
            let ipad = device("iPad", id: Self.ios, now: syncStart + 60_000)
            try await ipad.sync(store)
            try edit(ipad)
            try await ipad.sync(store)
            try Self.write(store, to: out.appendingPathComponent("store"))
            try ipad.canonical().write(to: out.appendingPathComponent("library.json"), atomically: true, encoding: .utf8)
        }
        let reader = device("iPhone", id: Self.iosReader)
        try await reader.sync(Self.read(out.appendingPathComponent("store")))
        let expected = try String(contentsOf: out.appendingPathComponent("library.json"), encoding: .utf8)
        #expect(try reader.canonical() == expected)
        #expect(reader.library.liveNotebooks.first?.title == "Cell biology")
    }

    /// What the iPad does: renames, moves Android's sticker and table, erases
    /// Android's stroke, adds a folder, a page with words, a shape and a
    /// picture of its own, and changes two settings.
    private func edit(_ ipad: SyncDevice) throws {
        let notebook = try #require(ipad.library.liveNotebooks.first)
        ipad.renameNotebook(notebook.id, "Cell biology")
        let page = try #require(ipad.pages(notebook.id).first)
        let held = ipad.elements(page.id)
        let moved = held.filter { if case .sticker = $0 { true } else if case .table = $0 { true } else { false } }
            .map { $0.moved(24, -12) }
        let ink = held.filter { if case .stroke = $0 { true } else { false } }.map(\.id)
        ipad.applyEdit(notebook.id, removed: ink, saved: moved)

        ipad.now += 1_000
        _ = ipad.createFolder("From the iPad")
        let second = Page(id: "0193a000-0000-7000-8000-0000000000c1", notebookId: notebook.id, orderKey: "b", size: .a4, paper: .default, pdf: nil)
        ipad.savePage(second)
        let bytes = Data([0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 9, 8, 7, 6, 5])
        let hash = try #require(ipad.library.storeFile(bytes, mime: "image/png", in: notebook.id))
        ipad.applyEdit(notebook.id, saved: [
            text(second.id, "Written on the iPad", z: 1, id: "0193a000-0000-7000-8000-0000000000c2"),
            .image(ImageElement(id: "0193a000-0000-7000-8000-0000000000c3", pageId: second.id, z: 2, blob: hash, width: 80, height: 60,
                                transform: Affine(a: 1, b: 0, c: 0, d: 1, e: 200, f: 120))),
            .vector(VectorElement(
                id: "0193a000-0000-7000-8000-0000000000c4", pageId: second.id, z: 3, kind: .ellipse,
                style: VectorStyle(strokeColor: 0xFFE5_3935, fillColor: 0x33E5_3935, fillStyle: .crossHatch, strokeWidth: 3),
                seed: 7, width: 120, height: 80, transform: Affine(a: 1, b: 0, c: 0, d: 1, e: 80, f: 300)
            )),
        ])
        ipad.library.recordSettings(["tools.pen": "1b1c20,2f6fed,43a047|2|0.6,1.4,2.8|2", "notebooks.pageFlow": "horizontal"])
    }
}
