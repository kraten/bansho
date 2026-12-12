import BanshoModel
import Foundation

/// One page of the open notebook, as the session keeps it.
struct SessionPage: Identifiable, Equatable {
    let id: String
    var orderKey: String
    var size: PageSize
    var paper: Paper
    /// Rises whenever the page would look different, so thumbnails know to refresh.
    var version: Int = 0
}

/// Where the session reads and writes the notebook. The app's own store
/// keeps it in the folder format on the device; tests and snapshots keep it
/// in memory.
@MainActor
protocol NotebookStorage: AnyObject {
    /// The notebook's title and pages in order, or nil when it is gone or in the trash.
    func open() -> (title: String, paper: Paper, size: PageSize, pages: [SessionPage])?
    /// Everything on a page.
    func strokes(_ pageId: String) -> [StrokeElement]
    func savePage(_ page: SessionPage)
    func deletePage(_ pageId: String)
    /// Saves a page's whole contents.
    func saveStrokes(_ strokes: [StrokeElement], on pageId: String)
    func rename(_ title: String)
}

/// The open notebook: its pages, what is on them, undo history and saving.
/// Android's `EditorSession`, step for step.
///
/// A change is applied to memory at once, so the screen never waits for
/// storage, recorded for undo, and saved.
@MainActor
final class EditorSession {
    enum Status { case loading, ready, missing }

    private(set) var status: Status = .loading
    private(set) var title = ""
    private(set) var pages: [SessionPage] = []
    private(set) var canUndo = false
    private(set) var canRedo = false
    private var notebookPaper: Paper = .default
    private var notebookSize: PageSize = .a4
    private var ink: [String: [StrokeElement]] = [:]
    private var history: [Edit] = []
    private var undone: [Edit] = []
    private var live: LiveEdit?
    private var lastZ: Int64 = 0
    private let storage: NotebookStorage

    var onPagesChanged: () -> Void = {}
    var onInkChanged: (String) -> Void = { _ in }

    init(storage: NotebookStorage) {
        self.storage = storage
    }

    func open() {
        guard let loaded = storage.open() else {
            status = .missing
            return
        }
        title = loaded.title
        notebookPaper = loaded.paper
        notebookSize = loaded.size
        pages = loaded.pages
        if pages.isEmpty {
            // A notebook always has a page to write on.
            let page = SessionPage(id: Ids.next(), orderKey: OrderKey.first, size: loaded.size, paper: loaded.paper)
            pages = [page]
            storage.savePage(page)
        }
        for page in pages {
            let strokes = storage.strokes(page.id).sorted { $0.z < $1.z }
            ink[page.id] = strokes
            if let top = strokes.last?.z { lastZ = max(lastZ, top) }
        }
        status = .ready
        onPagesChanged()
    }

    func strokes(_ pageId: String) -> [StrokeElement] { ink[pageId] ?? [] }

    func indexOf(_ pageId: String) -> Int? { pages.firstIndex { $0.id == pageId } }

    /// A stacking value above everything this session has seen.
    func nextZ() -> Int64 {
        lastZ = max(lastZ + 1, Int64(Date().timeIntervalSince1970 * 1000) << 16)
        return lastZ
    }

    func rename(_ title: String) {
        self.title = title
        storage.rename(title)
    }

    // MARK: Ink edits

    /// Adds finished strokes to a page as one undo step.
    func addStrokes(_ added: [StrokeElement], to pageId: String) {
        if added.isEmpty { return }
        commit(.ink(pageId: pageId, removed: [], added: added))
    }

    /// Replaces ink on a page as one undo step: recolour, move, delete, duplicate.
    func replace(on pageId: String, removed: [StrokeElement], added: [StrokeElement]) {
        if removed.isEmpty, added.isEmpty { return }
        commit(.ink(pageId: pageId, removed: removed, added: added))
    }

    /// Removes everything written on a page, as one step that can be undone.
    func clearPage(_ index: Int) {
        guard let page = pages[safe: index], let all = ink[page.id], !all.isEmpty else { return }
        replace(on: page.id, removed: all, added: [])
    }

    /// Starts an edit that is shown while it happens (an eraser drag) but only
    /// becomes one undo step, and is only saved, when `endLive` commits it.
    func beginLive() {
        endLive(commit: true)
        live = LiveEdit()
    }

