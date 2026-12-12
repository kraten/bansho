import BanshoModel
import UIKit

// What the canvas does when the chrome asks: Android's EditorRoute callbacks,
// carried out by its InkCanvasView and EditorSession.
extension EditorCanvasView: EditorCanvasActions {
    func toolChanged(from old: Tool) {
        let tool = editor.tools.tool
        commitText()
        if tool != .lasso { clearSelection() }
        toolsChanged()
        chromeChanged()
    }

    func finishTyping() { commitText() }

    func rename(_ title: String) {
        let cleaned = Self.cleanTitle(title)
        session.rename(cleaned)
        editor.title = cleaned
    }

    func undo() {
        commitText()
        session.undo()
        syncUndo()
    }

    func redo() {
        commitText()
        session.redo()
        syncUndo()
    }

    func goToPage(_ index: Int) { showPage(index, animated: true) }

    func addPage(after index: Int) {
        let added = session.addPage(after: index)
        syncUndo()
        showPage(added, animated: true)
    }

    func duplicatePage(_ index: Int) {
        let added = session.duplicatePage(index)
        syncUndo()
        if added >= 0 { showPage(added, animated: true) }
    }

    func deletePage(_ index: Int) {
        session.deletePage(index)
        syncUndo()
    }

    func movePage(from: Int, to: Int) {
        session.movePage(from: from, to: to)
        syncUndo()
    }

    func setPaper(_ index: Int, _ paper: Paper) {
        session.setPaper(index, paper)
        syncUndo()
    }

    func fitWidth() {
        if editor.pageFlow == .horizontal {
            showPage(turnedPage, animated: false)
        } else {
            surface.fitWidth()
        }
        redrawPages()
    }

    func exportPdf() {}

    func clearPage(_ index: Int) {
        session.clearPage(index)
        syncUndo()
    }

    func placeSticker(_ key: String, tint: UInt32) { placeStickerNow(key, tint: tint) }
    func addPicture() { pickPicture() }
    func addWeb(_ url: String, preview: Bool) { addWebNow(url, preview: preview) }
    func addTable(rows: Int, columns: Int) { placeTable(rows: rows, columns: columns) }
    func deleteSelection() { deleteSelected() }
    func duplicateSelection() { duplicateSelected() }
    func recolorSelection(_ argb: UInt32) { recolourSelected(argb) }
    func restyleWords(_ edit: WordsEdit) { restyleSelectedWords(edit) }
    func restyleSelection(_ edit: StyleEdit) { restyleSelectedShapes(edit) }
    func arrangeSelection(_ move: Arrange) { arrangeSelected(move) }
    func linkSelection(_ link: String?) { linkSelected(link) }
    func editTable(_ change: (TableElement) -> TableElement) { editSelectedTable(change) }
    func openLink(_ link: String) { followLink(link) }

    func lockChanged() {
        if editor.locked {
            abortGesture()
            commitText()
            clearSelection()
        }
        toolsChanged()
    }

    func pageFlowChanged() {
        let page = editor.currentPage
        abortGesture()
        commitText()
        clearSelection()
        turnedPage = page
        surface.layout = NotebookLayout(sizes: session.pages.map(\.size), horizontal: editor.pageFlow == .horizontal)
        surface.layoutIfNeeded()
        rebuildInk()
        layoutPages()
        redrawPages()
        showPage(page, animated: false)
    }

    /// The page alone: the controls went away or came back. Fingers only move the page while they are away.
    func focusChanged() {
        if editor.focused {
            commitText()
            clearSelection()
        }
        toolsChanged()
    }

    /// Android's `LibraryRepository.cleanTitle`: no control characters, trimmed, at most 120 long.
    static func cleanTitle(_ raw: String, fallback: String = S.untitled) -> String {
        let cleaned = String(raw.unicodeScalars.filter { !CharacterSet.controlCharacters.contains($0) })
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let short = String(cleaned.prefix(120)).trimmingCharacters(in: .whitespacesAndNewlines)
        return short.isEmpty ? fallback : short
    }
}
