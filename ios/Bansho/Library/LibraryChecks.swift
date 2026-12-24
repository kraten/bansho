#if DEBUG
import BanshoModel
import UIKit

/// The library's rules, tried one by one without a screen: run the app with
/// `BANSHO_SCENE=library-checks` and it prints a line for each, then quits.
/// The rules are Android's (LibraryRepository, LibraryState, LibraryDrag and SyncMark),
/// tried on the store kept in memory and on the store kept in files.
@MainActor
enum LibraryChecks {
    private static var failed = 0

    private static func check(_ what: String, _ holds: Bool) {
        if !holds { failed += 1 }
        print("\(holds ? "ok  " : "FAIL") \(what)")
    }

    static func run() async -> Never {
        memory()
        files()
        carrying()
        syncOffers()
        syncWords()
        // Last, as it waits: the checks before it look at animations before they have begun.
        await firstPages()
        await importing()
        await pdfPages()
        print(failed == 0 ? "library checks: all passed" : "library checks: \(failed) failed")
        exit(failed == 0 ? 0 : 1)
    }

    private static let day: Int64 = 24 * 60 * 60 * 1000

    private static func memory() {
        var now: Int64 = 1_780_000_000_000
        let persistence = InMemoryLibraryPersistence()
        let store = LibraryStore(persistence: persistence, defaults: nil, clock: { now })
        store.load()

        // Names are cleaned as Android cleans them.
        let optics = store.createNotebook(title: "  Optics\u{7} ", paper: .default, landscape: true, letterSize: true, cover: 3)
        check("a title is trimmed and loses control characters", store.notebook(optics)?.notebook.title == "Optics")
        check("landscape letter is letter turned", store.notebook(optics)?.notebook.pageSize == PageSize.letter.rotated())
        check("a new notebook is kept", persistence.contents.notebooks.contains { $0.id == optics })
        let blank = store.createNotebook(title: "   ", paper: .default, landscape: false, letterSize: false, cover: 0)
        check("an empty title becomes Untitled", store.notebook(blank)?.notebook.title == S.untitled)
        let long = store.createNotebook(title: String(repeating: "a", count: 200), paper: .default, landscape: false, letterSize: false, cover: 0)
        check("a title is cut to 120", store.notebook(long)?.notebook.title.count == 120)
        check("the choices are remembered for next time", store.prefs.cover == 0 && store.prefs.landscape == false)

        // Folders, and what is made inside them.
        let semester = store.createFolder(name: "Semester 2")
        store.openFolder(semester)
        let week = store.createFolder(name: "Week 3")
        let inside = store.createNotebook(title: "Linear Algebra", paper: .default, landscape: false, letterSize: false, cover: 1)
        check("a folder made in a folder is inside it", store.folder(week)?.parentId == semester)
        check("a notebook made in a folder is inside it", store.notebook(inside)?.notebook.folderId == semester)
        check("the trail runs down to the open folder", store.shelf.path.map(\.id) == [semester])
        check("the folder's notebooks are on show", store.shelf.notebooks.map(\.id) == [inside])
        store.openFolder(nil)
        let item = store.shelf.folders.first { $0.id == semester }
        check("a folder says what it holds", item?.notebookCount == 1 && item?.folderCount == 1)

        // Search looks through the whole library.
        store.search("alg")
        check("search finds a notebook in a folder", store.shelf.notebooks.map(\.id) == [inside] && store.shelf.folders.isEmpty)
        check("nothing can be made while searching", !store.shelf.canCreate)
        check("back first leaves the search", store.goUp() && store.query.isEmpty)

        // The menu's actions.
        store.rename(optics, to: " Optics II ")
        store.setFavourite(optics, true)
        store.setCover(optics, 5)
        let optic = store.notebook(optics)?.notebook
        check("rename, favourite and cover", optic?.title == "Optics II" && optic?.favorite == true && optic?.cover == 5)
        store.showSection(.favourites)
        check("favourites show the favourites", store.shelf.notebooks.map(\.id) == [optics])
        check("back leaves favourites", store.goUp() && store.section == .notebooks)

        now += 1000
        let copy = store.duplicate(inside, title: S.notebookCopyTitle("Linear Algebra"))
        let twin = copy.flatMap(store.notebook)
        check("a copy stands beside the original", twin?.notebook.folderId == semester && twin?.notebook.title == "Linear Algebra copy")
        check("a copy is kept", persistence.contents.notebooks.contains { $0.id == copy })

        // The trash.
        store.trash(inside)
        check("a trashed notebook leaves its folder", !store.shelf.notebooks.contains { $0.id == inside })
        store.deleteFolder(week)
        check("a deleted folder's folders move up", store.folders.allSatisfy { $0.id != week })
        store.deleteFolder(semester)
        check("a deleted folder's notebooks move up", store.notebook(copy ?? "")?.notebook.folderId == nil)
        store.restore(inside)
        check("restored into a folder that has gone, it returns to the top", store.notebook(inside)?.notebook.trashedAt == nil && store.notebook(inside)?.notebook.folderId == nil)
        store.trash(blank)
        store.trash(long)
        store.showSection(.trash)
        check("the trash is newest first", store.shelf.notebooks.count == 2)
        store.deleteForever(blank)
        check("deleted for good is gone from storage", !persistence.contents.notebooks.contains { $0.id == blank })
        store.emptyTrash()
        check("emptying the trash empties it", store.shelf.trashCount == 0)

        // Trash older than 30 days goes when the library is read again.
        let old = store.createNotebook(title: "Old", paper: .default, landscape: false, letterSize: false, cover: 0)
        store.trash(old)
        now += 31 * day
        store.load()
        check("trash older than 30 days is let go", store.notebook(old) == nil)

        // Moving folders.
        let a = store.createFolder(name: "A")
        store.openFolder(a)
        let b = store.createFolder(name: "B")
        store.openFolder(nil)
        check("a folder never goes into itself", !store.moveFolder(a, to: a))
        check("nor into a folder inside it", !store.moveFolder(a, to: b))
        check("nor into a folder that is not there", !store.moveFolder(a, to: "missing"))
        check("but it goes up to the top", store.moveFolder(b, to: nil) && store.folder(b)?.parentId == nil)
        check("and into another", store.moveFolder(a, to: b) && store.folder(a)?.parentId == b)
        store.setFolderColour(a, -7)
        check("a colour under auto is auto", store.folder(a)?.colour == Folder.autoColour)
        check("the tree lies folder then what is in it", folderTree(store.folders).map(\.folder.id) == [b, a])
        check("a folder and what is in it", folderAndInside(store.folders, b) == [a, b])

        // Sort and view.
        store.setSort(.name)
        check("sorted by name", store.shelf.notebooks.map(\.notebook.title) == store.shelf.notebooks.map(\.notebook.title).sorted { $0.lowercased() < $1.lowercased() })
        store.setAppearance(.dark)
        check("appearance", store.appearance.scheme == .dark)

        // A folder nobody has painted takes a colour from its id, as on Android.
        check("Kotlin's string hash", javaHash("f1") == 3211 && javaHash("Organic Chemistry") == 1_974_528_367)
        check("the colour from the id", folderTintIndex(Folder(id: "f1", name: "", parentId: nil, createdAt: 0, updatedAt: 0)) == 1)
    }

