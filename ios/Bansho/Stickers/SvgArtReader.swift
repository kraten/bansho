import CoreGraphics
import Foundation

/// Thrown when a sticker's file is not the kind of drawing this reader understands.
struct UnreadableStickerException: Error, CustomStringConvertible {
    let description: String

    init(_ message: String) {
        description = message
    }
}

/// Reads sticker art and records it as a `StickerArt`, exactly as Android's
/// SvgArtReader.kt does, so a sticker looks the same on every device.
///
/// The art is SVG as a design tool writes it, and uses only a small part of
/// that format. This reader understands exactly that part and nothing more:
///
/// - `path`, `rect` (with round corners) and `circle`, grouped by `g`;
/// - solid fills and strokes, straight-line gradients, round caps and joins,
///   and the even-odd fill rule, each inherited from the enclosing group;
/// - a `mask` used the one way the art uses it: a white box with shapes
///   punched out of it in black, which keeps an outline to the outside of a
///   shape;
/// - a `filter` that is a drop shadow, drawn as the blurred outline of
///   everything in its group. Other filters are left out.
///
/// Nothing here moves or scales shapes, because the art has no transforms.
/// Reading is safe off the main thread, and each call stands alone.
enum SvgArtReader {
    /// - Parameter tint: when not zero, every fill and stroke is done in this
    ///   colour (`0xAARRGGBB`) instead of its own. Meant for art of a single
    ///   colour; shadows keep theirs.
    static func read(_ data: Data, tint: UInt32 = 0) throws -> StickerArt {
        let root = try parse(data)
        if root.name != "svg" { throw UnreadableStickerException("not an svg drawing") }
        let box = root.attrs["viewBox"].map { text in
            text.trimmingCharacters(in: .whitespacesAndNewlines)
                .split(whereSeparator: { $0 == "," || $0.isWhitespace })
                .compactMap { Float(String($0)) }
        }
        let width = box.flatMap { $0.count > 2 ? $0[2] : nil } ?? root.number("width")
        let height = box.flatMap { $0.count > 3 ? $0[3] : nil } ?? root.number("height")
        if !(width > 0 && height > 0) || width > maxSide || height > maxSide {
            throw UnreadableStickerException("a drawing of \(width) by \(height)")
        }
        // Android moves its canvas by the view box's corner only when the box gave numbers at all.
        let origin = box.map { CGPoint(x: CGFloat($0.first ?? 0), y: CGFloat($0.count > 1 ? $0[1] : 0)) } ?? .zero
        let drawing = Drawing(root: root, tint: tint)
        try drawing.draw()
        return StickerArt(width: CGFloat(width), height: CGFloat(height), origin: origin, steps: drawing.steps)
    }

    /// Art is a few hundred units across. Anything far beyond that is not a sticker.
    private static let maxSide: Float = 4096
    private static let maxNodes = 20_000

    // ---- Reading the file ------------------------------------------------------------

    fileprivate final class Node {
        let name: String
        let attrs: [String: String]
        var children: [Node] = []

        init(name: String, attrs: [String: String]) {
            self.name = name
            self.attrs = attrs
        }

        /// A number written on the node, read as Kotlin's `toFloatOrNull` reads one.
        func number(_ name: String, _ fallback: Float = 0) -> Float {
            attrs[name].flatMap(SvgArtReader.float) ?? fallback
        }
    }

    fileprivate static func float(_ text: String) -> Float? {
        Float(text.trimmingCharacters(in: CharacterSet(charactersIn: Unicode.Scalar(0)...Unicode.Scalar(0x20))))
    }

    private final class TreeBuilder: NSObject, XMLParserDelegate {
        var root: Node?
        var open: [Node] = []
        var count = 0
        var tooMany = false

        func parser(
            _ parser: XMLParser, didStartElement elementName: String, namespaceURI: String?,
            qualifiedName qName: String?, attributes attributeDict: [String: String] = [:]
        ) {
            count += 1
            if count > SvgArtReader.maxNodes {
                tooMany = true
                parser.abortParsing()
                return
            }
            let node = Node(name: elementName, attrs: attributeDict)
            if let parent = open.last {
                parent.children.append(node)
            } else {
                root = node
            }
            open.append(node)
        }

