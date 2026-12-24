import Foundation
import Testing
@testable import BanshoModel

/// The library the iPhone and iPad keep on the device, in the folder format.
@Suite("A library kept on the device")
struct DeviceLibraryTests {
    private func scratch() -> URL {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("bansho-library-\(UUID().uuidString)")
        try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }

    private func notebook(_ id: String, title: String, folder: String? = nil) -> Notebook {
        Notebook(id: id, title: title, folderId: folder, cover: 2, paper: Paper(template: .grid, tone: .ivory),
                 pageSize: .a4, favorite: true, createdAt: 1_700_000_000_000, updatedAt: 1_700_000_000_000,
                 openedAt: 1_700_000_000_000, trashedAt: nil)
    }

    private func stroke(_ pageId: String) throws -> PageElement {
        let points = StrokePoints(x: [10, 20, 30], y: [10, 12, 14], t: [0, 8, 16], pressure: nil, tilt: nil, orientation: nil, tool: .touch)
        let decoded = try StrokeCodec.decode(StrokeCodec.encode(points))
        var element = StrokeElement(id: Ids.next(), z: 5, brush: BrushSpec(kind: .pen, colorArgb: 0xFF1C_2120, size: 1.4), points: decoded)
        element.pageId = pageId
        return .stroke(element)
    }

    @Test("what is written reads back the same, in the folder format's files")
    func roundTrip() throws {
        let root = scratch()
        let library = DeviceLibrary(root: root)
        let folder = Folder(id: Ids.next(), name: "Semester 2", parentId: nil, createdAt: 1_700_000_000_000, updatedAt: 1_700_000_000_000, colour: 3)
        library.saveFolder(folder)
        let book = notebook(Ids.next(), title: "Organic Chemistry", folder: folder.id)
        library.saveNotebook(book)
        let first = Page(id: Ids.next(), notebookId: book.id, orderKey: OrderKey.first, size: .a4, paper: book.paper, pdf: nil)
        let second = Page(id: Ids.next(), notebookId: book.id, orderKey: try OrderKey.after(OrderKey.first), size: .letter, paper: .default, pdf: nil)
        library.savePage(second)
        library.savePage(first)
        let ink = try stroke(first.id)
        library.saveElements([ink], on: first.id, in: book.id)

        #expect(FileManager.default.fileExists(atPath: root.appendingPathComponent("bansho.json").path))
        #expect(FileManager.default.fileExists(atPath: root.appendingPathComponent("Organic Chemistry.bansho/notebook.json").path))
        #expect(FileManager.default.fileExists(atPath: root.appendingPathComponent("Organic Chemistry.bansho/pages/\(first.id).json").path))

        let again = DeviceLibrary(root: root)
        #expect(again.liveFolders.map(\.name) == ["Semester 2"])
        #expect(again.liveFolders.first?.colour == 3)
        let read = try #require(again.notebook(book.id))
        #expect(read.title == "Organic Chemistry")
        #expect(read.folderId == folder.id)
        #expect(read.paper == book.paper)
        #expect(read.favorite)
        #expect(again.pages(book.id).map(\.id) == [first.id, second.id])
        #expect(again.pages(book.id).last?.size == .letter)
        #expect(again.elements(first.id, in: book.id) == [ink])
    }

    @Test("renaming a notebook renames its directory; a second of the same name is numbered")
    func directories() throws {
        let root = scratch()
        let library = DeviceLibrary(root: root)
        var one = notebook(Ids.next(), title: "Lab journal")
        library.saveNotebook(one)
        let two = notebook(Ids.next(), title: "Lab journal")
        library.saveNotebook(two)
        #expect(FileManager.default.fileExists(atPath: root.appendingPathComponent("Lab journal (2).bansho").path))
        one.title = "Night reading"
        library.saveNotebook(one)
        #expect(FileManager.default.fileExists(atPath: root.appendingPathComponent("Night reading.bansho/notebook.json").path))
        #expect(DeviceLibrary(root: root).notebook(one.id)?.title == "Night reading")
    }