    func applyLive(on pageId: String, removed: [StrokeElement], added: [StrokeElement]) {
        guard let edit = live else { return }
        edit.record(pageId, removed: removed, added: added)
        applyToMemory(pageId, removed: removed, added: added)
    }

    func endLive(commit: Bool) {
        guard let edit = live else { return }
        live = nil
        let net = edit.net()
        if net.isEmpty { return }
        if commit {
            history.append(net.count == 1 ? net[0] : .batch(net))
            undone.removeAll()
            for case let .ink(pageId, _, _) in net { persist(pageId) }
            refreshUndoState()
        } else {
            for case let .ink(pageId, removed, added) in net.reversed() { applyToMemory(pageId, removed: added, added: removed) }
        }
    }

    // MARK: Page edits

    /// Adds a blank page after `afterIndex` (or first, when it is -1).
    @discardableResult
    func addPage(after afterIndex: Int, paper: Paper? = nil) -> Int {
        let reference = pages[safe: max(afterIndex, 0)]
        let page = SessionPage(
            id: Ids.next(),
            orderKey: keyBetween(afterIndex, afterIndex + 1),
            size: reference?.size ?? notebookSize,
            paper: paper ?? reference?.paper ?? notebookPaper
        )
        commit(.insertPage(index: afterIndex + 1, page: page, strokes: []))
        return afterIndex + 1
    }

    /// A copy of the page and its ink, placed right after it.
    @discardableResult
    func duplicatePage(_ index: Int) -> Int {
        guard let source = pages[safe: index] else { return -1 }
        var page = source
        page = SessionPage(id: Ids.next(), orderKey: keyBetween(index, index + 1), size: source.size, paper: source.paper)
        let copies = (ink[source.id] ?? []).map { stroke -> StrokeElement in
            var copy = stroke
            copy.id = Ids.next()
            copy.z = nextZ()
            return copy
        }
        commit(.insertPage(index: index + 1, page: page, strokes: copies))
        return index + 1
    }

    /// Deletes a page. The last remaining page cannot be deleted.
    @discardableResult
    func deletePage(_ index: Int) -> Bool {
        guard let page = pages[safe: index], pages.count > 1 else { return false }
        commit(.removePage(index: index, page: page, strokes: ink[page.id] ?? []))
        return true
    }

    func movePage(from: Int, to: Int) {
        guard from != to, pages.indices.contains(from), pages.indices.contains(to) else { return }
        let page = pages[from]
        var remaining = pages
        remaining.remove(at: from)
        let before = to - 1 >= 0 ? remaining[safe: to - 1]?.orderKey : nil
        let after = remaining[safe: to]?.orderKey
        commit(.movePage(pageId: page.id, from: from, to: to, fromKey: page.orderKey, toKey: newKey(before, after)))
    }

    func setPaper(_ index: Int, _ paper: Paper) {
        guard let page = pages[safe: index], page.paper != paper else { return }
        commit(.changePaper(pageId: page.id, before: page.paper, after: paper))
    }

    private func keyBetween(_ lower: Int, _ upper: Int) -> String {
        newKey(lower >= 0 ? pages[safe: lower]?.orderKey : nil, pages[safe: upper]?.orderKey)
    }

    private func newKey(_ lower: String?, _ upper: String?) -> String {
        let key: String?
        switch (lower, upper) {
        case (nil, nil): key = OrderKey.first
        case (let lower?, nil): key = try? OrderKey.after(lower)
        case (nil, let upper?): key = try? OrderKey.before(upper)
        // Two devices can mint the same key; then there is no room between them.
        case (let lower?, let upper?):
            key = OrderKey.compare(lower, upper) >= 0 ? try? OrderKey.after(lower) : try? OrderKey.between(lower, upper)
        }
        return key ?? OrderKey.first
    }

    // MARK: Undo

    func undo() {
        endLive(commit: true)
        guard let edit = history.popLast() else { return }
        apply(edit.inverted)
        undone.append(edit)
        refreshUndoState()
    }

    func redo() {
        endLive(commit: true)
        guard let edit = undone.popLast() else { return }
        apply(edit)
        history.append(edit)
        refreshUndoState()
    }

    private func commit(_ edit: Edit) {
        endLive(commit: true)
        apply(edit)
        history.append(edit)
        undone.removeAll()
        refreshUndoState()
    }

    private func refreshUndoState() {
        canUndo = !history.isEmpty
        canRedo = !undone.isEmpty
    }