    private static func files() {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent("library-checks-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: root) }
        var now: Int64 = 1_780_000_000_000
        let store = LibraryStore(persistence: FolderLibraryPersistence(DeviceLibrary(root: root)), defaults: nil, clock: { now })
        store.load()
        let folder = store.createFolder(name: "Physics")
        store.openFolder(folder)
        let id = store.createNotebook(title: "Optics", paper: Paper(template: .grid, tone: .ivory), landscape: false, letterSize: false, cover: 2)
        store.openFolder(nil)

        // Something on its first page, so a copy has something to copy.
        let disk = DeviceLibrary(root: root)
        let page = disk.pages(id).first
        check("a new notebook has one page of its paper", disk.pages(id).count == 1 && page?.paper == Paper(template: .grid, tone: .ivory))
        var points = StrokePoints.Builder(hasPressure: false, hasTilt: false, hasOrientation: false)
        points.add(10, 10, 0)
        points.add(40, 30, 16)
        if let page {
            let stroke = StrokeElement(id: Ids.next(), pageId: page.id, z: 1, brush: BrushSpec(kind: .pen, colorArgb: 0xFF00_0000, size: 2), points: points.build())
            disk.saveElements([.stroke(stroke)], on: page.id, in: id)
        }

        let again = LibraryStore(persistence: FolderLibraryPersistence(DeviceLibrary(root: root)), defaults: nil, clock: { now })
        again.load()
        let read = again.notebook(id)
        check("a notebook is read back from its files", read?.notebook.title == "Optics" && read?.notebook.folderId == folder && read?.pageCount == 1)
        check("a folder is read back from its file", again.folder(folder)?.name == "Physics")

        now += 60_000
        let before = read?.contentAt
        again.markOpened(id)
        again.rename(id, to: "Optics and waves")
        let third = LibraryStore(persistence: FolderLibraryPersistence(DeviceLibrary(root: root)), defaults: nil, clock: { now })
        third.load()
        check("a rename is kept", third.notebook(id)?.notebook.title == "Optics and waves")
        check("opening it and renaming it leave when it was written in", third.notebook(id)?.contentAt == before)
        check("when it was opened is kept", third.notebook(id)?.notebook.openedAt == now)

        let copy = third.duplicate(id, title: "Optics copy") ?? ""
        let copied = DeviceLibrary(root: root)
        let copiedPage = copied.pages(copy).first
        check("a copy has the pages", copied.pages(copy).count == 1 && copiedPage?.id != page?.id)
        check("and what is on them", copiedPage.map { copied.elements($0.id, in: copy).count } == 1)

        third.setFolderColour(folder, 4)
        third.deleteFolder(folder)
        third.deleteForever(id)
        let last = LibraryStore(persistence: FolderLibraryPersistence(DeviceLibrary(root: root)), defaults: nil, clock: { now })
        last.load()
        check("a deleted folder stays deleted", last.folders.isEmpty)
        check("its notebooks moved up", last.notebook(copy)?.notebook.folderId == nil)
        check("a notebook deleted for good stays deleted", last.notebook(id) == nil)
        foldersFromElsewhere()
    }

    /// Folders another device changed a moment ago, which the shelf has not
    /// read yet: what the person does to one folder must leave the others be.
    private static func foldersFromElsewhere() {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent("library-checks-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: root) }
        let library = DeviceLibrary(root: root)
        let store = LibraryStore(persistence: FolderLibraryPersistence(library), defaults: nil)
        store.load()
        let mine = store.createFolder(name: "Physics")
        let renamed = store.createFolder(name: "Chemistry")
        let gone = store.createFolder(name: "Old")
        let later = HlcClock.millisOf(library.nextStamp()) + 1
        func record(_ id: String, _ name: String, deleted: Bool = false) -> FolderRecord {
            FolderRecord(id: id, name: name, parentId: nil, colour: Folder.autoColour, createdAt: later, stamp: HlcClock.pack(later, 0), deleted: deleted, origin: "tablet")
        }
        let arrived = Ids.next()
        _ = library.apply(.init(author: "Tablet", folders: [record(arrived, "Semester 2"), record(renamed, "Biochemistry"), record(gone, "Old", deleted: true)]), device: "ipad", fallback: "tablet")

        store.renameFolder(mine, to: "Optics")
        let names = Set(library.liveFolders.map(\.name))
        check("renaming a folder keeps one that just arrived", names.contains("Semester 2") && names.contains("Optics"))
        check("and leaves another's new name", names.contains("Biochemistry") && !names.contains("Chemistry"))
        check("and does not bring back a deleted one", !names.contains("Old"))
        store.load()
        check("read again, the shelf has them all", Set(store.folders.map(\.name)) == ["Optics", "Biochemistry", "Semester 2"])
        store.deleteFolder(arrived)
        check("a folder that came can be deleted here", Set(library.liveFolders.map(\.name)) == ["Optics", "Biochemistry"])
    }

    /// What a notebook's card shows of its first page, and when that is drawn again.
    private static func firstPages() async {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent("first-pages-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: root) }
        let library = DeviceLibrary(root: root)
        let pages = FirstPages(library: library)
        let size = CGSize(width: 200, height: 200 / CardMetrics.pictureAspect)
        let red = UIGraphicsImageRenderer(size: CGSize(width: 40, height: 40)).pngData { context in
            UIColor.red.setFill()
            context.fill(CGRect(x: 0, y: 0, width: 40, height: 40))
        }

        func notebook(_ tone: PaperTone, first: PageSize = .a4) -> (id: String, page: String) {
            let id = Ids.next()
            let paper = Paper(template: .blank, tone: tone)
            library.saveNotebook(Notebook(id: id, title: "Page", folderId: nil, cover: 0, paper: paper, pageSize: .a4, favorite: false, createdAt: 1, updatedAt: 1, openedAt: 1, trashedAt: nil))
            let page = Page(id: Ids.next(), notebookId: id, orderKey: OrderKey.first, size: first, paper: paper, pdf: nil)
            library.savePage(page)
            return (id, page.id)
        }
        func words(_ page: String, _ colour: UInt32) -> PageElement {
            .text(TextElement(id: Ids.next(), pageId: page, z: 1, text: "MMMMMMMM", width: 480, height: 80, fontSize: 60, color: colour, transform: .translation(60, 60), autoWidth: false))
        }
        func highlight(_ page: String) -> PageElement {
            var points = StrokePoints.Builder(hasPressure: false, hasTilt: false, hasOrientation: false)
            points.add(40, 100, 0)
            points.add(560, 100, 16)
            return .stroke(StrokeElement(id: Ids.next(), pageId: page, z: 2, brush: BrushSpec(kind: .highlighter, colorArgb: 0xFFFF_DF3D, size: 90), points: points.build()))
        }
        func picture(_ hash: String, on page: String, x: Float) -> PageElement {
            .image(ImageElement(id: Ids.next(), pageId: page, z: 1, blob: hash, width: 80, height: 80, transform: .translation(x, 200)))
        }
        func shown(_ id: String) async -> CGImage? {
            guard let wanted = pages.wanted(id, size: size, scale: 2) else { return nil }
            return await pages.load(wanted)
        }
        func now(_ id: String) -> CGImage? { pages.wanted(id, size: size, scale: 2).flatMap(pages.cached) }

        let light = notebook(.white)
        library.saveElements([words(light.page, 0xFF00_0000), highlight(light.page)], on: light.page, in: light.id)
        let lit = await shown(light.id)
        check("a card's picture is as large as the card needs", lit?.width == 400 && lit?.height == 247)
        check("typed words show through a highlight", share(lit) { $0.r < 60 && $0.g < 60 && $0.b < 60 } > 0.03)
        check("and the highlight shows round them", share(lit) { $0.r > 240 && $0.b < 210 } > 0.05)
        let dark = notebook(.night)
        library.saveElements([words(dark.page, 0xFFFF_FFFF), highlight(dark.page)], on: dark.page, in: dark.id)
        check("on dark paper too", share(await shown(dark.id)) { $0.r > 200 } > 0.03)

        // Drawn once, and again when the notebook is written in or something arrives for it.
        check("a picture is made once", lit != nil && now(light.id) === lit)
        try? await Task.sleep(for: .milliseconds(5))
        library.saveElements([], on: light.page, in: light.id)
        check("writing in a notebook makes its picture out of date", now(light.id) == nil)
        check("and the new one shows what is there now", share(await shown(light.id)) { $0.r < 60 } == 0)
        check("the others keep theirs", now(dark.id) != nil)
        pages.refresh([light.id])
        check("so does what another device sent", now(light.id) == nil && now(dark.id) != nil)

        // A picture whose file has not come leaves a frame, and is looked for again.
        let hash = CanvasPictures.hash(red)
        let waiting = notebook(.white)
        library.saveElements([picture(hash, on: waiting.page, x: 60)], on: waiting.page, in: waiting.id)
        let isRed: ((r: Int, g: Int, b: Int)) -> Bool = { $0.r > 200 && $0.g < 60 && $0.b < 60 }
        check("a missing picture is not drawn", share(await shown(waiting.id), isRed) == 0 && now(waiting.id) == nil)
        _ = library.storeFile(red, mime: "image/png", in: waiting.id)
        check("and is once its file comes", share(await shown(waiting.id), isRed) > 0.02 && now(waiting.id) != nil)

        // A first page lying on its side in an upright notebook is shown to its right edge.
        let sideways = notebook(.white, first: PageSize.a4.rotated())
        _ = library.storeFile(red, mime: "image/png", in: sideways.id)
        library.saveElements([picture(hash, on: sideways.page, x: 750)], on: sideways.page, in: sideways.id)
        check("a page on its side is shown across its whole width", share(await shown(sideways.id), isRed) > 0.01)
    }

    /// A PDF written by hand, so its boxes and its turn are exactly as asked:
    /// pages with a red block in the lower left corner of what they show.
    private static func pdf(pages: Int, media: String = "0 0 200 100", crop: String? = nil, rotate: Int = 0, block: String = "0 0 50 25") -> Data {
        let kids = (0..<pages).map { "\(4 + $0) 0 R" }.joined(separator: " ")
        let drawing = "1 0 0 rg \(block) re f"
        var objects = [
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Count \(pages) /Kids [\(kids)] >>",
            "<< /Length \(drawing.utf8.count) >>\nstream\n\(drawing)\nendstream",
        ]
        let page = "<< /Type /Page /Parent 2 0 R /MediaBox [\(media)]\(crop.map { " /CropBox [\($0)]" } ?? "") /Rotate \(rotate) /Contents 3 0 R /Resources << >> >>"
        objects += Array(repeating: page, count: pages)
        var text = "%PDF-1.4\n"
        var offsets: [Int] = []
        for (index, object) in objects.enumerated() {
            offsets.append(text.utf8.count)
            text += "\(index + 1) 0 obj\n\(object)\nendobj\n"
        }
        let table = text.utf8.count
        text += "xref\n0 \(objects.count + 1)\n0000000000 65535 f \n"
        text += offsets.map { String(format: "%010d 00000 n \n", $0) }.joined()
        text += "trailer\n<< /Size \(objects.count + 1) /Root 1 0 R >>\nstartxref\n\(table)\n%%EOF\n"
        return Data(text.utf8)
    }

    /// A PDF brought in, and every way one is refused: Android's PdfImporter.
    private static func importing() async {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent("import-checks-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: root) }
        let picked = root.appendingPathComponent("picked")
        try? FileManager.default.createDirectory(at: picked, withIntermediateDirectories: true)
        func file(_ name: String, _ data: Data) -> URL {
            let url = picked.appendingPathComponent(name)
            try? data.write(to: url)
            return url
        }
        func left() -> [String] {
            ((try? FileManager.default.contentsOfDirectory(atPath: FileManager.default.temporaryDirectory.path)) ?? []).filter { $0.hasPrefix("import-") && $0.hasSuffix(".pdf") }
        }
        let before = Set(left())
        let now: Int64 = 1_780_000_000_000
        let library = root.appendingPathComponent("library")
        let store = LibraryStore(persistence: FolderLibraryPersistence(DeviceLibrary(root: library)), defaults: nil, clock: { now })
        store.load()
        let folder = store.createFolder(name: "Physics")
        store.openFolder(folder)

        let three = pdf(pages: 3)
        let id = await store.importPdf(file("Optics. Notes.pdf", three)) ?? ""
        let made = store.notebook(id)
        check("a PDF becomes a notebook named after the file", made?.notebook.title == "Optics. Notes" && store.importFailure == nil)
        check("in the open folder", made?.notebook.folderId == folder && made?.pageCount == 3)
        check("on plain white paper the size of its first page", made?.notebook.paper == Paper(template: .blank, tone: .white) && made?.notebook.pageSize == PageSize(width: 200, height: 100))
        let disk = DeviceLibrary(root: library)
        let pages = disk.pages(id)
        let hash = CanvasPictures.hash(three)
        check("with a page for each of its pages", pages.map(\.pdf) == (0..<3).map { PdfRef(blobHash: hash, pageIndex: $0) } && pages.map(\.id).first == made?.firstPageId)
        check("and the PDF kept with it, whole", disk.fileURL(hash, in: id).flatMap { try? Data(contentsOf: $0) } == three && disk.fileURL(hash, in: id)?.pathExtension == "pdf")
        let again = LibraryStore(persistence: FolderLibraryPersistence(disk), defaults: nil, clock: { now })
        again.load()
        check("which is all there the next time", again.notebook(id)?.pageCount == 3 && again.notebook(id)?.notebook.title == "Optics. Notes")

        let turned = await PdfImporter.take(file("turned.pdf", pdf(pages: 1, media: "0 0 300 200", crop: "100 50 300 150", rotate: 90)))
        check("a page is the size it is shown at, cropped and turned", (try? turned.get())?.sizes == [PageSize(width: 100, height: 200)])
        if let copy = try? turned.get().file { try? FileManager.default.removeItem(at: copy) }

        let locked = NSMutableData()
        let info = [kCGPDFContextUserPassword as String: "secret", kCGPDFContextOwnerPassword as String: "owner"] as CFDictionary
        if let consumer = CGDataConsumer(data: locked), let context = CGContext(consumer: consumer, mediaBox: nil, info) {
            context.beginPDFPage(nil)
            context.endPDFPage()
            context.closePDF()
        }
        let refusals: [(String, URL, PdfImporter.Failure)] = [
            ("a PDF with a password", file("locked.pdf", locked as Data), .protected),
            ("something that is not a PDF", file("picture.pdf", Data("not a pdf at all".utf8)), .notAPdf),
            ("an empty file", file("nothing.pdf", Data()), .notAPdf),
            ("a damaged PDF", file("damaged.pdf", Data("%PDF-1.4\nnothing that can be read".utf8)), .unreadable),
            // Unlike Android's, the system's parser does not open a PDF with no pages at all.
            ("a PDF with no pages", file("empty.pdf", pdf(pages: 0)), .unreadable),
            ("a PDF of 3001 pages", file("long.pdf", pdf(pages: 3001)), .tooManyPages),
            ("a file that is not there", picked.appendingPathComponent("gone.pdf"), .unreadable),
        ]
        let count = store.notebooks.count
        for (what, url, why) in refusals {
            let id = await store.importPdf(url)
            check("\(what) is refused, and why is said", id == nil && store.importFailure == why)
        }
        check("and leaves no notebook", store.notebooks.count == count && DeviceLibrary(root: library).liveNotebooks.count == count)
        let large = await PdfImporter.take(file("large.pdf", three), maxBytes: three.count - 1)
        let fits = await PdfImporter.take(file("large.pdf", three), maxBytes: three.count)
        check("a PDF past the limit is refused, one at it is not", { if case .failure(.tooLarge) = large { true } else { false } }() && (try? fits.get()) != nil)
        if let copy = try? fits.get().file { try? FileManager.default.removeItem(at: copy) }
        check("each refusal has words of its own", Set(PdfImporter.Failure.allCases.map(\.text)).count == PdfImporter.Failure.allCases.count)
        check("no copy is left behind", Set(left()).subtracting(before).isEmpty)

        let began = ContinuousClock.now
        let long = await store.importPdf(file("just fits.pdf", pdf(pages: 3000))) ?? ""
        let took = ContinuousClock.now - began
        check("one of 3000 pages comes in", store.notebook(long)?.pageCount == 3000 && disk.pages(long).isEmpty && DeviceLibrary(root: library).pages(long).count == 3000)
        print("     in \(took)")
        check("the notice is gone once it is in", !store.importing && store.importFailure == nil)

        async let one = store.importPdf(file("one.pdf", three))
        async let other = store.importPdf(file("other.pdf", three))
        let both = await [one, other]
        check("one PDF comes in at a time", both.compactMap { $0 }.count == 1)
    }

    /// A page of a PDF, drawn as a picture, in part, and written out again.
    private static func pdfPages() async {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent("pdf-checks-\(UUID().uuidString)")
        try? FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: root) }
        let isRed: ((r: Int, g: Int, b: Int)) -> Bool = { $0.r > 200 && $0.g < 60 && $0.b < 60 }
        /// Which corners of the picture are red: top left, top right, bottom left, bottom right.
        func corners(_ image: CGImage?) -> [Bool] {
            guard let image else { return [] }
            let w = image.width / 8, h = image.height / 8
            return [(0, 0), (image.width - w, 0), (0, image.height - h), (image.width - w, image.height - h)].map { x, y in
                share(image.cropping(to: CGRect(x: x, y: y, width: w, height: h)), isRed) > 0.9
            }
        }
        func drawn(_ name: String, _ data: Data) async -> CGImage? {
            let url = root.appendingPathComponent(name)
            try? data.write(to: url)
            return await PdfRenderer.shared.picture(url, page: 0, width: 160)
        }
        let upright = await drawn("0.pdf", pdf(pages: 1))
        check("a PDF page is drawn the right way up", corners(upright) == [false, false, true, false] && upright?.width == 160 && upright?.height == 80)
        check("on white where it draws nothing", share(upright) { $0.r > 250 && $0.g > 250 && $0.b > 250 } > 0.85)
        check("turned a quarter", corners(await drawn("90.pdf", pdf(pages: 1, rotate: 90))) == [true, false, false, false])
        check("turned half round", corners(await drawn("180.pdf", pdf(pages: 1, rotate: 180))) == [false, true, false, false])
        check("turned three quarters", corners(await drawn("270.pdf", pdf(pages: 1, rotate: 270))) == [false, false, false, true])
        check("turned back a quarter", corners(await drawn("-90.pdf", pdf(pages: 1, rotate: -90))) == [false, false, false, true])
        let cropped = await drawn("crop.pdf", pdf(pages: 1, media: "0 0 300 200", crop: "100 50 300 150", block: "100 50 50 25"))
        check("cropped to what it shows", corners(cropped) == [false, false, true, false] && cropped?.height == 80)
        let part = await PdfRenderer.shared.picture(
            root.appendingPathComponent("0.pdf"), page: 0, size: CGSize(width: 200, height: 100), area: CGRect(x: 0, y: 75, width: 50, height: 25), width: 100, height: 50
        )
        check("a part is only that part", share(part, isRed) > 0.98 && part?.width == 100)
        check("a page past the end draws nothing", await PdfRenderer.shared.picture(root.appendingPathComponent("0.pdf"), page: 5, width: 100) == nil)
        await PdfRenderer.shared.close()

        // Written out: the page itself, with what is written on it over it.
        let library = DeviceLibrary(root: root.appendingPathComponent("library"))
        let store = LibraryStore(persistence: FolderLibraryPersistence(library), defaults: nil, clock: { 1_780_000_000_000 })
        store.load()
        let id = await store.importPdf(root.appendingPathComponent("90.pdf")) ?? ""
        let session = EditorSession(storage: FolderNotebookStorage(notebookId: id, library: library))
        session.open()
        session.addPage(after: 0)
        var told: [Int] = []
        let result = await EditorHost.export(session) { done, _ in told.append(done) }
        guard case let .done(url, count) = result, let written = CGPDFDocument(url as CFURL) else { return check("a notebook on a PDF is written out", false) }
        check("a notebook on a PDF is written out", count == 2 && written.numberOfPages == 2 && told == [1, 2])
        check("each page the size it is", written.page(at: 1).map(PdfPages.size) == CGSize(width: 100, height: 200))
        check("with the PDF's page on it", corners(await PdfRenderer.shared.picture(url, page: 0, width: 100)) == [true, false, false, false])
        check("and none on a page added after it", share(await PdfRenderer.shared.picture(url, page: 1, width: 100), isRed) == 0)
        await PdfRenderer.shared.close()
    }

    /// The share of a picture's pixels that are as asked.
    static func share(_ image: CGImage?, _ asked: ((r: Int, g: Int, b: Int)) -> Bool) -> Double {
        guard let image else { return -1 }
        var bytes = [UInt8](repeating: 0, count: image.width * image.height * 4)
        CGContext(
            data: &bytes, width: image.width, height: image.height, bitsPerComponent: 8, bytesPerRow: image.width * 4,
            space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue
        )?.draw(image, in: CGRect(x: 0, y: 0, width: image.width, height: image.height))
        let found = stride(from: 0, to: bytes.count, by: 4).count { asked((Int(bytes[$0]), Int(bytes[$0 + 1]), Int(bytes[$0 + 2]))) }
        return Double(found) / Double(image.width * image.height)
    }

    private static func carrying() {
        let drag = LibraryDrag()
        let folder = FolderItem(folder: Folder(id: "f1", name: "Semester 2", parentId: nil, createdAt: 0, updatedAt: 0), notebookCount: 0, changedAt: 0, folderCount: 1)
        var dropped: [String?] = []
        drag.onDrop = { _, place in dropped.append(place) }
        drag.register(folderTargetKey("f2"), folderId: "f2", frame: CGRect(x: 300, y: 0, width: 100, height: 100), clipped: false)
        drag.register(folderTargetKey("f3"), folderId: "f3", frame: CGRect(x: 600, y: 0, width: 100, height: 100), clipped: false)
        drag.pickUp(.folder(folder), bounds: CGRect(x: 0, y: 0, width: 100, height: 100), finger: CGPoint(x: 50, y: 50), inside: ["f1", "f3"])
        check("a folder cannot go where it is", !drag.takes(nil))
        check("nor into a folder inside it", !drag.takes("f3"))
        check("but into another", drag.takes("f2"))
        drag.moveTo(CGPoint(x: 650, y: 50))
        check("a folder inside it does not open for it", drag.over == nil)
        drag.moveTo(CGPoint(x: 350, y: 50))
        check("one that can take it does", drag.over == folderTargetKey("f2"))
        drag.release(dropped: true, moved: true)
        check("let go over it, it goes in", dropped == ["f2"] && drag.phase == .landing(folderTargetKey("f2")))
        drag.finish()
        check("and the folder gulps", drag.landings[folderTargetKey("f2")] == 1 && drag.free)
        drag.pickUp(.folder(folder), bounds: CGRect(x: 0, y: 0, width: 100, height: 100), finger: CGPoint(x: 50, y: 50), inside: ["f1", "f3"])
        drag.release(dropped: true, moved: false)
        check("held still, it goes back", drag.phase == .returning && dropped.count == 1)
        drag.finish()
    }

    /// Android's LibraryStateTest: when the library offers to sync, and which offer.
    private static func syncOffers() {
        let semester = Folder(id: "f1", name: "Semester 2", parentId: nil, createdAt: 0, updatedAt: 0)
        let shelf = LibraryShelf(loading: false, liveNotebooks: 3)
        check("sync is suggested once there are a few notebooks", shelf.suggestsSync(connected: false, dismissed: false))
        var fewer = shelf
        fewer.liveNotebooks = 2
        check("but not with fewer", !fewer.suggestsSync(connected: false, dismissed: false))
        check("nor once put away", !shelf.suggestsSync(connected: false, dismissed: true))
        check("nor once an account is connected", !shelf.suggestsSync(connected: true, dismissed: false))
        var inside = shelf
        inside.path = [semester]
        var searching = shelf
        searching.query = "alg"
        var trash = shelf
        trash.section = .trash
        check("only at the top of the library", !inside.suggestsSync(connected: false, dismissed: false)
            && !searching.suggestsSync(connected: false, dismissed: false) && !trash.suggestsSync(connected: false, dismissed: false))

        let empty = LibraryShelf(loading: false, libraryEmpty: true)
        check("an empty library offers to bring notebooks over", empty.offersDrive(connected: false, dismissed: false))
        check("until an account is connected", !empty.offersDrive(connected: true, dismissed: false))
        check("or the offer is put away", !empty.offersDrive(connected: false, dismissed: true))
        check("a library with notebooks does not", !shelf.offersDrive(connected: false, dismissed: false))

        let choices = SyncOfferChoices(driveOfferDismissed: false, syncSuggestionDismissed: false)
        check("the empty library's offer is the one to bring notebooks over", empty.syncOffer(connected: false, choices: choices) == .bringOver)
        check("a few notebooks bring the other", shelf.syncOffer(connected: false, choices: choices) == .keepEverywhere)
        choices.dismiss(.keepEverywhere)
        check("each is put away on its own", shelf.syncOffer(connected: false, choices: choices) == nil
            && empty.syncOffer(connected: false, choices: choices) == .bringOver)
    }

    /// How sync stands, in Android's words.
    private static func syncWords() {
        let now: Int64 = 1_780_000_000_000
        let minute: Int64 = 60_000
        var status = CloudSync.Status(account: "student@gmail.com", lastSync: now - 5 * minute)
        check("synced five minutes ago", syncLook(status) == .synced && syncLine(status, now: now).text == "Synced 5 minutes ago")
        status.lastSync = now - 20_000
        check("under a minute is just now", syncLine(status, now: now).text == "Synced just now")
        status.lastSync = now - 3 * 60 * minute - 10 * minute
        check("hours are whole hours", syncLine(status, now: now).text == "Synced 3 hours ago")
        status.lastSync = nil
        check("nothing synced yet waits", syncLook(status) == .waiting && syncLine(status, now: now).text == S.syncNotYet)
        status.waitingFiles = 2
        check("pictures waiting for Wi-Fi say so", syncLine(status, now: now).text == "2 pictures and PDFs wait for Wi-Fi")
        status.syncing = true
        check("a sync under way says so before anything else but trouble", syncLook(status) == .syncing && syncLine(status, now: now).text == S.syncWorking)
        status.problem = .offline
        check("offline is its own look, said quietly", syncLook(status) == .offline && syncLine(status, now: now).colour == Tone.quiet)
        status.problem = .signIn
        check("any other problem is trouble, said in red", syncLook(status) == .trouble && syncLine(status, now: now).colour == Tone.danger)
        check("a failure to connect has its words", failureText(.notRegistered) == S.syncFailureNotRegistered && failureText(.notSetUp) == S.syncNotSetUp)
        check("sync not set up says so before any tap", connectNote(setUp: false, failure: nil) == S.syncNotSetUp && connectNote(setUp: true, failure: nil) == nil)
        let g = svgPath("M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0z").boundingRect
        check("SVG path data is read as SVG reads it", abs(g.minX - 24) < 0.01 && abs(g.maxX - 40.06) < 0.01 && abs(g.minY) < 0.01 && abs(g.maxY - 13.1) < 0.01)
    }
}
#endif