    @Test("deleting keeps a record of it, so nothing deleted comes back")
    func deletions() throws {
        let root = scratch()
        let library = DeviceLibrary(root: root)
        let folder = Folder(id: Ids.next(), name: "Old", parentId: nil, createdAt: 1, updatedAt: 1)
        library.saveFolder(folder)
        library.deleteFolder(folder.id)
        let book = notebook(Ids.next(), title: "Gone")
        library.saveNotebook(book)
        let page = Page(id: Ids.next(), notebookId: book.id, orderKey: OrderKey.first, size: .a4, paper: .default, pdf: nil)
        let other = Page(id: Ids.next(), notebookId: book.id, orderKey: try OrderKey.after(OrderKey.first), size: .a4, paper: .default, pdf: nil)
        library.savePage(page)
        library.savePage(other)
        library.deletePage(page.id, in: book.id)

        let again = DeviceLibrary(root: root)
        #expect(again.liveFolders.isEmpty)
        #expect(again.folders[folder.id]?.deleted == true)
        #expect(again.pages(book.id).map(\.id) == [other.id])

        again.deleteNotebookForever(book.id)
        #expect(!FileManager.default.fileExists(atPath: root.appendingPathComponent("Gone.bansho").path))
        #expect(again.notebook(book.id) == nil)
    }

    @Test("files are kept by the SHA-256 of their bytes, once")
    func files() throws {
        let root = scratch()
        let library = DeviceLibrary(root: root)
        let book = notebook(Ids.next(), title: "Pictures")
        library.saveNotebook(book)
        let bytes = Data("not really a picture".utf8)
        let hash = try #require(library.storeFile(bytes, mime: "image/png", in: book.id))
        #expect(hash.count == 64 && ImageElement.isValidHash(hash))
        #expect(library.storeFile(bytes, mime: "image/png", in: book.id) == hash)
        let url = try #require(library.fileURL(hash, in: book.id))
        #expect(url.lastPathComponent == hash + ".png")
        #expect(try Data(contentsOf: url) == bytes)
    }

    @Test("a notebook comes in whole, with its pages and its file, or not at all")
    func addedWhole() throws {
        let root = scratch()
        let library = DeviceLibrary(root: root)
        let source = scratch().appendingPathComponent("lecture.pdf")
        try Data("%PDF-1.4 as it was".utf8).write(to: source)
        let hash = String(repeating: "ab", count: 32)
        let book = notebook(Ids.next(), title: "Lecture 4")
        var key = OrderKey.first
        var pages: [Page] = []
        for index in 0..<40 {
            if index > 0 { key = try OrderKey.after(key) }
            pages.append(Page(id: Ids.next(), notebookId: book.id, orderKey: key, size: PageSize(width: 612.5, height: 792), paper: .default, pdf: PdfRef(blobHash: hash, pageIndex: index)))
        }
        #expect(library.addNotebook(book, pages: pages, file: source, hash: hash, mime: "application/pdf"))
        #expect(!library.addNotebook(book, pages: pages, file: source, hash: hash, mime: "application/pdf"))

        for read in [library, DeviceLibrary(root: root)] {
            #expect(read.notebook(book.id)?.title == "Lecture 4")
            #expect(read.pages(book.id) == pages)
            let url = try #require(read.fileURL(hash, in: book.id))
            #expect(url.lastPathComponent == hash + ".pdf")
            #expect(try Data(contentsOf: url) == Data("%PDF-1.4 as it was".utf8))
        }
        // A page of it can be written on and saved like any other.
        let ink = try stroke(pages[7].id)
        library.saveElements([ink], on: pages[7].id, in: book.id)
        #expect(DeviceLibrary(root: root).elements(pages[7].id, in: book.id) == [ink])

        // Its file cannot be copied: nothing of it is left.
        let other = notebook(Ids.next(), title: "Gone")
        #expect(!library.addNotebook(other, pages: [], file: source.appendingPathExtension("missing"), hash: hash, mime: "application/pdf"))
        #expect(library.notebook(other.id) == nil)
        #expect(!FileManager.default.fileExists(atPath: root.appendingPathComponent("Gone.bansho").path))
        #expect(DeviceLibrary(root: root).notebook(other.id) == nil)
    }

    @Test("when a notebook was opened stays on the device, in a file readers skip")
    func opened() throws {
        let root = scratch()
        let library = DeviceLibrary(root: root)
        let book = notebook(Ids.next(), title: "Opened")
        library.saveNotebook(book)
        library.markOpened(book.id, at: 1_800_000_000_000)
        #expect(DeviceLibrary(root: root).notebook(book.id)?.openedAt == 1_800_000_000_000)
        #expect(FileManager.default.fileExists(atPath: root.appendingPathComponent(".opened.json").path))
    }
}
