import BanshoModel
import Foundation

/// One page of the open notebook, as the session keeps it.
struct SessionPage: Identifiable, Equatable {
    let id: String
    var orderKey: String
    var size: PageSize
    var paper: Paper
    /// The page of an imported PDF that stands on the paper, under everything else.
    var pdf: PdfRef? = nil
    /// Rises whenever the page would look different, so thumbnails know to refresh.
    var version: Int = 0
}

/// Where the session reads and writes the notebook. The app's own store
/// keeps it in the folder format on the device; tests and snapshots keep it
/// in memory.
///
/// Every call is made on the main thread, and none may wait long: the
/// session applies a change to memory first and only then hands it here.
@MainActor
protocol NotebookStorage: AnyObject {
    /// The notebook's title, its paper and page size for new pages, and its
    /// pages in order; nil when it is gone or in the trash.
    func open() -> (title: String, paper: Paper, size: PageSize, pages: [SessionPage])?
    /// Everything on a page, in any order.
    func elements(_ pageId: String) -> [PageElement]
    /// Saves a page's place, size and paper (a page new or changed).
    func savePage(_ page: SessionPage)
    /// Deletes a page and everything on it.
    func deletePage(_ pageId: String)
    /// Saves a page's whole contents: what is given is all that is on it.
    func saveElements(_ elements: [PageElement], on pageId: String)
    func rename(_ title: String)
    /// Keeps the bytes of a file the pages use (a picture, a preview's
    /// picture) with the notebook, named by the SHA-256 of its bytes; returns
    /// that name, in lower-case hex, or nil when it could not be kept. Keeping
    /// a file already kept only returns its name.
    func storeFile(_ data: Data, mime: String?) -> String?
    /// The bytes kept under `hash`, or nil when there is no such file.
    func file(_ hash: String) -> Data?
    /// Where the file kept under `hash` is, for a PDF, which can be too large
    /// to read whole; nil when there is no such file.
    func fileURL(_ hash: String) -> URL?
}

