/// Where each page sits in the document. All values are page points. The
/// same as Android's `PageLayout`.
///
/// Down the page (the default), pages are stacked top to bottom with a gap
/// between them and centred on the vertical axis x = 0, so pages of different
/// widths (a mixed PDF, say) line up down the middle.
///
/// Across (`horizontal`), pages stand side by side from x = 0 with a gap
/// between them, each centred on the height of the tallest, so a swipe turns
/// from one to the next like the leaves of a book.
public struct PageLayout: Equatable, Sendable {
    public let gap: Float
    public let horizontal: Bool
    private let widths: [Float]
    private let heights: [Float]
    /// Where each page starts along the way pages follow each other: its top down the page, its left across.
    private let starts: [Float]

    /// Width of the widest page, or 0 for an empty document.
    public let maxWidth: Float
    /// Height of the tallest page, or 0 for an empty document.
    public let maxHeight: Float
    /// Height of the whole document: the stack and its gaps down the page, the tallest page across.
    public let totalHeight: Float
    /// Width of the whole document: the widest page down the page, the row and its gaps across.
    public let totalWidth: Float

    public static let defaultGap: Float = 14

    public init(_ sizes: [PageSize], gap: Float = PageLayout.defaultGap, horizontal: Bool = false) {
        self.gap = gap
        self.horizontal = horizontal
        widths = sizes.map(\.width)
        heights = sizes.map(\.height)
        var starts: [Float] = []
        var along: Float = 0
        var widest: Float = 0
        var tallest: Float = 0
        for i in sizes.indices {
            starts.append(along)
            along += horizontal ? widths[i] : heights[i]
            if i < sizes.count - 1 { along += gap }
            widest = kmax(widest, widths[i])
            tallest = kmax(tallest, heights[i])
        }
        self.starts = starts
        maxWidth = widest
        maxHeight = tallest
        totalHeight = horizontal ? tallest : along
        totalWidth = horizontal ? along : widest
    }

    public var pageCount: Int { widths.count }

    /// The box that contains every page.
    public var bounds: Bounds {
        if pageCount == 0 { return .empty }
        if horizontal { return Bounds(0, 0, totalWidth, maxHeight) }
        return Bounds(-maxWidth / 2, 0, maxWidth / 2, totalHeight)
    }

    public func top(_ index: Int) -> Float { horizontal ? (maxHeight - heights[index]) / 2 : starts[index] }

    public func left(_ index: Int) -> Float { horizontal ? starts[index] : -widths[index] / 2 }

    public func width(_ index: Int) -> Float { widths[index] }

    public func height(_ index: Int) -> Float { heights[index] }

    public func pageBounds(_ index: Int) -> Bounds {
        Bounds(left(index), top(index), left(index) + widths[index], top(index) + heights[index])
    }

    /// The page under a document point, or -1 when the point is in a gap,
    /// beside a narrower page, or outside the document.
    public func pageAt(_ docX: Float, _ docY: Float) -> Int {
        let index = nearestPageAt(docX, docY)
        if index < 0 { return -1 }
        return pageBounds(index).contains(docX, docY) ? index : -1
    }

    /// The page nearest to a document point, along the way pages follow each other, or -1 when empty.
    public func nearestPageAt(_ docX: Float, _ docY: Float) -> Int { nearestPage(horizontal ? docX : docY) }

    /// The page whose span along the way pages follow each other is closest
    /// to `along` (a y down the page, an x across), or -1 when empty.
    public func nearestPage(_ along: Float) -> Int {
        if pageCount == 0 { return -1 }
        // Binary search for the last page that starts at or before the point.
        var lo = 0
        var hi = pageCount - 1
        while lo < hi {
            let mid = (lo + hi + 1) >> 1
            if starts[mid] <= along { lo = mid } else { hi = mid - 1 }
        }
        // The point may be in the gap after page `lo`: pick whichever is nearer.
        if lo < pageCount - 1 {
            let end = starts[lo] + length(lo)
            if along > end && starts[lo + 1] - along < along - end { return lo + 1 }
        }
        return lo
    }

    /// Indices of the pages that overlap a span along the way pages follow
    /// each other (top to bottom down the page, left to right across), as a
    /// closed range; nil when nothing overlaps (Kotlin's `IntRange.EMPTY`).
    public func visiblePages(_ from: Float, _ to: Float) -> ClosedRange<Int>? {
        let total = horizontal ? totalWidth : totalHeight
        if pageCount == 0 || to < 0 || from > total { return nil }
        var first = nearestPage(from)
        if starts[first] + length(first) < from && first < pageCount - 1 { first += 1 }
        var last = first
        while last < pageCount - 1 && starts[last + 1] <= to { last += 1 }
        if starts[first] > to { return nil }
        return first...last
    }

    /// The extent of a page along the way pages follow each other.
    private func length(_ index: Int) -> Float { horizontal ? widths[index] : heights[index] }
}
