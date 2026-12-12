/// Sizes and lines worth settling on while something is resized: the page's
/// edges and margins, the edges of the other things on it, and their sizes.
/// Near enough to one, a resize lands on it exactly; a guide shows which.
/// The same as Android's `Snaps`.
public enum Snaps {
    /// The margin a page is given for snapping, in page points: half an inch.
    public static let margin: Float = 36

    /// What a resize can settle on: upright lines across (`xs`) and down
    /// (`ys`), and the boxes of the other things, whose widths and heights
    /// can be matched.
    public struct Targets: Equatable, Sendable {
        public var xs: [Float]
        public var ys: [Float]
        public var others: [Bounds]

        public init(xs: [Float], ys: [Float], others: [Bounds]) {
            self.xs = xs
            self.ys = ys
            self.others = others
        }
    }

    /// Where a resize settled. `guideX` and `guideY` are the lines it landed
    /// on, `sameAs` the thing whose width or height it took; all nil when it
    /// landed on nothing.
    public struct Settled: Equatable, Sendable {
        public var value: Float
        public var guideX: Float?
        public var guideY: Float?
        public var sameAs: Bounds?

        public init(_ value: Float, guideX: Float? = nil, guideY: Float? = nil, sameAs: Bounds? = nil) {
            self.value = value
            self.guideX = guideX
            self.guideY = guideY
            self.sameAs = sameAs
        }
    }

    /// The page's edges and margins, and the edges and sizes of `others`.
    public static func targets(pageWidth: Float, pageHeight: Float, others: [Bounds]) -> Targets {
        var xs: [Float] = [0, margin, pageWidth - margin, pageWidth]
        var ys: [Float] = [0, margin, pageHeight - margin, pageHeight]
        for box in others {
            xs += [box.left, box.right]
            ys += [box.top, box.bottom]
        }
        return Targets(xs: xs, ys: ys, others: others)
    }

    /// An even enlargement by `factor` about the corner (`anchorX`, `anchorY`)
    /// of `content`, settled: its far side on a line, its far edge on a line,
    /// or its width or height on another thing's, whichever is nearest within
    /// `reach` page points. Returns the factor to use.
    public static func scale(anchorX: Float, anchorY: Float, content: Bounds, factor: Float, targets: Targets, reach: Float) -> Settled {
        let toRight = content.right - anchorX
        let toBottom = content.bottom - anchorY
        var best = Settled(factor)
        var nearest = reach
        if toRight > 0 {
            let right = anchorX + toRight * factor
            for x in targets.xs {
                let off = abs(right - x)
                if off < nearest && x > anchorX {
                    nearest = off
                    best = Settled((x - anchorX) / toRight, guideX: x)
                }
            }
        }
        if toBottom > 0 {
            let bottom = anchorY + toBottom * factor
            for y in targets.ys {
                let off = abs(bottom - y)
                if off < nearest && y > anchorY {
                    nearest = off
                    best = Settled((y - anchorY) / toBottom, guideY: y)
                }
            }
        }
        if content.width > 0 && content.height > 0 {
            for other in targets.others {
                let wide = abs(content.width * factor - other.width)
                if wide < nearest {
                    nearest = wide
                    best = Settled(other.width / content.width, sameAs: other)
                }
                let tall = abs(content.height * factor - other.height)
                if tall < nearest {
                    nearest = tall
                    best = Settled(other.height / content.height, sameAs: other)
                }
            }
        }
        return best
    }

    /// An edge dragged to `edge` across the page, settled on the nearest line
    /// within `reach`. Returns where the edge goes.
    public static func edge(_ edge: Float, targets: Targets, reach: Float) -> Settled {
        var best = Settled(edge)
        var nearest = reach
        for x in targets.xs {
            let off = abs(edge - x)
            if off < nearest {
                nearest = off
                best = Settled(x, guideX: x)
            }
        }
        return best
    }

    /// A width, from a fixed left edge `left`, settled on a line for its
    /// right edge or on another thing's width, whichever is nearest within `reach`.
    public static func width(left: Float, width: Float, targets: Targets, reach: Float) -> Settled {
        var best = Settled(width)
        var nearest = reach
        for x in targets.xs {
            let off = abs(left + width - x)
            if off < nearest && x > left {
                nearest = off
                best = Settled(x - left, guideX: x)
            }
        }
        for other in targets.others {
            let off = abs(width - other.width)
            if off < nearest {
                nearest = off
                best = Settled(other.width, sameAs: other)
            }
        }
        return best
    }

    /// A letter size settled on the nearest of `sizes` within `share` of it, or left as it is.
    public static func letterSize(_ size: Float, sizes: [Float], share: Float) -> Float {
        guard var nearest = sizes.first else { return size }
        // The first of the nearest, as Kotlin's minByOrNull keeps.
        for candidate in sizes.dropFirst() where abs(candidate - size) < abs(nearest - size) { nearest = candidate }
        return abs(nearest - size) <= nearest * share ? nearest : size
    }
}
