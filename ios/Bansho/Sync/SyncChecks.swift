#if DEBUG
import BanshoModel
import BanshoSync
import Foundation

/// Sync's rules on the app's side, tried one by one without a screen: run the
/// app with `BANSHO_SCENE=sync-checks` and it prints a line for each, then
/// quits. The engine itself is tested in the BanshoModel package; these try
/// what lives in the app: the settings that sync under Android's names, and
/// the editor's saving, which must never take away what another device added.
@MainActor
enum SyncChecks {
    private static var failed = 0

    private static func check(_ what: String, _ holds: Bool) {
        if !holds { failed += 1 }
        print("\(holds ? "ok  " : "FAIL") \(what)")
    }

    static func run() async -> Never {
        settings()
        await editorKeepsWhatArrived()
        print(failed == 0 ? "sync checks: all passed" : "sync checks: \(failed) failed")
        exit(failed == 0 ? 0 : 1)
    }

    private static func settings() {
        let suite = "bansho.sync-checks"
        guard let d = UserDefaults(suiteName: suite) else { return check("a scratch store for settings", false) }
        d.removePersistentDomain(forName: suite)
        defer { d.removePersistentDomain(forName: suite) }

        check("nothing set, nothing syncs", SyncedSettings.values(d).isEmpty)
        var tools = ToolState()
        tools.eraserMode = .precise
        tools.eraserSizeIndex = 2
        tools.shapeKind = .ellipse
        SettingsStore.writeTools(tools, to: d)
        let values = SyncedSettings.values(d)
        check("the pen goes under Android's name, in Android's text", values["tools.pen"] == SettingsStore.encode(tools.pen))
        check("a pen preset reads as colours, index, sizes, index", values["tools.pen"]?.split(separator: "|").count == 4)
        check("the eraser's mode and size go as Android writes them", values["tools.eraserMode"] == "precise" && values["tools.eraserSize"] == "2")
        check("the shape goes as its id", values["tools.shapeKind"] == String(ShapeKind.ellipse.id))
        check("the tool in hand stays on this device", values.keys.allSatisfy { !$0.hasPrefix("tool.") } && values["tools.tool"] == nil)
        check("whether a pen was seen stays on this device", !values.keys.contains { $0.lowercased().contains("stylus") })
        LibraryStore.writePrefs(LibraryPrefs(), to: d)
        let library = SyncedSettings.values(d)
        check("the library's choices go under their names", library["library.sort"] == "recent" && library["library.newLandscape"] == "false")
        check("a new notebook's paper and tone go as ids", library["library.newPaper"] != nil && library["library.newTone"] != nil)
        d.set(["0193a000-0000-7000-8000-000000000001"], forKey: "locked_notebooks")
        check("a locked notebook is a setting of its own", SyncedSettings.values(d)["notebooks.locked.0193a000-0000-7000-8000-000000000001"] == "true")

        SyncedSettings.apply([
            "tools.highlighter": "ffd54f,80cbc4,f48fb1|1|8.0,12.0,18.0|0",
            "library.newCover": "5",
            "library.newLetter": "true",
            "notebooks.pageFlow": "horizontal",
            "notebooks.locked.0193a000-0000-7000-8000-000000000001": nil,
            "notebooks.locked.0193a000-0000-7000-8000-000000000002": "true",
        ], to: d)
        let after = SyncedSettings.values(d)
        check("what arrives is kept as it came", after["tools.highlighter"] == "ffd54f,80cbc4,f48fb1|1|8.0,12.0,18.0|0")
        check("numbers and flags arrive as numbers and flags", d.object(forKey: "library.cover") as? Int == 5 && d.object(forKey: "library.letterSize") as? Bool == true)
        check("pages follow the way that arrived", d.string(forKey: "page_flow") == "horizontal")
        check("unlocking arrives as a removal", after["notebooks.locked.0193a000-0000-7000-8000-000000000001"] == nil)
        check("locking arrives as a lock", after["notebooks.locked.0193a000-0000-7000-8000-000000000002"] == "true")
        SyncedSettings.apply(["library.newCover": "not a number"], to: d)
        check("a value that cannot be read is dropped", d.object(forKey: "library.cover") as? Int == 5)
        SyncedSettings.apply(["tools.highlighter": nil], to: d)
        check("back to the default removes the value", d.string(forKey: "highlighter") == nil)

        d.removePersistentDomain(forName: suite)
        SettingsStore.writeTools(ToolState(), to: d)
        LibraryStore.writePrefs(LibraryPrefs(), to: d)
        check("settings left at their defaults are not seeded", SyncedSettings.seedValues(d).isEmpty)
        d.set("name", forKey: "library.sort")
        check("a setting chosen before sync is seeded", SyncedSettings.seedValues(d) == ["library.sort": "name"])
    }