        func parser(_ parser: XMLParser, didEndElement elementName: String, namespaceURI: String?, qualifiedName qName: String?) {
            if !open.isEmpty { open.removeLast() }
        }
    }

    private static func parse(_ data: Data) throws -> Node {
        let parser = XMLParser(data: data)
        parser.shouldProcessNamespaces = false
        parser.shouldReportNamespacePrefixes = false
        parser.shouldResolveExternalEntities = false
        let builder = TreeBuilder()
        parser.delegate = builder
        let finished = parser.parse()
        if builder.tooMany { throw UnreadableStickerException("too many parts") }
        if !finished {
            throw UnreadableStickerException("not a well formed file: \(parser.parserError?.localizedDescription ?? "unknown")")
        }
        guard let root = builder.root else { throw UnreadableStickerException("an empty file") }
        return root
    }

    // ---- Drawing it ------------------------------------------------------------------

    /// How a shape is painted. Each value is the nearest one set on the shape or on a group around it.
    private struct Style {
        var fill = "black"
        var stroke = "none"
        var strokeWidth: Float = 1
        var cap = CGLineCap.butt
        var join = CGLineJoin.miter
        var miter: Float = 4
        var evenOdd = false

        func under(_ node: Node) -> Style {
            let attrs = node.attrs
            var style = self
            style.fill = attrs["fill"] ?? fill
            style.stroke = attrs["stroke"] ?? stroke
            style.strokeWidth = attrs["stroke-width"].flatMap(SvgArtReader.float) ?? strokeWidth
            switch attrs["stroke-linecap"] {
            case "round": style.cap = .round
            case "square": style.cap = .square
            case "butt": style.cap = .butt
            default: break
            }
            switch attrs["stroke-linejoin"] {
            case "round": style.join = .round
            case "bevel": style.join = .bevel
            case "miter": style.join = .miter
            default: break
            }
            style.miter = attrs["stroke-miterlimit"].flatMap(SvgArtReader.float) ?? miter
            switch attrs["fill-rule"] {
            case "evenodd": style.evenOdd = true
            case "nonzero": style.evenOdd = false
            default: break
            }
            return style
        }

        /// A width that is not a number at all is no stroke, where Android would hand it on to Skia.
        var hasStroke: Bool { stroke != "none" && strokeWidth > 0 && strokeWidth.isFinite }
    }

    private struct Geometry {
        let path: CGPath
        let evenOdd: Bool
    }

    private struct ShadowSpec {
        let dx: Float
        let dy: Float
        let deviation: Float
        let color: UInt32
    }

    private final class Drawing {
        private let root: Node
        private let tint: UInt32
        /// Everything with a name: gradients, masks and filters are found here when a shape points at them.
        private var named: [String: Node] = [:]
        private(set) var steps: [StickerArt.Step] = []

        init(root: Node, tint: UInt32) {
            self.root = root
            self.tint = tint
            index(root)
        }

        private func index(_ node: Node) {
            if let id = node.attrs["id"] { named[id] = node }
            node.children.forEach(index)
        }

        func draw() throws {
            try group(root, Style().under(root))
        }

        private func group(_ node: Node, _ style: Style) throws {
            if let shadow = shadowOf(node) {
                let outline = try outlineOf(node, style)
                if !outline.isEmpty {
                    steps.append(.shadow(StickerArt.Shadow(
                        outline: outline,
                        color: cgColor(shadow.color),
                        deviation: CGFloat(shadow.deviation),
                        dx: CGFloat(shadow.dx),
                        dy: CGFloat(shadow.dy)
                    )))
                }
            }
            for child in node.children {
                switch child.name {
                case "g": try group(child, style.under(child))
                case "path", "rect", "circle": try shape(child, style.under(child))
                // Gradients, masks and filters draw nothing where they are written.
                default: break
                }
            }
        }