    private func apply(_ edit: Edit) {
        switch edit {
        case let .ink(pageId, removed, added):
            applyToMemory(pageId, removed: removed, added: added)
            persist(pageId)
        case let .batch(edits):
            edits.forEach(apply)
        case let .insertPage(index, page, strokes):
            pages.insert(page, at: min(max(index, 0), pages.count))
            ink[page.id] = strokes
            storage.savePage(page)
            storage.saveStrokes(strokes, on: page.id)
            onPagesChanged()
        case let .removePage(_, page, _):
            pages.removeAll { $0.id == page.id }
            ink[page.id] = nil
            storage.deletePage(page.id)
            onPagesChanged()
        case let .movePage(pageId, _, to, _, toKey):
            guard let index = indexOf(pageId) else { return }
            var page = pages.remove(at: index)
            page.orderKey = toKey
            pages.insert(page, at: min(max(to, 0), pages.count))
            storage.savePage(page)
            onPagesChanged()
        case let .changePaper(pageId, _, after):
            guard let index = indexOf(pageId) else { return }
            pages[index].paper = after
            pages[index].version += 1
            storage.savePage(pages[index])
            onPagesChanged()
        }
    }

    private func applyToMemory(_ pageId: String, removed: [StrokeElement], added: [StrokeElement]) {
        guard let index = indexOf(pageId) else { return }
        let gone = Set(removed.map(\.id))
        var strokes = (ink[pageId] ?? []).filter { !gone.contains($0.id) }
        strokes.append(contentsOf: added)
        strokes.sort { $0.z < $1.z }
        ink[pageId] = strokes
        if let top = added.map(\.z).max() { lastZ = max(lastZ, top) }
        pages[index].version += 1
        onInkChanged(pageId)
    }

    private func persist(_ pageId: String) {
        guard indexOf(pageId) != nil else { return }
        storage.saveStrokes(ink[pageId] ?? [], on: pageId)
    }

    // MARK: Edit types

    private indirect enum Edit {
        case ink(pageId: String, removed: [StrokeElement], added: [StrokeElement])
        case batch([Edit])
        case insertPage(index: Int, page: SessionPage, strokes: [StrokeElement])
        case removePage(index: Int, page: SessionPage, strokes: [StrokeElement])
        case movePage(pageId: String, from: Int, to: Int, fromKey: String, toKey: String)
        case changePaper(pageId: String, before: Paper, after: Paper)

        var inverted: Edit {
            switch self {
            case let .ink(pageId, removed, added): .ink(pageId: pageId, removed: added, added: removed)
            case let .batch(edits): .batch(edits.reversed().map(\.inverted))
            case let .insertPage(index, page, strokes): .removePage(index: index, page: page, strokes: strokes)
            case let .removePage(index, page, strokes): .insertPage(index: index, page: page, strokes: strokes)
            case let .movePage(pageId, from, to, fromKey, toKey): .movePage(pageId: pageId, from: to, to: from, fromKey: toKey, toKey: fromKey)
            case let .changePaper(pageId, before, after): .changePaper(pageId: pageId, before: after, after: before)
            }
        }
    }

    /// Collects the steps of a live edit and reduces them to their net effect:
    /// which elements that existed beforehand are gone, and which new ones
    /// remain. A piece created and erased again within the same drag is never saved.
    private final class LiveEdit {
        private var order: [String] = []
        private var removedOriginals: [String: [(String, StrokeElement)]] = [:]
        private var addedNow: [String: [(String, StrokeElement)]] = [:]

        func record(_ pageId: String, removed: [StrokeElement], added: [StrokeElement]) {
            if !order.contains(pageId) { order.append(pageId) }
            for element in removed {
                if let at = addedNow[pageId]?.firstIndex(where: { $0.0 == element.id }) {
                    addedNow[pageId]?.remove(at: at)
                } else {
                    removedOriginals[pageId, default: []].append((element.id, element))
                }
            }
            for element in added { addedNow[pageId, default: []].append((element.id, element)) }
        }

        func net() -> [Edit] {
            order.compactMap { pageId in
                let removed = removedOriginals[pageId]?.map(\.1) ?? []
                let added = addedNow[pageId]?.map(\.1) ?? []
                return removed.isEmpty && added.isEmpty ? nil : .ink(pageId: pageId, removed: removed, added: added)
            }
        }
    }
}
