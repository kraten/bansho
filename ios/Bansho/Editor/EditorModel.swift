import BanshoModel
import SwiftUI

/// A page as the editor chrome needs to know it.
struct PageInfo: Identifiable, Equatable {
    let id: String
    /// 1-based position in the notebook.
    var number: Int
    var paper: Paper
    var size: PageSize
    /// Changes whenever the page would look different, so thumbnails know to refresh.
    var version: Int
}

/// What the editor chrome needs to know about a live selection.
struct SelectionInfo: Equatable {
    /// The selection's box in the canvas's coordinates (points from the canvas's top left).
    var box: CGRect
    var count: Int
    /// False when nothing selected takes a colour: stickers that are pictures, not ink or line art.
    var canRecolour: Bool = true
    /// How the shapes and lines among the selection look, or nil when there are none.
    var look: SelectionLook? = nil
    /// Where the selection leads, when all of it leads to the same place; nil otherwise.
    var link: String? = nil
    /// The table, when a table alone is selected.
    var table: TableElement? = nil
    /// How the boxes of words among the selection are set, or nil when there are none.
    var words: SelectionWords? = nil
    /// True when a picture alone is selected.
    var picture: Bool = false
}

/// How the boxes of words in a selection are set, for the bar's controls: as
/// the first of them is, except for the font, which is nil when they differ.
struct SelectionWords: Equatable {
    var font: String?
    var fontSize: Float
    var look: TextLook
}

/// The look of the shapes and lines selected: the first one's style, and
/// which options apply. A value the selected ones do not share is nil.
struct SelectionLook: Equatable {
    var style: VectorStyle
    var lines: Bool
    var boxes: Bool
    var roundable: Bool
    /// The kind of shape, when every one selected is a shape of the same kind.
    var kind: VectorKind?
    /// The kind of line, when every one selected is a line of the same kind.
    var lineType: LineType?
    var startHead: LineHead?
    var endHead: LineHead?
}

/// A change to how the boxes of words selected are set.
enum WordsEdit: Equatable {
    case font(String)
    case size(Float)
    case bold(Bool)
    case italic(Bool)
    case underline(Bool)
    case strike(Bool)
    case align(TextAlign)
}

/// A change to the look of the shapes and lines selected.
enum StyleEdit: Equatable {
    case stroke(UInt32)
    case background(UInt32)
    case fill(VectorFillStyle)
    case width(Float)
    case line(VectorStrokeStyle)
    case sloppiness(Int)
    case edges(Bool)
    case opacity(Int)
    case startHead(LineHead)
    case endHead(LineHead)
    case kind(VectorKind)
    case type(LineType)
}

/// The editor of one notebook: what the chrome shows and everything it can
/// ask for. Android splits this between `EditorViewModel` and
/// `EditorSession`; here one observable object holds the chrome's state, and
/// the canvas (`EditorCanvas`) does the work on the pages through it.
@MainActor
@Observable
final class EditorModel {
    enum Status { case loading, ready, missing }

    var status: Status = .loading
    var title: String = ""
    var pages: [PageInfo] = []
    /// The page in view, from 0.
    var currentPage: Int = 0
    /// Zoom relative to fitting the page's width.
    var zoomPercent: Int = 100
    var tools = ToolState() {
        didSet { if tools != oldValue { toolsChanged(oldValue) } }
    }
    var canUndo = false
    var canRedo = false
    var selection: SelectionInfo?
    /// Locked for reading: pages turn and zoom, but nothing on them can change.
    var locked = false
    var pageFlow: PageFlow = .vertical
    /// Words are being typed: the keyboard is up, and the tray steps aside for it.
    var typing = false
    /// Everything but the pages is put away.
    var focused = false {
        didSet { if focused != oldValue { canvas?.focusChanged() } }
    }
    var saveFailed = false
    /// True while the preview of a web address being added is fetched.
    var fetchingPreview = false
    /// Why the last picture asked for did not come in, until that has been read.
    var pictureFailure: String?
    /// How far writing the notebook out as a PDF has got, or nil while it is not being written.
    var exporting: ExportProgress?
    /// What came of the last export, until it has been read.
    var exportNotice: String?

    /// Leaves the editor for the library.
    var onBack: () -> Void = {}
    /// Saves the tools when they change; the settings keep them for every notebook.
    var onToolsSaved: (ToolState) -> Void = { _ in }
    /// Keeps the lock of this notebook, on this device.
    var onLockSaved: (Bool) -> Void = { _ in }
    /// Keeps how pages follow each other, for every notebook.
    var onPageFlowSaved: (PageFlow) -> Void = { _ in }
    /// Writes the notebook out as a PDF; set by the editor's host.
    var onExport: (() -> Void)?
    /// A file written for the share sheet, until it has been handed off.
    var shareFile: URL?
    /// A small picture of a page as it looks, for the pages sheet; drawn by the canvas, nil until it is there.
    var pagePicture: (PageInfo) -> CGImage? = { _ in nil }
    /// Rises when a picture that was not there when `pagePicture` was asked for it has been made.
    var picturesMade = 0
    /// Asked by the chrome; carried out by the canvas, which knows the pages.
    weak var canvas: EditorCanvasActions?