        private func shape(_ node: Node, _ style: Style) throws {
            guard let geometry = try geometry(node, style) else { return }
            let mask = node.attrs["mask"].flatMap(pointedAt)
            let clips = try mask.map(clips) ?? []
            let fill = try fillWith(style.fill)
            let stroke = style.hasStroke ? try strokeWith(style) : nil
            if fill == nil && stroke == nil { return }
            steps.append(.shape(StickerArt.Shape(
                path: geometry.path,
                evenOdd: geometry.evenOdd,
                clips: clips,
                fill: fill,
                stroke: stroke
            )))
        }

        private func geometry(_ node: Node, _ style: Style) throws -> Geometry? {
            let path: CGPath
            switch node.name {
            case "path":
                guard let data = node.attrs["d"] else { return nil }
                do {
                    path = try PathData.parse(data)
                } catch {
                    throw UnreadableStickerException("a path that cannot be read: \(error)")
                }
            case "rect":
                // A box measured in numbers that are not numbers is nothing to draw.
                guard ["x", "y", "width", "height", "rx", "ry"].allSatisfy({ node.number($0).isFinite }) else {
                    return Geometry(path: CGMutablePath(), evenOdd: style.evenOdd)
                }
                let x = CGFloat(node.number("x"))
                let y = CGFloat(node.number("y"))
                let round = node.number("rx", node.number("ry"))
                path = roundRect(
                    x, y, x + CGFloat(node.number("width")), y + CGFloat(node.number("height")),
                    rx: CGFloat(round), ry: CGFloat(node.number("ry", round))
                )
            case "circle":
                guard ["cx", "cy", "r"].allSatisfy({ node.number($0).isFinite }) else {
                    return Geometry(path: CGMutablePath(), evenOdd: style.evenOdd)
                }
                let r = CGFloat(node.number("r"))
                let mutable = CGMutablePath()
                if r >= 0 {
                    mutable.addEllipse(in: CGRect(
                        x: CGFloat(node.number("cx")) - r, y: CGFloat(node.number("cy")) - r, width: r * 2, height: r * 2
                    ))
                }
                path = mutable
            default:
                return nil
            }
            return Geometry(path: path, evenOdd: style.evenOdd)
        }

        /// A rectangle with round corners as Android's `Path.addRoundRect` makes
        /// one: the edges put in order, and corners too large for the sides
        /// shrunk together until they fit.
        private func roundRect(_ left: CGFloat, _ top: CGFloat, _ right: CGFloat, _ bottom: CGFloat, rx: CGFloat, ry: CGFloat) -> CGPath {
            let rect = CGRect(x: min(left, right), y: min(top, bottom), width: abs(right - left), height: abs(bottom - top))
            var rx = rx.isFinite ? rx : 0
            var ry = ry.isFinite ? ry : 0
            if rx > 0, ry > 0, rect.width < rx * 2 || rect.height < ry * 2 {
                let shrink = min(rect.width / (rx * 2), rect.height / (ry * 2))
                rx *= shrink
                ry *= shrink
            }
            let path = CGMutablePath()
            if rx <= 0 || ry <= 0 || rect.isEmpty {
                path.addRect(rect)
            } else {
                path.addRoundedRect(in: rect, cornerWidth: min(rx, rect.width / 2), cornerHeight: min(ry, rect.height / 2))
            }
            return path
        }

        /// The paint for a fill, or nil when there is nothing to fill with.
        private func fillWith(_ fill: String) throws -> StickerArt.Paint? {
            if fill == "none" { return nil }
            if tint != 0 { return .color(cgColor(tint)) }
            if fill.hasPrefix("url(") {
                guard let node = pointedAt(fill), let gradient = try gradient(node) else { return nil }
                return .linear(gradient)
            }
            return try color(fill).map { .color(cgColor($0)) }
        }

        private func strokeWith(_ style: Style) throws -> StickerArt.Stroke? {
            let colour: UInt32
            if tint != 0 {
                colour = tint
            } else {
                guard let own = try color(style.stroke) else { return nil }
                colour = own
            }
            return StickerArt.Stroke(
                color: cgColor(colour),
                width: CGFloat(style.strokeWidth),
                cap: style.cap,
                join: style.join,
                miter: CGFloat(style.miter)
            )
        }

