#if DEBUG
import BanshoModel
import BanshoSync
import SwiftUI
import UIKit

/// Sync's rules on the app's side, tried one by one without a screen: run the
/// app with `BANSHO_SCENE=sync-checks` and it prints a line for each, then
/// quits. The engine itself is tested in the BanshoModel package; these try
/// what lives in the app: the settings that sync under Android's names, the
/// editor's saving, which must never take away what another device added, and
/// pictures and PDFs that come while their notebook is open.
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
        await filesReachTheOpenNotebook()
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

    /// Pictures and a PDF come, through a store in memory, while the notebook
    /// they belong to is open in the editor: they must show there, in the
    /// sheet of pages and on the library's card, and nothing else may move.
    private static func filesReachTheOpenNotebook() async {
        var windows: UIWindowScene?
        for _ in 0..<100 where windows == nil {
            windows = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
            try? await Task.sleep(for: .milliseconds(50))
        }
        guard let windows else { return check("a window to open the notebook in", false) }
        let base = FileManager.default.temporaryDirectory.appendingPathComponent("sync-checks-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: base) }
        let library = DeviceLibrary(root: base.appendingPathComponent("ipad"))
        let green: ((r: Int, g: Int, b: Int)) -> Bool = { $0.g > 180 && $0.r < 80 && $0.b < 80 }
        let blue: ((r: Int, g: Int, b: Int)) -> Bool = { $0.b > 180 && $0.r < 80 && $0.g < 80 }
        let red: ((r: Int, g: Int, b: Int)) -> Bool = { $0.r > 180 && $0.g < 80 && $0.b < 80 }
        let page = CGRect(x: 0, y: 0, width: 595, height: 842)
        let pdf = UIGraphicsPDFRenderer(bounds: page).pdfData { context in
            for _ in 0..<3 {
                context.beginPage()
                UIColor(red: 1, green: 0, blue: 0, alpha: 1).setFill()
                context.fill(CGRect(x: 0, y: 0, width: 595, height: 300))
            }
        }
        func plain(_ colour: UIColor) -> Data {
            UIGraphicsImageRenderer(size: CGSize(width: 48, height: 32)).pngData { context in
                colour.setFill()
                context.fill(CGRect(x: 0, y: 0, width: 48, height: 32))
            }
        }
        let waiting = notebookBeforeItsFiles(in: library, picture: plain(UIColor(red: 0, green: 1, blue: 0, alpha: 1)), preview: plain(UIColor(red: 0, green: 0, blue: 1, alpha: 1)), pdf: pdf)

        let cards = FirstPages(library: library)
        func card() -> FirstPages.Wanted? { cards.wanted(waiting.notebook, size: CGSize(width: 200, height: 260), scale: 1) }
        guard let bare = card() else { return check("a card for the notebook", false) }
        let bareCard = await cards.load(bare)
        check("a card shows its page without the files", LibraryChecks.share(bareCard, red) == 0 && LibraryChecks.share(bareCard, green) == 0)

        var reopened = 0
        let window = UIWindow(windowScene: windows)
        window.rootViewController = UIHostingController(rootView: EditorHost(notebookId: waiting.notebook, library: library, onBack: {}, onRemoteChange: { reopened += 1 })
            .environment(Overlays()).environment(CloudSync.shared))
        window.makeKeyAndVisible()
        defer { window.isHidden = true }
        func canvas(in view: UIView) -> EditorCanvasView? {
            view as? EditorCanvasView ?? view.subviews.lazy.compactMap(canvas).first
        }
        try? await Task.sleep(for: .seconds(1))
        guard let open = canvas(in: window) else { return check("the notebook opens in the editor", false) }
        /// The canvas without the controls, which have colours of their own.
        func screen() -> CGImage? {
            let format = UIGraphicsImageRendererFormat()
            format.scale = 0.25
            return UIGraphicsImageRenderer(bounds: open.bounds, format: format).image { _ in open.drawHierarchy(in: open.bounds, afterScreenUpdates: true) }.cgImage
        }
        func shows(_ colour: ((r: Int, g: Int, b: Int)) -> Bool) -> Bool { LibraryChecks.share(screen(), colour) > 0.01 }
        let before = screen()
        check("the open page stands without its files", LibraryChecks.share(before, red) == 0 && LibraryChecks.share(before, green) == 0 && LibraryChecks.share(before, blue) == 0)
        func sheet() -> [CGImage?] { open.editor.pages.map(open.editor.pagePicture) }
        check("so does the sheet of pages", sheet().allSatisfy { $0 != nil && LibraryChecks.share($0, red) == 0 && LibraryChecks.share($0, green) == 0 })

        // The person has scrolled, and holds the web card.
        open.surface.contentOffset.y += 30
        if let web = open.session.elements(open.session.pages[1].id).first(where: { $0.web != nil }) { open.select(1, [web]) }
        try? await Task.sleep(for: .milliseconds(200))
        let place = open.surface.contentOffset
        let zoom = open.surface.zoomScale
        let ink = open.surface.drawing

        let scratch = base.appendingPathComponent("fetch")
        let sync = SyncEngine(library: library, info: DeviceInfo(name: "iPad", platform: "ios", app: "1", appCode: 1), scratch: { scratch })
        do {
            _ = try await sync.sync(store: waiting.store, start: CloudState(device: Ids.next()), arrived: { incoming in
                CloudSync.shared.take(incoming, from: library)
                cards.filesArrived(incoming.files)
            })
        } catch {
            return check("the files come: \(error)", false)
        }
        for _ in 0..<40 where !(shows(red) && shows(green) && shows(blue)) { try? await Task.sleep(for: .milliseconds(50)) }
        check("the PDF shows on the open page", shows(red))
        check("so does the picture", shows(green))
        check("and the web card's, which is held", shows(blue))
        for _ in 0..<40 where !sheet().allSatisfy({ $0 != nil }) { try? await Task.sleep(for: .milliseconds(50)) }
        let shown = sheet()
        check("the sheet of pages shows the PDF", LibraryChecks.share(shown[0], red) > 0.1 && LibraryChecks.share(shown[1], red) > 0.1)
        check("and the pictures", shown.allSatisfy { LibraryChecks.share($0, green) > 0.005 })
        check("the notebook was not opened afresh", reopened == 0 && canvas(in: window) === open)
        check("nor moved", open.surface.contentOffset == place && open.surface.zoomScale == zoom)
        check("its ink was not touched", open.surface.drawing == ink && !ink.strokes.isEmpty)
        check("and what was held still is", open.selection?.elements.count == 1)
        check("nothing was changed by showing them", library.unsentElements(onPage: open.session.pages[1].id).isEmpty)

        guard let fresh = card() else { return check("a card for the notebook", false) }
        let freshCard = await cards.load(fresh)
        check("the card is made afresh, with them", fresh != bare && LibraryChecks.share(freshCard, red) > 0.1 && LibraryChecks.share(freshCard, green) > 0.005)
        cards.filesArrived([waiting.notebook: [String(repeating: "a", count: 64)]])
        check("but not for a file its page does not use", card() == fresh)
        await PdfRenderer.shared.close()
    }

    /// The scenes `notebook-arriving` and `shelf-arriving`: a notebook in an
    /// empty library (`BANSHO_HOME`), open in the editor or on the shelf, whose
    /// files come three seconds after the app starts, and a folder with them.
    static func arriving() {
        // Never the library the person keeps on this Mac.
        guard Snapshot.environment["BANSHO_HOME"] != nil else { return }
        let library = DeviceLibrary.shared
        guard library.liveNotebooks.isEmpty else { return }
        let pdf = UIGraphicsPDFRenderer(bounds: CGRect(x: 0, y: 0, width: 595, height: 842)).pdfData { context in
            for number in 1...2 {
                context.beginPage()
                let title = [NSAttributedString.Key.font: UIFont.boldSystemFont(ofSize: 26)]
                let body = [NSAttributedString.Key.font: UIFont.systemFont(ofSize: 12)]
                ("Tides and shores, sheet \(number)" as NSString).draw(at: CGPoint(x: 60, y: 60), withAttributes: title)
                let words = "The sea rises and falls twice a day, a little later each time. Note the height of the water at each post, and when you read it. "
                (String(repeating: words, count: 5) as NSString).draw(in: CGRect(x: 60, y: 110, width: 475, height: 160), withAttributes: body)
            }
        }
        let waiting = notebookBeforeItsFiles(in: library, picture: CanvasScenes.landscape(), preview: CanvasScenes.landscape(), pdf: pdf)
        // A folder comes with them: the shelf shows it, and no notebook changed.
        let tablet = Ids.next()
        let folder = FolderRecord(id: Ids.next(), name: "Semester 2", parentId: nil, colour: Folder.autoColour, createdAt: HlcClock.systemMillis(), stamp: library.nextStamp(), origin: tablet)
        waiting.store.files[SyncLayout.logPath(tablet, 1)] = try? SyncFormat.encodeChanges(.init(author: "Tablet", folders: [folder], device: tablet))
        let sync = SyncEngine(library: library, info: DeviceInfo(name: "iPad", platform: "ios", app: "1", appCode: 1), scratch: { FileManager.default.temporaryDirectory })
        Task {
            try? await Task.sleep(for: .seconds(3))
            _ = try? await sync.sync(store: waiting.store, start: CloudState(device: Ids.next()), arrived: { CloudSync.shared.take($0, from: library) })
        }
    }

    /// A notebook as it is when its pages have come from another device and
    /// its files wait for Wi-Fi: a PDF with a picture, a web card and writing
    /// on its pages, and a page of the notebook's own paper. The store has the files.
    static func notebookBeforeItsFiles(in library: DeviceLibrary, picture: Data, preview: Data, pdf: Data) -> (notebook: String, store: MemoryStore) {
        let now = HlcClock.systemMillis()
        let files = [picture, preview, pdf].reduce(into: [String: Data]()) { $0[CanvasPictures.hash($1)] = $1 }
        var changes = FolderFormat.Changes(author: "Tablet")
        let clock = HlcClock(wallClock: { now })
        let origin = Ids.next()
        let notebook = NotebookRecord(id: Ids.next(), title: "Field trip", folderId: nil, cover: 3, paper: .default, pageSize: .a4, favorite: false,
                                      createdAt: now, contentAt: now, trashedAt: nil, stamp: clock.tick(), origin: origin)
        changes.notebooks = [notebook]
        var key = OrderKey.first
        for index in 0..<3 {
            let page = Page(id: Ids.next(), notebookId: notebook.id, orderKey: key, size: .a4, paper: index < 2 ? Paper(template: .blank, tone: .white) : .default,
                            pdf: index < 2 ? PdfRef(blobHash: CanvasPictures.hash(pdf), pageIndex: index) : nil)
            key = (try? OrderKey.between(key, nil)) ?? key
            changes.pages.append(PageRecord(page: page, stamp: clock.tick(), origin: origin))
            let things: [PageElement] = DemoEditor.handwriting(on: page.id).map { $0.withTransform(Affine.translation(0, 250)) } + [
                .image(ImageElement(id: Ids.next(), pageId: page.id, z: 40, blob: CanvasPictures.hash(picture), width: 210, height: 140, transform: Affine.translation(60, 560))),
                .web(WebElement(id: Ids.next(), pageId: page.id, z: 41, kind: .card, url: "https://example.org/tides", title: "How tides work", site: "example.org",
                                image: CanvasPictures.hash(preview), width: 220, height: 180, transform: Affine.translation(310, 540))),
            ]
            changes.elements += things.map { ElementRecord(id: $0.id, pageId: page.id, stamp: clock.tick(), element: $0, origin: origin) }
        }
        _ = library.apply(changes, device: Ids.next(), fallback: origin)
        return (notebook.id, MemoryStore(files: files.reduce(into: [:]) { $0[SyncLayout.blobPath($1.key)] = $1.value }))
    }
}
#endif