    private func toolsChanged(_ old: ToolState) {
        onToolsSaved(tools)
        if old.tool != tools.tool { canvas?.toolChanged(from: old.tool) }
    }

    // MARK: What the chrome asks for

    func back() {
        canvas?.finishTyping()
        onBack()
    }

    func rename(_ title: String) { canvas?.rename(title) }
    func undo() { canvas?.undo() }
    func redo() { canvas?.redo() }
    func goToPage(_ index: Int) { canvas?.goToPage(index) }
    func addPage(after index: Int) { canvas?.addPage(after: index) }
    func duplicatePage(_ index: Int) { canvas?.duplicatePage(index) }
    func deletePage(_ index: Int) { canvas?.deletePage(index) }
    func movePage(from: Int, to: Int) { canvas?.movePage(from: from, to: to) }
    func setPaper(_ index: Int, _ paper: Paper) { canvas?.setPaper(index, paper) }
    func fitWidth() { canvas?.fitWidth() }
    func exportPdf() {
        if let onExport { onExport() } else { canvas?.exportPdf() }
    }
    func clearPage(_ index: Int) { canvas?.clearPage(index) }
    func placeSticker(_ key: String, _ tint: UInt32) { canvas?.placeSticker(key, tint: tint) }
    func addPicture() { canvas?.addPicture() }
    func addWeb(_ url: String, _ preview: Bool) { canvas?.addWeb(url, preview: preview) }
    func addTable(_ rows: Int, _ columns: Int) { canvas?.addTable(rows: rows, columns: columns) }
    func deleteSelection() { canvas?.deleteSelection() }
    func duplicateSelection() { canvas?.duplicateSelection() }
    func recolorSelection(_ argb: UInt32) { canvas?.recolorSelection(argb) }
    func restyleWords(_ edit: WordsEdit) { canvas?.restyleWords(edit) }
    func restyleSelection(_ edit: StyleEdit) { canvas?.restyleSelection(edit) }
    func arrangeSelection(_ move: Arrange) { canvas?.arrangeSelection(move) }
    func linkSelection(_ link: String?) { canvas?.linkSelection(link) }
    func editTable(_ change: (TableElement) -> TableElement) { canvas?.editTable(change) }
    func clearSelection() { canvas?.clearSelection() }
    func openLink(_ link: String) { canvas?.openLink(link) }

    func setLocked(_ locked: Bool) {
        if locked { canvas?.clearSelection() }
        self.locked = locked
        onLockSaved(locked)
        canvas?.lockChanged()
    }

    func setPageFlow(_ flow: PageFlow) {
        pageFlow = flow
        onPageFlowSaved(flow)
        canvas?.pageFlowChanged()
    }
}

/// Pages written of a notebook being written out.
struct ExportProgress: Equatable {
    var done: Int
    var total: Int
}

/// What the canvas does for the chrome.
@MainActor
protocol EditorCanvasActions: AnyObject {
    func toolChanged(from old: Tool)
    func finishTyping()
    func rename(_ title: String)
    func undo()
    func redo()
    func goToPage(_ index: Int)
    func addPage(after index: Int)
    func duplicatePage(_ index: Int)
    func deletePage(_ index: Int)
    func movePage(from: Int, to: Int)
    func setPaper(_ index: Int, _ paper: Paper)
    func fitWidth()
    func exportPdf()
    func clearPage(_ index: Int)
    func placeSticker(_ key: String, tint: UInt32)
    func addPicture()
    func addWeb(_ url: String, preview: Bool)
    func addTable(rows: Int, columns: Int)
    func deleteSelection()
    func duplicateSelection()
    func recolorSelection(_ argb: UInt32)
    func restyleWords(_ edit: WordsEdit)
    func restyleSelection(_ edit: StyleEdit)
    func arrangeSelection(_ move: Arrange)
    func linkSelection(_ link: String?)
    func editTable(_ change: (TableElement) -> TableElement)
    func clearSelection()
    func openLink(_ link: String)
    func lockChanged()
    func pageFlowChanged()
    /// The controls went away, or came back.
    func focusChanged()
    /// Pictures and PDFs of this notebook came from another device.
    func filesArrived(_ hashes: Set<String>)
}