        private func gradient(_ node: Node) throws -> StickerArt.LinearGradient? {
            if node.name != "linearGradient" { return nil }
            let stops = node.children.filter { $0.name == "stop" }
            if stops.isEmpty { return nil }
            var colours: [CGColor] = []
            var places: [CGFloat] = []
            for stop in stops {
                let base = try color(stop.attrs["stop-color"] ?? "black") ?? 0xFF00_0000
                let opacity = unit(stop.number("stop-opacity", 1))
                let alpha = UInt32(Float(base >> 24) * opacity)
                colours.append(cgColor(alpha << 24 | base & 0x00FF_FFFF))
                places.append(CGFloat(unit(stop.number("offset"))))
            }
            guard let gradient = CGGradient(colorsSpace: sRGB, colors: colours as CFArray, locations: places) else { return nil }
            return StickerArt.LinearGradient(
                start: CGPoint(x: CGFloat(node.number("x1")), y: CGFloat(node.number("y1"))),
                end: CGPoint(x: CGFloat(node.number("x2")), y: CGFloat(node.number("y2"))),
                colors: colours,
                locations: places,
                gradient: gradient
            )
        }

        /// What a mask lets paint through. The art's masks are black and white
        /// only: white parts keep, black parts cut.
        private func clips(_ mask: Node) throws -> [StickerArt.Clip] {
            let base = Style().under(mask)
            var clips: [StickerArt.Clip] = []
            for child in mask.children {
                let style = base.under(child)
                guard let geometry = try geometry(child, style) else { continue }
                switch try color(style.fill) {
                case 0xFFFF_FFFF: clips.append(StickerArt.Clip(path: geometry.path, evenOdd: geometry.evenOdd, keep: true))
                case 0xFF00_0000: clips.append(StickerArt.Clip(path: geometry.path, evenOdd: geometry.evenOdd, keep: false))
                default: throw UnreadableStickerException("a mask in shades this reader does not draw")
                }
            }
            return clips
        }

        /// The shadow a group casts, when its filter is a drop shadow as a
        /// design tool writes one: blur the group's outline, cut the group
        /// itself out of the blur ("out"), tint what is left.
        private func shadowOf(_ node: Node) -> ShadowSpec? {
            guard let filter = node.attrs["filter"].flatMap(pointedAt) else { return nil }
            let steps = filter.children
            if !steps.contains(where: { $0.name == "feComposite" && $0.attrs["operator"] == "out" }) { return nil }
            let offset = steps.first { $0.name == "feOffset" }
            let blur = steps.first { $0.name == "feGaussianBlur" }?.number("stdDeviation") ?? 0
            guard
                let values = steps.last(where: { $0.name == "feColorMatrix" })?.attrs["values"],
                case let tint = values.trimmingCharacters(in: .whitespacesAndNewlines)
                    .split(whereSeparator: \.isWhitespace)
                    .compactMap({ SvgArtReader.float(String($0)) }),
                tint.count == 20
            else { return nil }
            func channel(_ value: Float) -> UInt32 { UInt32(unit(value) * 255) }
            // Android's blur takes a radius where the file gives a spread, and turns
            // it back with its own sum (`0.57735 r + 0.5`); a spread under half a
            // unit comes out as no blur at all.
            let radius = blur.isFinite ? max((blur - 0.5) / 0.57735, 0) : 0
            func finite(_ value: Float) -> Float { value.isFinite ? value : 0 }
            return ShadowSpec(
                dx: finite(offset?.number("dx") ?? 0),
                dy: finite(offset?.number("dy") ?? 0),
                deviation: radius > 0 ? 0.57735 * radius + 0.5 : 0,
                color: channel(tint[18]) << 24 | channel(tint[4]) << 16 | channel(tint[9]) << 8 | channel(tint[14])
            )
        }

