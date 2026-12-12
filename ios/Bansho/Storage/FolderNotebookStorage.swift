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
    /// What the editor holds of each page: the ids it read or last saved there. Saving a page
    /// removes only what the editor took away, so what another device added since stays.
    private var known: [String: Set<String>] = [:]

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
        let elements = library.elements(pageId, in: notebookId)
        known[pageId] = Set(elements.map(\.id))
        return elements
    }

    func savePage(_ page: SessionPage) {
        library.savePage(Page(id: page.id, notebookId: notebookId, orderKey: page.orderKey, size: page.size, paper: page.paper, pdf: pdfs[page.id]))
    }

    func deletePage(_ pageId: String) {
        library.deletePage(pageId, in: notebookId)
    }

    func saveElements(_ elements: [PageElement], on pageId: String) {
        let now = Set(elements.map(\.id))
        let removed = (known[pageId] ?? []).subtracting(now)
        // An element saved exactly as it is held keeps its stamp; only what changed is sent.
        library.applyEdit(removed: removed.sorted(), saved: elements, on: pageId, in: notebookId)
        known[pageId] = now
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
