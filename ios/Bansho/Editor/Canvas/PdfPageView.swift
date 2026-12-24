import BanshoModel
import UIKit

/// The page of an imported PDF, lying under one page of the notebook: the
/// paper's tone until it is there, then the page (see `PdfPieces`). What is
/// drawn on the page, its ruling first, is above it, so writing never draws
/// the PDF again.
final class PdfPageView: UIView {
    let ref: PdfRef
    private var url: URL?
    private let size: PageSize
    private let whole = CALayer()
    private let part = CALayer()

    private var wholeWidth = 0
    private var shownPart: PdfPieces.Part?
    /// What the picture being made is, or nil while none is.
    private var making: Piece?
    private var work: Task<Void, Never>?
    /// The file cannot be read: the paper stands alone.
    private var failed = false

    private var origin: CGPoint = .zero
    private var zoom: CGFloat = 0
    private var visible: CGRect = .zero

    private enum Piece: Equatable {
        case whole(Int)
        case part(PdfPieces.Part)
    }

    init(_ ref: PdfRef, url: URL?, size: PageSize) {
        self.ref = ref
        self.url = url
        self.size = size
        super.init(frame: .zero)
        isUserInteractionEnabled = false
        clipsToBounds = true
        for piece in [whole, part] {
            // Pictures appear as they are made, without fading in.
            piece.actions = ["contents": NSNull(), "bounds": NSNull(), "position": NSNull(), "hidden": NSNull()]
            layer.addSublayer(piece)
        }
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError() }

    var paper: Paper = .default { didSet { backgroundColor = UIColor(argb: paper.tone.argb) } }

    /// The file came from another device while the page was on show.
    func fileArrived(_ file: URL?) {
        guard url == nil, let file else { return }
        url = file
        makeNext()
    }

    override func didMoveToSuperview() {
        super.didMoveToSuperview()
        if superview == nil { work?.cancel() }
    }

    /// Places the page as `PagePiece.place` does. While `settled` is false (a
    /// pinch in flight) what is there is stretched; settled, what is missing is made.
    func place(origin: CGPoint, zoom: CGFloat, visible: CGRect, settled: Bool) {
        self.origin = origin
        self.zoom = zoom
        let placed = CGRect(x: origin.x * zoom, y: origin.y * zoom, width: CGFloat(size.width) * zoom, height: CGFloat(size.height) * zoom)
        if frame != placed {
            frame = placed
            whole.frame = bounds
            placePart()
        }
        guard settled else { return }
        self.visible = visible
        makeNext()
    }

    private func placePart() {
        guard let area = shownPart?.area else { return }
        part.frame = CGRect(x: area.minX * zoom, y: area.minY * zoom, width: area.width * zoom, height: area.height * zoom)
    }

    /// The next picture the page needs, the whole page before any part of it.
    private func wanted() -> Piece? {
        let pixels = zoom * max(traitCollection.displayScale, 1)
        let width = PdfPieces.wholeWidth(size, shown: CGFloat(size.width) * pixels)
        if wholeWidth == 0 { return .whole(width) }
        if let next = PdfPieces.part(size, origin: origin, visible: visible, pixels: pixels) {
            if shownPart.map({ PdfPieces.serves($0, size, origin: origin, visible: visible, pixels: pixels) }) != true { return .part(next) }
        } else if shownPart != nil {
            // Far from the screen, only the small picture is kept.
            shownPart = nil
            part.contents = nil
        }
        return width > wholeWidth ? .whole(width) : nil
    }

    private func makeNext() {
        guard making == nil, !failed, superview != nil, let url, let next = wanted() else { return }
        making = next
        let page = ref.pageIndex
        let size = CGSize(width: CGFloat(size.width), height: CGFloat(size.height))
        work = Task { [weak self] in
            let image = switch next {
            case let .whole(width):
                await PdfRenderer.shared.picture(url, page: page, size: size, area: CGRect(origin: .zero, size: size), width: width, height: max(1, Int((CGFloat(width) * size.height / size.width).rounded())))
            case let .part(part):
                await PdfRenderer.shared.picture(url, page: page, size: size, area: part.area, width: part.width, height: part.height)
            }
            guard let self, !Task.isCancelled else { return }
            making = nil
            take(next, image)
            makeNext()
        }
    }

    private func take(_ piece: Piece, _ image: CGImage?) {
        guard let image else {
            failed = true
            return
        }
        switch piece {
        case let .whole(width):
            wholeWidth = width
            whole.contents = image
            whole.frame = bounds
        case let .part(made):
            shownPart = made
            part.contents = image
            placePart()
        }
    }
}

/// Small pictures of PDF pages, for the sheet of pages: made off the main
/// thread one after another, the last asked for first, so a sheet scrolled
/// far shows the pages it stops at before those it went by.
@MainActor
final class PdfThumbnails {
    enum Picture {
        case made(CGImage)
        /// It is being made; `onMade` will say.
        case waiting
        /// The file cannot be read.
        case none
    }

    private let width: Int
    private let onMade: () -> Void
    private let kept = NSCache<NSString, CGImage>()
    private var unreadable: Set<PdfRef> = []
    private var wanted: [(ref: PdfRef, url: URL)] = []
    private var working = false
    /// More than a sheet shows at once; what falls off is asked for again if it is still on show.
    private static let mostWanted = 60

    init(width: Int, onMade: @escaping () -> Void) {
        self.width = width
        self.onMade = onMade
        kept.totalCostLimit = 16 * 1024 * 1024
    }

    func picture(_ ref: PdfRef, url: @autoclosure () -> URL?) -> Picture {
        if let image = kept.object(forKey: Self.key(ref)) { return .made(image) }
        if unreadable.contains(ref) { return .none }
        guard let url = url() else { return .none }
        wanted.removeAll { $0.ref == ref }
        wanted.append((ref, url))
        if wanted.count > Self.mostWanted { wanted.removeFirst() }
        if !working {
            working = true
            Task { [weak self] in await self?.work() }
        }
        return .waiting
    }

    private func work() async {
        while let next = wanted.popLast() {
            let image = await PdfRenderer.shared.picture(next.url, page: next.ref.pageIndex, width: width)
            if let image {
                kept.setObject(image, forKey: Self.key(next.ref), cost: image.bytesPerRow * image.height)
            } else {
                unreadable.insert(next.ref)
            }
            onMade()
        }
        working = false
    }

    private static func key(_ ref: PdfRef) -> NSString { "\(ref.blobHash)#\(ref.pageIndex)" as NSString }
}
