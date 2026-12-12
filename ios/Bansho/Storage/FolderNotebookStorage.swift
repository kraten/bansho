import BanshoModel
import Foundation

/// One notebook of the device's library, as the editor's session reads and
/// writes it: every kind of thing on its pages, and the files its pictures use.
@MainActor
final class FolderNotebookStorage: NotebookStorage {
    let notebookId: String
    private let library: DeviceLibrary
    /// Each page's PDF background, which the editor does not change but must keep when it saves the page.
    private var pdfs: [String: PdfRef] = [:]

    init(notebookId: String, library: DeviceLibrary) {
        self.notebookId = notebookId
        self.library = library
    }

    func open() -> (title: String, paper: Paper, size: PageSize, pages: [SessionPage])? {
        guard let notebook = library.notebook(notebookId), notebook.trashedAt == nil else { return nil }
        library.markOpened(notebookId, at: HlcClock.systemMillis())
        let pages = library.pages(notebookId)
        for page in pages { pdfs[page.id] = page.pdf }
        return (
            notebook.title,
            notebook.paper,
            notebook.pageSize,
            pages.map { SessionPage(id: $0.id, orderKey: $0.orderKey, size: $0.size, paper: $0.paper) }
        )
    }

    func elements(_ pageId: String) -> [PageElement] {
        library.elements(pageId, in: notebookId)
    }

    func savePage(_ page: SessionPage) {
        library.savePage(Page(id: page.id, notebookId: notebookId, orderKey: page.orderKey, size: page.size, paper: page.paper, pdf: pdfs[page.id]))
    }

    func deletePage(_ pageId: String) {
        library.deletePage(pageId, in: notebookId)
    }

    func saveElements(_ elements: [PageElement], on pageId: String) {
        library.saveElements(elements, on: pageId, in: notebookId)
    }

    func rename(_ title: String) {
        guard var notebook = library.notebook(notebookId) else { return }
        notebook.title = title
        library.saveNotebook(notebook)
    }

    func storeFile(_ data: Data, mime: String?) -> String? {
        library.storeFile(data, mime: mime, in: notebookId)
    }

    func file(_ hash: String) -> Data? {
        library.fileURL(hash, in: notebookId).flatMap { try? Data(contentsOf: $0) }
    }
}
