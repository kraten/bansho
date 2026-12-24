import BanshoModel
import CryptoKit
import Foundation

/// A notebook kept in memory, for snapshots and tests.
@MainActor
final class MemoryNotebook: NotebookStorage {
    var title: String
    var pages: [SessionPage]
    var contents: [String: [PageElement]] = [:]
    var files: [String: Data] = [:]
    /// How many times each page's contents were saved, for tests.
    private(set) var saves: [String: Int] = [:]

    init(title: String, pages: [SessionPage]) {
        self.title = title
        self.pages = pages
    }

    func open() -> (title: String, paper: Paper, size: PageSize, pages: [SessionPage])? {
        (title, .default, .a4, pages)
    }

    func elements(_ pageId: String) -> [PageElement] { contents[pageId] ?? [] }

    func savePage(_ page: SessionPage) {
        if let index = pages.firstIndex(where: { $0.id == page.id }) { pages[index] = page } else { pages.append(page) }
    }

    func deletePage(_ pageId: String) {
        pages.removeAll { $0.id == pageId }
        contents[pageId] = nil
    }

    func saveElements(_ elements: [PageElement], on pageId: String) {
        contents[pageId] = elements
        saves[pageId, default: 0] += 1
    }

    func rename(_ title: String) { self.title = title }

    func storeFile(_ data: Data, mime: String?) -> String? {
        let hash = SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined()
        files[hash] = data
        return hash
    }

    func file(_ hash: String) -> Data? { files[hash] }

    /// Nothing here is in a file.
    func fileURL(_ hash: String) -> URL? { nil }
}
