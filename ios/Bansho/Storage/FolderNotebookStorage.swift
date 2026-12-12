import BanshoModel
import Foundation

/// One notebook of the device's library, as the editor's session reads and
/// writes it.
@MainActor
final class FolderNotebookStorage: NotebookStorage {
    let notebookId: String
    private let library: DeviceLibrary
    /// What is on each page and not ink, kept so a save of the ink writes it back untouched.
    private var others: [String: [PageElement]] = [:]

    init(notebookId: String, library: DeviceLibrary) {
        self.notebookId = notebookId
        self.library = library
    }

    func open() -> (title: String, paper: Paper, size: PageSize, pages: [SessionPage])? {
        guard let notebook = library.notebook(notebookId), notebook.trashedAt == nil else { return nil }
        library.markOpened(notebookId, at: HlcClock.systemMillis())
        let pages = library.pages(notebookId).map { page in
            SessionPage(id: page.id, orderKey: page.orderKey, size: page.size, paper: page.paper)
        }
        return (notebook.title, notebook.paper, notebook.pageSize, pages)
    }

    func strokes(_ pageId: String) -> [StrokeElement] {
        let elements = library.elements(pageId, in: notebookId)
        others[pageId] = elements.filter { if case .stroke = $0 { false } else { true } }
        return elements.compactMap { if case let .stroke(stroke) = $0 { stroke } else { nil } }
    }

    func savePage(_ page: SessionPage) {
        library.savePage(Page(id: page.id, notebookId: notebookId, orderKey: page.orderKey, size: page.size, paper: page.paper, pdf: nil))
    }

    func deletePage(_ pageId: String) {
        library.deletePage(pageId, in: notebookId)
    }

    func saveStrokes(_ strokes: [StrokeElement], on pageId: String) {
        let ink = strokes.map { stroke -> PageElement in
            var placed = stroke
            placed.pageId = pageId
            return .stroke(placed)
        }
        library.saveElements((others[pageId] ?? []) + ink, on: pageId, in: notebookId)
    }

    func rename(_ title: String) {
        guard var notebook = library.notebook(notebookId) else { return }
        notebook.title = title
        library.saveNotebook(notebook)
    }
}
