import BanshoModel
import CoreGraphics
import CryptoKit
import Foundation

/// Reads a PDF the person picked, for a notebook whose pages stand on the
/// pages of the PDF: Android's `PdfImporter`, with its limits and its reasons.
///
/// A PDF is untrusted. Its size is watched while it is copied, it must begin
/// as a PDF does before the system's parser sees it, and whatever is wrong
/// with it is said plainly.
enum PdfImporter {
    enum Failure: Error, CaseIterable {
        case tooLarge, protected, notAPdf, empty, tooManyPages, unreadable
    }

    /// A PDF that can come in: a copy of it, for whoever keeps it to take and then delete.
    struct Taken: Sendable {
        let file: URL
        /// The SHA-256 of its bytes, in lower-case hex.
        let hash: String
        /// The size of each of its pages.
        let sizes: [PageSize]
        /// The file's name without its extension, or nil when it has none to speak of.
        let name: String?
    }

    static let mime = "application/pdf"
    static let maxBytes = 512 * 1024 * 1024
    static let maxPages = 3000
    private static let signatureWindow = 1024
    private static let signature = Data("%PDF-".utf8)

    /// Copies the PDF at `url` and looks at its pages, off the main thread.
    static func take(_ url: URL, maxBytes: Int = maxBytes, maxPages: Int = maxPages) async -> Result<Taken, Failure> {
        await Task.detached(priority: .userInitiated) {
            // A file picked from another app's place is lent, and only between these two calls.
            let lent = url.startAccessingSecurityScopedResource()
            defer { if lent { url.stopAccessingSecurityScopedResource() } }
            let copy = FileManager.default.temporaryDirectory.appendingPathComponent("import-\(UUID().uuidString).pdf")
            do throws(Failure) {
                let hash = try fetch(url, to: copy, maxBytes: maxBytes)
                let sizes = try pageSizes(copy, maxPages: maxPages)
                return .success(Taken(file: copy, hash: hash, sizes: sizes, name: name(url)))
            } catch {
                try? FileManager.default.removeItem(at: copy)
                return .failure(error)
            }
        }.value
    }

    /// Copies the file, fetching it first when it is only in the cloud, and returns its hash.
    private static func fetch(_ url: URL, to copy: URL, maxBytes: Int) throws(Failure) -> String {
        var refused: NSError?
        var outcome: Result<String, Failure> = .failure(.unreadable)
        NSFileCoordinator().coordinate(readingItemAt: url, options: .withoutChanges, error: &refused) { readable in
            outcome = Result { () throws(Failure) in try self.copy(readable, to: copy, maxBytes: maxBytes) }
        }
        return try outcome.get()
    }

    private static func copy(_ source: URL, to target: URL, maxBytes: Int) throws(Failure) -> String {
        var hash = SHA256()
        var total = 0
        do {
            let input = try FileHandle(forReadingFrom: source)
            defer { try? input.close() }
            try Data().write(to: target)
            let output = try FileHandle(forWritingTo: target)
            defer { try? output.close() }
            while let chunk = try autoreleasepool(invoking: { try input.read(upToCount: 1 << 20) }), !chunk.isEmpty {
                total += chunk.count
                if total > maxBytes { throw Failure.tooLarge }
                hash.update(data: chunk)
                try output.write(contentsOf: chunk)
            }
        } catch {
            throw error as? Failure ?? .unreadable
        }
        return hash.finalize().map { String(format: "%02x", $0) }.joined()
    }

    private static func pageSizes(_ file: URL, maxPages: Int) throws(Failure) -> [PageSize] {
        // The marker must appear near the start of a real PDF.
        let head = (try? FileHandle(forReadingFrom: file)).flatMap { handle in
            defer { try? handle.close() }
            return try? handle.read(upToCount: signatureWindow)
        }
        guard let head, head.range(of: signature) != nil else { throw .notAPdf }
        guard let document = CGPDFDocument(file as CFURL) else { throw .unreadable }
        guard document.isUnlocked else { throw .protected }
        let count = document.numberOfPages
        if count <= 0 { throw .empty }
        if count > maxPages { throw .tooManyPages }
        var sizes: [PageSize] = []
        sizes.reserveCapacity(count)
        for number in 1...count {
            guard let page = document.page(at: number) else { throw .unreadable }
            let size = PdfPages.size(page)
            sizes.append(PageSize(width: side(size.width), height: side(size.height)))
        }
        return sizes
    }

    /// A side of a page, kept to what a page of a notebook may be.
    private static func side(_ length: CGFloat) -> Float {
        length.isFinite ? min(max(Float(length), PageSize.minSide), PageSize.maxSide) : PageSize.a4.width
    }

    /// The file's name without its extension; the whole name when that leaves nothing.
    static func name(_ url: URL) -> String? {
        let whole = url.lastPathComponent
        let stem = whole.lastIndex(of: ".").map { String(whole[..<$0]) } ?? whole
        let name = stem.allSatisfy(\.isWhitespace) ? whole : stem
        return name.allSatisfy(\.isWhitespace) ? nil : name
    }
}

extension PdfImporter.Failure {
    /// Why it did not come in, in words.
    var text: String {
        switch self {
        case .tooLarge: S.importTooLarge
        case .protected: S.importProtected
        case .notAPdf: S.importNotPdf
        case .empty: S.importEmpty
        case .tooManyPages: S.importTooManyPages
        case .unreadable: S.importUnreadable
        }
    }
}