        /// The outline of everything a group draws, fills and strokes alike, as one shape.
        private func outlineOf(_ group: Node, _ style: Style) throws -> CGPath {
            var pieces: [CGPath] = []
            try gather(group, style, into: &pieces)
            guard var outline = pieces.first else { return CGMutablePath() }
            for piece in pieces.dropFirst() {
                outline = outline.union(piece, using: .winding)
            }
            return outline
        }

        private func gather(_ group: Node, _ style: Style, into pieces: inout [CGPath]) throws {
            for child in group.children {
                switch child.name {
                case "g":
                    try gather(child, style.under(child), into: &pieces)
                case "path", "rect", "circle":
                    let own = style.under(child)
                    guard let geometry = try geometry(child, own) else { continue }
                    // Each piece is made to need no fill rule of its own, so the pieces can be joined.
                    if own.fill != "none" {
                        pieces.append(geometry.path.normalized(using: geometry.evenOdd ? .evenOdd : .winding))
                    }
                    if own.hasStroke, let stroke = try strokeWith(own) {
                        let outline = geometry.path.copy(
                            strokingWithWidth: stroke.width,
                            lineCap: stroke.cap,
                            lineJoin: stroke.join,
                            miterLimit: stroke.miter
                        )
                        pieces.append(outline.normalized(using: .winding))
                    }
                default:
                    break
                }
            }
        }

        private func pointedAt(_ reference: String) -> Node? {
            guard let start = reference.range(of: "url(#") else { return nil }
            let rest = reference[start.upperBound...]
            let id = rest.prefix { $0 != ")" }
            return id.isEmpty ? nil : named[String(id)]
        }

        /// A colour as `0xAARRGGBB`, nil for one written wrongly, or a refusal for one this reader does not know.
        private func color(_ text: String) throws -> UInt32? {
            let value = text.trimmingCharacters(in: CharacterSet(charactersIn: Unicode.Scalar(0)...Unicode.Scalar(0x20)))
            if value == "white" { return 0xFFFF_FFFF }
            if value == "black" { return 0xFF00_0000 }
            if value.hasPrefix("#"), value.count == 7 {
                return UInt32(value.dropFirst(), radix: 16).map { $0 | 0xFF00_0000 }
            }
            if value.hasPrefix("#"), value.count == 4 {
                let digits = value.dropFirst().map { $0.hexDigitValue }
                guard let r = digits[0], let g = digits[1], let b = digits[2] else { return nil }
                return 0xFF00_0000 | UInt32(r * 17) << 16 | UInt32(g * 17) << 8 | UInt32(b * 17)
            }
            if value.hasPrefix("rgb") {
                let inside = value.drop { $0 != "(" }.dropFirst().prefix { $0 != ")" }
                let parts = inside.split(separator: ",", omittingEmptySubsequences: false)
                    .compactMap { SvgArtReader.float(String($0)) }
                if parts.count < 3 { return nil }
                let alpha = UInt32(unit(parts.count > 3 ? parts[3] : 1) * 255)
                // Kotlin's `toInt()`: towards zero, and nothing for a number that is not one.
                func channel(_ value: Float) -> UInt32 { value.isNaN ? 0 : UInt32(min(max(value, 0), 255)) }
                return alpha << 24 | channel(parts[0]) << 16 | channel(parts[1]) << 8 | channel(parts[2])
            }
            throw UnreadableStickerException("a colour this reader does not know: \(value)")
        }
    }
}

private let sRGB = CGColorSpace(name: CGColorSpace.sRGB)!

/// A share held between 0 and 1, as Kotlin's `coerceIn(0f, 1f)` then `toInt()` treat one: a number that is not one counts as nothing.
private func unit(_ value: Float) -> Float {
    value.isNaN ? 0 : min(max(value, 0), 1)
}

/// A colour from `0xAARRGGBB`.
private func cgColor(_ argb: UInt32) -> CGColor {
    CGColor(
        colorSpace: sRGB,
        components: [
            CGFloat((argb >> 16) & 0xFF) / 255,
            CGFloat((argb >> 8) & 0xFF) / 255,
            CGFloat(argb & 0xFF) / 255,
            CGFloat(argb >> 24) / 255,
        ]
    )!
}
