import BanshoModel
import UIKit

// What the canvas does when the chrome asks: Android's EditorViewModel and
// InkCanvasView between them.
extension EditorCanvasView: EditorCanvasActions {
    func toolChanged(from old: Tool) { toolsChanged() }
    func finishTyping() {}

    func rename(_ title: String) {
        let cleaned = Self.cleanTitle(title)
        session.rename(cleaned)
        editor.title = cleaned
    }

    func undo() { session.undo(); syncUndo() }
    func redo() { session.redo(); syncUndo() }

    func goToPage(_ index: Int) { surface.scrollToPage(index, animated: true) }

    func addPage(after index: Int) {
        let added = session.addPage(after: index)
        syncUndo()
        surface.layoutIfNeeded()
        surface.scrollToPage(added, animated: true)
    }

    func duplicatePage(_ index: Int) {
        let added = session.duplicatePage(index)
        syncUndo()
        if added >= 0 { surface.scrollToPage(added, animated: true) }
    }

    func deletePage(_ index: Int) { session.deletePage(index); syncUndo() }
    func movePage(from: Int, to: Int) { session.movePage(from: from, to: to); syncUndo() }
    func setPaper(_ index: Int, _ paper: Paper) { session.setPaper(index, paper); syncUndo() }
    func fitWidth() { surface.fitWidth() }
    func exportPdf() {}
    func clearPage(_ index: Int) { session.clearPage(index); syncUndo() }
    func placeSticker(_ key: String, tint: UInt32) {}
    func addPicture() {}
    func addWeb(_ url: String, preview: Bool) {}
    func addTable(rows: Int, columns: Int) {}
    func deleteSelection() {}
    func duplicateSelection() {}
    func recolorSelection(_ argb: UInt32) {}
    func restyleWords(_ edit: WordsEdit) {}
    func restyleSelection(_ edit: StyleEdit) {}
    func arrangeSelection(_ move: Arrange) {}
    func linkSelection(_ link: String?) {}
    func editTable(_ change: (TableElement) -> TableElement) {}
    func clearSelection() { editor.selection = nil }
    func openLink(_ link: String) {}
    func lockChanged() { toolsChanged() }
    func pageFlowChanged() {
        surface.layout = NotebookLayout(sizes: session.pages.map(\.size), horizontal: editor.pageFlow == .horizontal)
        setNeedsLayout()
    }

    func syncUndo() {
        editor.canUndo = session.canUndo
        editor.canRedo = session.canRedo
    }

    /// Android's `LibraryRepository.cleanTitle`: no control characters, trimmed, at most 120 long.
    static func cleanTitle(_ raw: String, fallback: String = S.untitled) -> String {
        let cleaned = String(raw.unicodeScalars.filter { !CharacterSet.controlCharacters.contains($0) })
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let short = String(cleaned.prefix(120)).trimmingCharacters(in: .whitespacesAndNewlines)
        return short.isEmpty ? fallback : short
    }
}

/// A notebook kept in memory, for snapshots and before the library store is in.
@MainActor
final class MemoryNotebook: NotebookStorage {
    var title: String
    var pages: [SessionPage]
    var ink: [String: [StrokeElement]] = [:]

    init(title: String, pages: [SessionPage]) {
        self.title = title
        self.pages = pages
    }

    func open() -> (title: String, paper: Paper, size: PageSize, pages: [SessionPage])? {
        (title, .default, .a4, pages)
    }

    func strokes(_ pageId: String) -> [StrokeElement] { ink[pageId] ?? [] }
    func savePage(_ page: SessionPage) {
        if let index = pages.firstIndex(where: { $0.id == page.id }) { pages[index] = page } else { pages.append(page) }
    }
    func deletePage(_ pageId: String) { pages.removeAll { $0.id == pageId } }
    func saveStrokes(_ strokes: [StrokeElement], on pageId: String) { ink[pageId] = strokes }
    func rename(_ title: String) { self.title = title }
}
