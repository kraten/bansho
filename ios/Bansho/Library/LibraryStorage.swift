import BanshoModel
import Foundation

/// The library kept on the device, in the files of the linked-folder format
/// (`DeviceLibrary`), so what is written here reads on Android, in the
/// connector for Claude and on the web.
@MainActor
final class FolderLibraryPersistence: LibraryPersistence {
    private let library: DeviceLibrary
    /// The folders as the shelf last read or saved them. Saving writes only what the shelf changed since, so
    /// a folder another device made, changed or deleted in the meantime stays as that device left it.
    private var known: [String: Folder] = [:]

    init(_ library: DeviceLibrary) {
        self.library = library
    }

    func load() throws -> LibraryContents {
        library.load()
        known = Self.byId(library.liveFolders)
        let notebooks = library.liveNotebooks.map { notebook in
            let pages = library.pages(notebook.id)
            return NotebookSummary(
                notebook: notebook,
                pageCount: pages.count,
                firstPageId: pages.first?.id,
                // The device library keeps when ink last changed as the notebook's time of change.
                contentAt: notebook.updatedAt
            )
        }
        return LibraryContents(notebooks: notebooks, folders: library.liveFolders)
    }

    func saveNotebook(_ summary: NotebookSummary) throws {
        var notebook = summary.notebook
        notebook.updatedAt = summary.contentAt
        let known = library.notebook(notebook.id)
        if let known, sameRow(known, notebook) {
            // Only when it was opened changed: that is the device's own business, kept apart from the record.
            if known.openedAt != notebook.openedAt { library.markOpened(notebook.id, at: notebook.openedAt) }
            return
        }
        library.saveNotebook(notebook)
        if known == nil {
            // A new notebook starts with one blank page of its paper and size.
            library.savePage(Page(
                id: Ids.next(nowMillis: notebook.createdAt),
                notebookId: notebook.id,
                orderKey: OrderKey.first,
                size: notebook.pageSize,
                paper: notebook.paper,
                pdf: nil
            ))
        }
        if known?.openedAt != notebook.openedAt { library.markOpened(notebook.id, at: notebook.openedAt) }
    }

    func importNotebook(_ summary: NotebookSummary, pages: [Page], pdf: PdfImporter.Taken) throws {
        var notebook = summary.notebook
        notebook.updatedAt = summary.contentAt
        guard library.addNotebook(notebook, pages: pages, file: pdf.file, hash: pdf.hash, mime: PdfImporter.mime) else {
            throw PdfImporter.Failure.unreadable
        }
    }

    func saveFolders(_ folders: [Folder]) throws {
        let kept = Self.byId(folders)
        for folder in folders {
            // Only what changed is written again, so the rest keep their stamps.
            if let was = known[folder.id], was.name == folder.name, was.parentId == folder.parentId, was.colour == folder.colour {
                continue
            }
            library.saveFolder(folder)
        }
        for id in known.keys where kept[id] == nil {
            library.deleteFolder(id)
        }
        known = kept
    }

    private static func byId(_ folders: [Folder]) -> [String: Folder] {
        Dictionary(folders.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
    }

    func deleteNotebook(id: String) throws {
        library.deleteNotebookForever(id)
    }

    func duplicateNotebook(_ sourceId: String, as copy: NotebookSummary) throws {
        var notebook = copy.notebook
        notebook.updatedAt = copy.contentAt
        library.saveNotebook(notebook)
        var files = Set<String>()
        for page in library.pages(sourceId) {
            var twin = page
            twin.id = Ids.next()
            twin.notebookId = notebook.id
            if let pdf = page.pdf { files.insert(pdf.blobHash) }
            // The files the page uses go with it, so the copy stands on its own.
            let elements = library.elements(page.id, in: sourceId).map { element -> PageElement in
                switch element {
                case .image(let image): files.insert(image.blob)
                case .web(let web): if let image = web.image { files.insert(image) }
                default: break
                }
                return renamed(element, pageId: twin.id)
            }
            for hash in files {
                guard let url = library.fileURL(hash, in: sourceId), let data = try? Data(contentsOf: url) else { continue }
                _ = library.storeFile(data, mime: mime(url.pathExtension), in: notebook.id)
            }
            files.removeAll()
            library.savePage(twin)
            library.saveElements(elements, on: twin.id, in: notebook.id)
        }
        library.markOpened(notebook.id, at: notebook.openedAt)
    }

    /// Whether two notebooks hold the same row, when each was opened aside.
    private func sameRow(_ a: Notebook, _ b: Notebook) -> Bool {
        a.title == b.title && a.folderId == b.folderId && a.cover == b.cover && a.paper == b.paper
            && a.pageSize == b.pageSize && a.favorite == b.favorite && a.createdAt == b.createdAt
            && a.updatedAt == b.updatedAt && a.trashedAt == b.trashedAt
    }

    /// The same thing under a new id, on another page.
    private func renamed(_ element: PageElement, pageId: String) -> PageElement {
        let id = Ids.next()
        switch element {
        case .stroke(var item): item.id = id; item.pageId = pageId; return .stroke(item)
        case .sticker(var item): item.id = id; item.pageId = pageId; return .sticker(item)
        case .text(var item): item.id = id; item.pageId = pageId; return .text(item)
        case .image(var item): item.id = id; item.pageId = pageId; return .image(item)
        case .vector(var item): item.id = id; item.pageId = pageId; return .vector(item)
        case .web(var item): item.id = id; item.pageId = pageId; return .web(item)
        case .table(var item): item.id = id; item.pageId = pageId; return .table(item)
        }
    }

    private func mime(_ ext: String) -> String? {
        switch ext.lowercased() {
        case "pdf": "application/pdf"
        case "jpg", "jpeg": "image/jpeg"
        case "png": "image/png"
        case "webp": "image/webp"
        case "gif": "image/gif"
        case "heic": "image/heic"
        default: nil
        }
    }
}
