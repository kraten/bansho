import BanshoModel
import Observation
import SwiftUI

/// Pictures of the top of each notebook's first page, for the cards in the
/// library, as Android's `CoverStore` makes them: the page's own paper, its
/// PDF, and everything on it in its order.
///
/// A picture is made when a card first shows it, no larger than the card needs,
/// and kept in memory under when the notebook was last written in, so writing in
/// it makes a new one and nothing has to remember to refresh it.
@MainActor
@Observable
final class FirstPages {
    static let shared = FirstPages(library: .shared)

    /// One picture: whose it is, as of when, and its size in pixels.
    struct Wanted: Hashable {
        let notebookId: String
        let contentAt: Int64
        /// Rises when something arrived from another device, which can be older than `contentAt`.
        let round: Int
        let width: Int
        let height: Int
    }

    private let library: DeviceLibrary
    private var rounds: [String: Int] = [:]
    /// The files each notebook's first page was last drawn without.
    @ObservationIgnored private var lacking: [String: Set<String>] = [:]
    @ObservationIgnored private let kept = NSCache<NSString, CGImage>()

    init(library: DeviceLibrary) {
        self.library = library
        kept.totalCostLimit = 24 * 1024 * 1024
    }

    /// Makes these notebooks' pictures afresh: another device's changes to them were written.
    func refresh(_ notebookIds: Set<String>) {
        for id in notebookIds { rounds[id, default: 0] += 1 }
    }

    /// Pictures and PDFs came from another device, by notebook: the first pages drawn without them are made afresh.
    func filesArrived(_ files: [String: Set<String>]) {
        refresh(Set(files.filter { id, hashes in !hashes.isDisjoint(with: lacking[id] ?? []) }.keys))
    }

    /// The picture a card `size` points large needs now, or nil when there is no such notebook.
    func wanted(_ notebookId: String, size: CGSize, scale: CGFloat) -> Wanted? {
        guard let notebook = library.notebook(notebookId), size.width >= 1, size.height >= 1 else { return nil }
        return Wanted(
            notebookId: notebookId, contentAt: notebook.updatedAt, round: rounds[notebookId] ?? 0,
            width: Int((size.width * scale).rounded()), height: Int((size.height * scale).rounded())
        )
    }

    /// A picture already made, without doing any work.
    func cached(_ wanted: Wanted) -> CGImage? { kept.object(forKey: Self.key(wanted)) }

    /// The picture, made if it has not been, or nil when the notebook has no page to show.
    func load(_ wanted: Wanted) async -> CGImage? {
        if let known = cached(wanted) { return known }
        let id = wanted.notebookId
        guard let page = library.pages(id).first else { return nil }
        // Filled across and kept to the top, as a cover picture is cropped.
        let scale = max(CGFloat(wanted.width) / CGFloat(page.size.width), CGFloat(wanted.height) / CGFloat(page.size.height))
        // What starts below the card's foot is not drawn, nor its files read. A link's chain stands a little above its box.
        let foot = Float(CGFloat(wanted.height) / scale) + WebCards.badgeSize
        let elements = library.elements(page.id, in: id).filter { $0.bounds.top < foot }

        let hashes = Set(elements.compactMap { $0.image?.blob ?? $0.web?.image })
        let files = hashes.reduce(into: [String: URL]()) { $0[$1] = library.fileURL($1, in: id) }
        let pdf = page.pdf.flatMap { ref in library.fileURL(ref.blobHash, in: id).map { (url: $0, page: ref.pageIndex) } }
        var missing = hashes.subtracting(files.keys)
        if let ref = page.pdf, pdf == nil { missing.insert(ref.blobHash) }
        lacking[id] = missing.isEmpty ? nil : missing
        // Reading files is slow, so it is done off the main thread; the page itself is quick to draw.
        let read = await Self.read(files, pdf: pdf, width: Int((CGFloat(page.size.width) * scale).rounded(.up)))
        if Task.isCancelled { return nil }

        let pictures = CanvasPictures(read: { _ in nil })
        for (hash, image) in read.pictures { pictures.keep(image, as: hash) }
        guard let image = Self.draw(page, elements, pdf: read.pdf, pictures: pictures, wanted: wanted, scale: scale) else { return nil }
        // A file still on its way from another device leaves an empty frame, so that picture is not kept.
        if missing.isEmpty {
            kept.setObject(image, forKey: Self.key(wanted), cost: image.bytesPerRow * image.height)
        }
        return image
    }

    private static func draw(_ page: Page, _ elements: [PageElement], pdf: CGImage?, pictures: CanvasPictures, wanted: Wanted, scale: CGFloat) -> CGImage? {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        format.preferredRange = .standard
        let size = CGSize(width: wanted.width, height: wanted.height)
        return UIGraphicsImageRenderer(size: size, format: format).image { renderer in
            let context = renderer.cgContext
            context.translateBy(x: (size.width - CGFloat(page.size.width) * scale) / 2, y: 0)
            context.scaleBy(x: scale, y: scale)
            let sheet = SessionPage(id: page.id, orderKey: page.orderKey, size: page.size, paper: page.paper)
            ElementPainter(pictures: pictures).drawPage(sheet, elements: elements, in: context, scale: scale, pixel: 1, pdf: pdf.map { .picture($0) })
        }.cgImage
    }

    /// What a page needs from its files, decoded.
    private struct Read: Sendable {
        var pictures: [String: CGImage] = [:]
        var pdf: CGImage?
    }

    /// Decodes a page's pictures and its PDF for a page drawn `width` pixels wide.
    private nonisolated static func read(_ files: [String: URL], pdf: (url: URL, page: Int)?, width: Int) async -> Read {
        if files.isEmpty && pdf == nil { return Read() }
        return await Task.detached(priority: .userInitiated) {
            var read = Read()
            for (hash, url) in files {
                read.pictures[hash] = (try? Data(contentsOf: url)).flatMap { CanvasPictures.decode($0, maxSide: min(width, CanvasPictures.maxSide)) }
            }
            if let pdf { read.pdf = await PdfRenderer.shared.picture(pdf.url, page: pdf.page, width: width) }
            return read
        }.value
    }

    private static func key(_ wanted: Wanted) -> NSString {
        "\(wanted.notebookId)@\(wanted.contentAt)#\(wanted.round) \(wanted.width)x\(wanted.height)" as NSString
    }
}

/// The top of a notebook's first page, filling the space it is given. Until
/// its picture is made it shows nothing, and what is behind it stands.
struct FirstPageView: View {
    let notebookId: String
    var pages = FirstPages.shared
    @State private var shown: CGImage?
    @Environment(\.displayScale) private var displayScale

    var body: some View {
        GeometryReader { box in
            let wanted = pages.wanted(notebookId, size: box.size, scale: displayScale)
            ZStack {
                // While a new picture is made, the one before it stays.
                if let image = wanted.flatMap(pages.cached) ?? shown {
                    Image(decorative: image, scale: displayScale)
                        .resizable()
                        .frame(width: box.size.width, height: box.size.height)
                }
            }
            .task(id: wanted) {
                guard let wanted else { return }
                // A window being resized asks for a new size many times a second; the picture there is stretched until it settles.
                if let shown, shown.width != wanted.width, pages.cached(wanted) == nil {
                    guard (try? await Task.sleep(for: .milliseconds(150))) != nil else { return }
                }
                if let image = await pages.load(wanted) { shown = image }
            }
        }
    }
}