/// The open notebook: its pages, what is on them, undo history and saving.
/// Android's `EditorSession`, step for step.
///
/// A change is applied to memory at once, so the screen never waits for
/// storage, recorded for undo, and saved. Everything a page holds is a
/// `PageElement`, of any kind, kept in stacking order, the lowest first.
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
    private var contents: [String: [PageElement]] = [:]
    private var history = UndoStack<Edit>()
    private var live: LiveEdit?
    private var lastZ: Int64 = 0
    let storage: NotebookStorage

    /// Pages were added, removed or reordered.
    var onPagesChanged: () -> Void = {}
    /// What is on one page changed.
    var onInkChanged: (String) -> Void = { _ in }
    /// The paper of one page changed.
    var onBackgroundChanged: (String) -> Void = { _ in }
    /// What can be undone or redone may have changed. Told last, once the step is in the history: what an edit
    /// changed on the pages is told before that, when `canUndo` still speaks of the step before it.
    var onUndoChanged: () -> Void = {}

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
            let elements = Self.stacked(storage.elements(page.id))
            contents[page.id] = elements
            if let top = elements.last?.z { lastZ = max(lastZ, top) }
        }
        status = .ready
        onPagesChanged()
    }

    /// Everything on a page, the lowest in the stack first.
    func elements(_ pageId: String) -> [PageElement] { contents[pageId] ?? [] }

    /// The strokes on a page, the lowest first.
    func strokes(_ pageId: String) -> [StrokeElement] {
        elements(pageId).compactMap { if case let .stroke(stroke) = $0 { stroke } else { nil } }
    }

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

    // MARK: Edits to what is on a page

    /// Adds finished strokes, a shape, a sticker or anything else to a page as one undo step.
    func add(_ added: [PageElement], to pageId: String) {
        if added.isEmpty { return }
        commit(.elements(pageId: pageId, removed: [], added: added))
    }

    /// Replaces what is on a page as one undo step: recolour, move, delete, duplicate.
    func replace(on pageId: String, removed: [PageElement], added: [PageElement]) {
        if removed.isEmpty, added.isEmpty { return }
        commit(.elements(pageId: pageId, removed: removed, added: added))
    }

    /// Removes everything on a page, as one step that can be undone.
    func clearPage(_ index: Int) {
        guard let page = pages[safe: index], let all = contents[page.id], !all.isEmpty else { return }
        replace(on: page.id, removed: all, added: [])
    }

    /// Starts an edit that is shown while it happens (an eraser drag) but only
    /// becomes one undo step, and is only saved, when `endLive` commits it.
    func beginLive() {
        endLive(commit: true)
        live = LiveEdit()
    }

    /// True while a live edit is open.
    var isLive: Bool { live != nil }

    /// Applies one step of the live edit to memory.
    func applyLive(on pageId: String, removed: [PageElement], added: [PageElement]) {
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
            // Memory already shows the result; record it and save it.
            history.record(net.count == 1 ? net[0] : .batch(net))
            for case let .elements(pageId, _, _) in net { persist(pageId) }
            refreshUndoState()
        } else {
            for case let .elements(pageId, removed, added) in net.reversed() {
                applyToMemory(pageId, removed: added, added: removed)
            }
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
            // A page added inside a PDF keeps the size of its neighbour, on the notebook's own paper.
            size: reference?.size ?? notebookSize,
            paper: paper ?? (reference?.pdf == nil ? reference?.paper : nil) ?? notebookPaper
        )
        commit(.insertPage(index: afterIndex + 1, page: page, elements: []))
        return afterIndex + 1
    }

    /// A copy of the page, its PDF and everything on it, placed right after it.
    @discardableResult
    func duplicatePage(_ index: Int) -> Int {
        guard let source = pages[safe: index] else { return -1 }
        let page = SessionPage(id: Ids.next(), orderKey: keyBetween(index, index + 1), size: source.size, paper: source.paper, pdf: source.pdf)
        let copies = (contents[source.id] ?? []).map { element in
            element.duplicated(id: Ids.next(), pageId: page.id, z: nextZ(), transform: element.transform)
        }
        commit(.insertPage(index: index + 1, page: page, elements: copies))
        return index + 1
    }

    /// Deletes a page. The last remaining page cannot be deleted.
    @discardableResult
    func deletePage(_ index: Int) -> Bool {
        guard let page = pages[safe: index], pages.count > 1 else { return false }
        commit(.removePage(index: index, page: page, elements: contents[page.id] ?? []))
        return true
    }

    func movePage(from: Int, to: Int) {
        guard from != to, pages.indices.contains(from), pages.indices.contains(to) else { return }
        let page = pages[from]
        // Neighbours at the destination, once the page has been lifted out.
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
        guard let edit = history.takeUndo() else { return }
        apply(edit.inverted)
        refreshUndoState()
    }

    func redo() {
        endLive(commit: true)
        guard let edit = history.takeRedo() else { return }
        apply(edit)
        refreshUndoState()
    }

    private func commit(_ edit: Edit) {
        endLive(commit: true)
        apply(edit)
        history.record(edit)
        refreshUndoState()
    }

    private func refreshUndoState() {
        canUndo = history.canUndo
        canRedo = history.canRedo
        onUndoChanged()
    }

    private func apply(_ edit: Edit) {
        switch edit {
        case let .elements(pageId, removed, added):
            applyToMemory(pageId, removed: removed, added: added)
            persist(pageId)
        case let .batch(edits):
            edits.forEach(apply)
        case let .insertPage(index, page, elements):
            pages.insert(page, at: min(max(index, 0), pages.count))
            contents[page.id] = elements
            if let top = elements.map(\.z).max() { lastZ = max(lastZ, top) }
            storage.savePage(page)
            // Restores what was on it too, when this is the undo of a page deletion.
            storage.saveElements(elements, on: page.id)
            onPagesChanged()
        case let .removePage(_, page, _):
            pages.removeAll { $0.id == page.id }
            contents[page.id] = nil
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
            onBackgroundChanged(pageId)
        }
    }

    private func applyToMemory(_ pageId: String, removed: [PageElement], added: [PageElement]) {
        guard let index = indexOf(pageId) else { return }
        var elements = contents[pageId] ?? []
        Self.replace(in: &elements, removed: removed, added: added)
        contents[pageId] = elements
        if let top = added.map(\.z).max() { lastZ = max(lastZ, top) }
        pages[index].version += 1
        onInkChanged(pageId)
    }

    private func persist(_ pageId: String) {
        guard indexOf(pageId) != nil else { return }
        storage.saveElements(contents[pageId] ?? [], on: pageId)
    }

    // MARK: Stacking

    /// Elements in stacking order: by z, ties by id, as every device draws them.
    static func stacked(_ elements: [PageElement]) -> [PageElement] {
        elements.sorted { $0.z != $1.z ? $0.z < $1.z : $0.id < $1.id }
    }

    /// Removes `removed` and inserts `added`, keeping stacking order, as
    /// Android's `PageEntry.replace` does: new things on top are appended,
    /// and the pieces of something replaced (an erased stroke's, which share
    /// its z) go back where it was.
    static func replace(in elements: inout [PageElement], removed: [PageElement], added: [PageElement]) {
        if removed.isEmpty, added.isEmpty { return }
        let top = elements.last?.z ?? .min
        if removed.isEmpty, added.allSatisfy({ $0.z >= top }), zip(added, added.dropFirst()).allSatisfy({ $0.z <= $1.z }) {
            elements.append(contentsOf: added)
            return
        }
        var anchor = -1
        if !removed.isEmpty {
            let ids = Set(removed.map(\.id))
            anchor = elements.firstIndex { ids.contains($0.id) } ?? -1
            elements.removeAll { ids.contains($0.id) }
        }
        for element in added {
            let index = insertionIndex(elements, z: element.z, anchor: anchor)
            elements.insert(element, at: index)
            if anchor >= 0, index <= anchor { anchor += 1 }
        }
    }

    private static func insertionIndex(_ elements: [PageElement], z: Int64, anchor: Int) -> Int {
        if anchor >= 0, anchor <= elements.count {
            let before = anchor > 0 ? elements[anchor - 1].z : .min
            let after = anchor < elements.count ? elements[anchor].z : .max
            if z >= before, z <= after { return anchor }
        }
        var low = 0
        var high = elements.count
        while low < high {
            let middle = (low + high) / 2
            if elements[middle].z <= z { low = middle + 1 } else { high = middle }
        }
        return low
    }

    // MARK: Edit types

    private indirect enum Edit {
        case elements(pageId: String, removed: [PageElement], added: [PageElement])
        case batch([Edit])
        case insertPage(index: Int, page: SessionPage, elements: [PageElement])
        case removePage(index: Int, page: SessionPage, elements: [PageElement])
        case movePage(pageId: String, from: Int, to: Int, fromKey: String, toKey: String)
        case changePaper(pageId: String, before: Paper, after: Paper)

        var inverted: Edit {
            switch self {
            case let .elements(pageId, removed, added): .elements(pageId: pageId, removed: added, added: removed)
            case let .batch(edits): .batch(edits.reversed().map(\.inverted))
            case let .insertPage(index, page, elements): .removePage(index: index, page: page, elements: elements)
            case let .removePage(index, page, elements): .insertPage(index: index, page: page, elements: elements)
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
        private var removedOriginals: [String: [(String, PageElement)]] = [:]
        private var addedNow: [String: [(String, PageElement)]] = [:]

        func record(_ pageId: String, removed: [PageElement], added: [PageElement]) {
            if !order.contains(pageId) { order.append(pageId) }
            for element in removed {
                if let at = addedNow[pageId]?.firstIndex(where: { $0.0 == element.id }) {
                    addedNow[pageId]?.remove(at: at)
                } else if removedOriginals[pageId]?.contains(where: { $0.0 == element.id }) != true {
                    removedOriginals[pageId, default: []].append((element.id, element))
                }
            }
            for element in added {
                if let at = addedNow[pageId]?.firstIndex(where: { $0.0 == element.id }) {
                    addedNow[pageId]?[at] = (element.id, element)
                } else {
                    addedNow[pageId, default: []].append((element.id, element))
                }
            }
        }

        func net() -> [Edit] {
            order.compactMap { pageId in
                let removed = removedOriginals[pageId]?.map(\.1) ?? []
                let added = addedNow[pageId]?.map(\.1) ?? []
                return removed.isEmpty && added.isEmpty ? nil : .elements(pageId: pageId, removed: removed, added: added)
            }
        }
    }
}

extension PageElement {
    /// A copy under a new identity, on a page, at a stacking value and placed
    /// by a transform: for duplicate and paste. Android's `duplicated`.
    func duplicated(id: String, pageId: String, z: Int64, transform: Affine) -> PageElement {
        switch self {
        case var .stroke(e): e.id = id; e.pageId = pageId; e.z = z; e.transform = transform; return .stroke(e)
        case var .sticker(e): e.id = id; e.pageId = pageId; e.z = z; e.transform = transform; return .sticker(e)
        case var .text(e): e.id = id; e.pageId = pageId; e.z = z; e.transform = transform; return .text(e)
        case var .image(e): e.id = id; e.pageId = pageId; e.z = z; e.transform = transform; return .image(e)
        case var .vector(e): e.id = id; e.pageId = pageId; e.z = z; e.transform = transform; return .vector(e)
        case var .web(e): e.id = id; e.pageId = pageId; e.z = z; e.transform = transform; return .web(e)
        case var .table(e): e.id = id; e.pageId = pageId; e.z = z; e.transform = transform; return .table(e)
        }
    }
}