    /// An iPad has a notebook open; another device adds words to the same
    /// page, and they arrive; the iPad then draws and saves the page it holds,
    /// which lacks the words. The words must stay.
    private static func editorKeepsWhatArrived() async {
        let base = FileManager.default.temporaryDirectory.appendingPathComponent("sync-checks-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: base) }
        let store = MemoryStore()
        let ipad = DeviceLibrary(root: base.appendingPathComponent("ipad"))
        let phone = DeviceLibrary(root: base.appendingPathComponent("phone"))
        let scratch = base.appendingPathComponent("fetch")
        let ipadSync = SyncEngine(library: ipad, info: DeviceInfo(name: "iPad", platform: "ios", app: "1", appCode: 1), scratch: { scratch })
        let phoneSync = SyncEngine(library: phone, info: DeviceInfo(name: "Phone", platform: "ios", app: "1", appCode: 1), scratch: { scratch })
        var ipadState = CloudState(device: Ids.next())
        var phoneState = CloudState(device: Ids.next())
        let now = HlcClock.systemMillis()
        let notebook = Notebook(id: Ids.next(), title: "Shared", folderId: nil, cover: 0, paper: .default, pageSize: .a4,
                                favorite: false, createdAt: now, updatedAt: now, openedAt: now, trashedAt: nil)
        ipad.saveNotebook(notebook)
        let page = Page(id: Ids.next(), notebookId: notebook.id, orderKey: OrderKey.first, size: .a4, paper: .default, pdf: nil)
        ipad.savePage(page)
        do {
            ipadState = try await ipadSync.sync(store: store, start: ipadState).state
            phoneState = try await phoneSync.sync(store: store, start: phoneState).state

            let storage = FolderNotebookStorage(notebookId: notebook.id, library: ipad)
            _ = storage.open()
            let held = storage.elements(page.id)
            let words = PageElement.text(TextElement(id: Ids.next(), pageId: page.id, z: 5, text: "From the phone", width: 160, height: 20, fontSize: 16, color: 0xFF1B_1C20))
            phone.applyEdit(removed: [], saved: [words], on: page.id, in: notebook.id)
            phoneState = try await phoneSync.sync(store: store, start: phoneState).state
            ipadState = try await ipadSync.sync(store: store, start: ipadState).state
            check("the phone's words arrive on the iPad", ipad.elements(page.id, in: notebook.id).contains { $0.id == words.id })

            let line = PageElement.stroke(StrokeElement(id: Ids.next(), pageId: page.id, z: 6,
                                                        brush: BrushSpec(kind: .pen, colorArgb: 0xFF1B_1C20, size: 1.4),
                                                        points: StrokePoints(x: [1, 2], y: [1, 2], t: [0, 8])))
            storage.saveElements(held + [line], on: page.id)
            let kept = ipad.elements(page.id, in: notebook.id).map(\.id)
            check("saving the page the editor held keeps what arrived since", kept.contains(words.id) && kept.contains(line.id))
            storage.saveElements([], on: page.id)
            let left = ipad.elements(page.id, in: notebook.id).map(\.id)
            check("taking away what the editor held takes away only that", left == [words.id])
            ipadState = try await ipadSync.sync(store: store, start: ipadState).state
            phoneState = try await phoneSync.sync(store: store, start: phoneState).state
            check("both end with the same page", phone.elements(page.id, in: notebook.id).map(\.id) == [words.id])
        } catch {
            check("syncing through a store in memory: \(error)", false)
        }
    }
}
#endif
