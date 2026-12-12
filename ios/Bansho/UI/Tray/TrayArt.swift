/*
 * The pencil, highlighter, eraser and shape drawings in this file are adapted
 * from the edgeless toolbar of AFFiNE (https://github.com/toeverything/AFFiNE),
 * Copyright (c) 2022-present TOEVERYTHING PTE. LTD. and its affiliates, used
 * under the MIT licence. See THIRD_PARTY_NOTICES.md. The ballpoint was drawn
 * for Bansho to sit beside them.
 */
import BanshoModel
import SwiftUI

// The drawings of the tool tray, ported from Android's TrayArt.kt line for
// line. Each is drawn in the artwork's own units, one unit to a point; the
// tray draws them 1.125 times larger, as it draws everything in it. The pens,
// the eraser and the text key have frames of their own size, and the tools
// are longer than their frames on purpose: only the working end shows above
// the tray. The shapes, the print, the link card and the table card fill the
// slot they are given and are placed from its middle, as on Android.

private let shade = Color.black
/// Transparent black, as Compose's `Color.Transparent` is.
private let clear = Color(argb: 0x0000_0000)

private func shadeOf(_ alpha: Double) -> Color { shade.opacity(alpha) }

/// Compose's `Stroke(width)`: butt caps, mitred joins cut off at four widths.
private func edge(_ width: CGFloat = 1) -> StrokeStyle {
    StrokeStyle(lineWidth: width, lineCap: .butt, lineJoin: .miter, miterLimit: 4)
}

/// A rectangle from its four edges, as Compose writes one.
private func edges(_ left: CGFloat, _ top: CGFloat, _ right: CGFloat, _ bottom: CGFloat) -> CGRect {
    CGRect(x: left, y: top, width: right - left, height: bottom - top)
}

/// A rounded rectangle with circular corners, as Compose's `RoundRect` has them.
private func roundRect(_ rect: CGRect, _ radius: CGFloat) -> Path {
    Path(roundedRect: rect, cornerRadius: radius, style: .circular)
}

private func gradient(_ stops: [(CGFloat, Color)], from start: CGPoint, to end: CGPoint) -> GraphicsContext.Shading {
    .linearGradient(
        Gradient(stops: stops.map { Gradient.Stop(color: $0.1, location: $0.0) }),
        startPoint: start,
        endPoint: end
    )
}

private func horizontal(_ stops: [(CGFloat, Color)], _ startX: CGFloat, _ endX: CGFloat) -> GraphicsContext.Shading {
    gradient(stops, from: CGPoint(x: startX, y: 0), to: CGPoint(x: endX, y: 0))
}

private func vertical(_ stops: [(CGFloat, Color)], _ startY: CGFloat, _ endY: CGFloat) -> GraphicsContext.Shading {
    gradient(stops, from: CGPoint(x: 0, y: startY), to: CGPoint(x: 0, y: endY))
}

private func combined(_ paths: Path...) -> Path {
    var all = Path()
    for path in paths { all.addPath(path) }
    return all
}

/// A canvas that may draw past its frame on every side, as a Compose `Canvas`
/// does: it is laid out at the size it is given, and `size` in `draw` is that
/// size, but the drawing is not cut off at its edge. It takes no touches, so
/// a touch beside the frame reaches what is there.
private struct SpillCanvas: View {
    var spill: CGFloat = 40
    var draw: (inout GraphicsContext, CGSize) -> Void

    var body: some View {
        Canvas { context, size in
            context.translateBy(x: spill, y: spill)
            draw(&context, CGSize(width: size.width - spill * 2, height: size.height - spill * 2))
        }
        .padding(-spill)
        .allowsHitTesting(false)
    }
}

// ---- Pencil ---------------------------------------------------------------------------

private enum Pencil {
    static let strips = [
        PathData.path("M8 38.8965L12.2828 37.4689V106.538H8V38.8965Z"),
        PathData.path("M12.2832 36.993H17.5177V106.538H12.2832V36.993Z"),
        PathData.path("M17.5176 36.993H22.7521V106.538H17.5176V36.993Z"),
        PathData.path("M22.752 30.9448L27.0347 38.8965V106.538H22.752V30.9448Z"),
    ]
    static let cone = PathData.path(
        "M16.5909 2.88078C16.8233 1.90625 18.2099 1.90623 18.4423 2.88075L19.896 8.97414L22.2755 18.9483" +
            "L27.0345 38.8965L23.9871 38.0231C23.1982 37.7969 22.3511 37.9039 21.6431 38.3189L18.023 40.4414" +
            "C17.7107 40.6245 17.3238 40.6245 17.0115 40.4414L13.0218 38.1023C12.5499 37.8256 11.9851 37.7543 " +
            "11.4592 37.905L8 38.8965L12.7583 18.9483L15.1374 8.97414L16.5909 2.88078Z"
    )
    static let lead = PathData.path("M16.7391 2.26209C16.9345 1.44293 18.1 1.44293 18.2954 2.26209L20.3725 10.969H14.6621L16.7391 2.26209Z")
    static let outline = combined(cone, Path(edges(8, 37, 27.03, 106.5)))
    static var coneShade: GraphicsContext.Shading {
        gradient(
            [(0, shadeOf(0.1)), (0.3125, clear), (1, clear)],
            from: CGPoint(x: 22.1949, y: 19.2552),
            to: CGPoint(x: 11.0983, y: 21.5941)
        )
    }
}

/// Light and dark laid over the four strips of a barrel, so a flat colour reads as round.
private let barrelTints: [Color?] = [Color.white.opacity(0.1), nil, shadeOf(0.1), shadeOf(0.2)]

/// The pencil. Its barrel and lead take the colour it writes in.
struct PencilArt: View {
    var ink: Color
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        Canvas { context, size in
            context.artFrame(36, 60, in: size) { art in
                art.castShadow(Pencil.outline, color: shadeOf(0.2), deviation: 4, dy: 4)
                for (index, strip) in Pencil.strips.enumerated() {
                    art.fill(strip, with: .color(ink))
                    if let tint = barrelTints[index] { art.fill(strip, with: .color(tint)) }
                }
                art.fill(Pencil.cone, with: .color(Color(argb: 0xFFF1_F1F1)))
                art.fill(Pencil.cone, with: Pencil.coneShade)
                art.fill(Pencil.lead, with: .color(ink))
                art.nightEdge(Pencil.outline, ink: ink, dark: scheme == .dark)
            }
        }
        .frame(width: 36, height: 60)
    }
}

/// Inks darker than this need the night edge to be seen on the dark tray.
private let darkInk = 0.25

private extension GraphicsContext {
    /// On the dark tray a pen holding dark ink would sink into it: by night its
    /// barrel gets a faint light edge, as a lamp catches the edge of a dark pen.
    func nightEdge(_ outline: Path, ink: Color, dark: Bool) {
        guard dark, ArtColor(ink, in: environment).luminance <= darkInk else { return }
        stroke(outline, with: .color(Color.white.opacity(0.3)), style: edge())
    }
}

// ---- Ballpoint ------------------------------------------------------------------------

private enum Ballpoint {
    static let cone = PathData.path("M10.4 30L15.95 8.6C16.3 7.25 18.7 7.25 19.05 8.6L24.6 30H10.4Z")
    static let point = PathData.path("M16.25 8.7L17.1 5.2H17.9L18.75 8.7H16.25Z")
    static let outline = combined(cone, Path(edges(8, 30, 27.03, 106.5)))
    static let strips: [(CGFloat, CGFloat)] = [(8, 12.28), (12.28, 17.52), (17.52, 22.75), (22.75, 27.03)]
    static var coneShade: GraphicsContext.Shading {
        gradient(
            [(0, shadeOf(0.12)), (0.4, clear), (1, clear)],
            from: CGPoint(x: 23.5, y: 19),
            to: CGPoint(x: 11.5, y: 21)
        )
    }
}

/// A ballpoint in the pencil's manner: the same barrel, a metal cone and a ball of ink.
struct BallpointArt: View {
    var ink: Color
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        Canvas { context, size in
            context.artFrame(36, 60, in: size) { art in
                art.castShadow(Ballpoint.outline, color: shadeOf(0.2), deviation: 4, dy: 4)
                for (index, (left, right)) in Ballpoint.strips.enumerated() {
                    let strip = Path(CGRect(x: left, y: 33.5, width: right - left, height: 73))
                    art.fill(strip, with: .color(ink))
                    if let tint = barrelTints[index] { art.fill(strip, with: .color(tint)) }
                }
                // The collar between barrel and cone.
                art.fill(Path(CGRect(x: 8, y: 30, width: 19.03, height: 3.5)), with: .color(Color(argb: 0xFFD6_D7DB)))
                art.fill(Path(CGRect(x: 9.6, y: 30, width: 2.4, height: 3.5)), with: .color(Color.white.opacity(0.55)))
                art.fill(Path(CGRect(x: 22.75, y: 30, width: 4.28, height: 3.5)), with: .color(shadeOf(0.12)))
                art.fill(Ballpoint.cone, with: .color(Color(argb: 0xFFF1_F1F1)))
                art.fill(Ballpoint.cone, with: Ballpoint.coneShade)
                art.fill(Ballpoint.point, with: .color(Color(argb: 0xFFB4_B5BB)))
                art.fill(Path(ellipseIn: CGRect(x: 17.5 - 1.15, y: 4.45 - 1.15, width: 2.3, height: 2.3)), with: .color(ink))
                art.nightEdge(Ballpoint.outline, ink: ink, dark: scheme == .dark)
            }
        }
        .frame(width: 36, height: 60)
    }
}

// ---- Highlighter ----------------------------------------------------------------------

private enum Highlighter {
    static let tip = PathData.path(
        "M11.4922 5.7205C11.4922 5.2902 11.7675 4.90814 12.1756 4.77193L16.1689 3.43934" +
            "C16.8165 3.22323 17.4855 3.70522 17.4855 4.38792V12H11.4922V5.7205Z"
    )
    static let neck = PathData.path(
        "M9.24747 11.5H19.7525V13.3774C19.7525 19.0605 20.9635 24.6784 23.3049 29.8568L24.5 32.5H4.5" +
            "L5.69508 29.8568C8.03645 24.6784 9.24747 19.0605 9.24747 13.3774V11.5Z"
    )
    static let outline = combined(tip, neck, Path(edges(4.5, 32.5, 24.5, 108)))
    static var bodyShade: GraphicsContext.Shading {
        horizontal([(0, clear), (0.53, clear), (1, shadeOf(0.1))], 4.5, 24.5)
    }
    static var neckShade: GraphicsContext.Shading {
        gradient(
            [(0.112839, clear), (0.634555, clear), (1, shadeOf(0.1))],
            from: CGPoint(x: 8.38889, y: 23.5),
            to: CGPoint(x: 20.6608, y: 21.5398)
        )
    }
    static var bandShade: GraphicsContext.Shading {
        horizontal([(0, clear), (0.835, shadeOf(0.198)), (1, shadeOf(0.154))], 4.5, 24.5)
    }
}

/// The highlighter: a pale body with its tip and one band in the ink colour.
struct HighlighterArt: View {
    var ink: Color

    var body: some View {
        Canvas { context, size in
            context.artFrame(29, 63, in: size) { art in
                art.castShadow(Highlighter.outline, color: shadeOf(0.25), deviation: 2, dy: 4)
                art.fill(Highlighter.tip, with: .color(ink))
                // The tip's upper face sits in a little shade.
                var face = art
                face.clip(to: Path(edges(11.4, 3.3, 17.5, 5.2)))
                face.fill(Highlighter.tip, with: .color(shadeOf(0.2)))
                let body = Path(CGRect(x: 4.5, y: 32.5, width: 20, height: 75.5))
                art.fill(body, with: .color(Color(argb: 0xFFF3_F3F3)))
                art.fill(body, with: Highlighter.bodyShade)
                art.fill(Highlighter.neck, with: .color(Color(argb: 0xFFFA_FAFA)))
                art.fill(Highlighter.neck, with: Highlighter.neckShade)
                let band = Path(CGRect(x: 4.5, y: 37, width: 20, height: 8))
                art.fill(band, with: .color(ink))
                art.fill(band, with: Highlighter.bandShade)
            }
        }
        .frame(width: 29, height: 63)
    }
}

// ---- Eraser ---------------------------------------------------------------------------

private enum Eraser {
    static let rubber = roundRect(edges(6, 2, 38, 61), 5.75)
    static let rubberEdge = roundRect(edges(6.5, 2.5, 37.5, 60.5), 5.25)
    static let gleam = roundRect(edges(32.75, 4.45, 36.2, 22.85), 1.725)
    static let sleeveShadow = PathData.path("M4 60H40V22C40 18.6863 37.3137 16 34 16H10C6.68629 16 4 18.6863 4 22V60Z")
    static let left = PathData.path(
        "M16.5 16.5H11H9.37046C8.79521 16.5 8.29403 16.8921 8.15566 17.4505L8.14174 17.5067" +
            "C7.93847 18.3269 7.27583 18.9534 6.44553 19.1105C5.89708 19.2142 5.5 19.6934 5.5 20.2516" +
            "V21.75V27.5V39V61.5H16.5V16.5Z"
    )
    static let right = PathData.path(
        "M27.5 16.5H33H34.6295C35.2048 16.5 35.706 16.8921 35.8443 17.4505L35.8583 17.5067" +
            "C36.0615 18.3269 36.7242 18.9534 37.5545 19.1105C38.1029 19.2142 38.5 19.6934 38.5 20.2516" +
            "V21.75V27.5V39V61.5H27.5V16.5Z"
    )
    static let middle = Path(edges(16.5, 16.5, 27.5, 61.5))
    static var darken: GraphicsContext.Shading { vertical([(0, clear), (1, shadeOf(0.2))], 16, 62) }
    static var lighten: GraphicsContext.Shading { vertical([(0, Color.white.opacity(0.2)), (1, clear)], 16, 62) }
}

/// The eraser: pale rubber in a sleeve of three stripes.
struct EraserArt: View {
    var body: some View {
        Canvas { context, size in
            context.artFrame(44, 49, in: size) { art in
                art.castShadow(Eraser.rubber, color: Color(argb: 0x2E42_4149), deviation: 2, dy: 4)
                art.fill(Eraser.rubber, with: .color(Color(argb: 0xFFF1_F1F1)))
                art.stroke(Eraser.rubberEdge, with: .color(Color(argb: 0xFFE3_E2E4)), style: edge())
                art.castShadow(Eraser.gleam, color: Color.white.opacity(0.78), deviation: 1.15)
                art.castShadow(Eraser.sleeveShadow, color: Color(argb: 0x3834_3434), deviation: 2)
                let line = Color(argb: 0xFFE7_E7E7)
                art.fill(Eraser.left, with: .color(Color(argb: 0xFF17_3654)))
                art.fill(Eraser.left, with: Eraser.darken)
                art.stroke(Eraser.left, with: .color(line), style: edge())
                art.fill(Eraser.right, with: .color(Color(argb: 0xFF1E_96EB)))
                art.fill(Eraser.right, with: Eraser.lighten)
                art.stroke(Eraser.right, with: .color(line), style: edge())
                art.fill(Eraser.middle, with: .color(Color(argb: 0xFFEF_FAFF)))
                art.fill(Eraser.middle, with: Eraser.darken)
                art.stroke(Eraser.middle, with: .color(line), style: edge())
            }
        }
        .frame(width: 44, height: 49)
    }
}

// ---- Shapes ---------------------------------------------------------------------------

/// The shapes' own colour, while the shape tool has no background colour chosen.
let trayShapeYellow = Color(argb: 0xFFFC_D34D)

/// Colours this pale would melt into the white tray, so they get an edge of their own deeper tone.
private let paleShape = 0.8

/// What the tray's shapes are painted in: the background new shapes will
/// have (`0xAARRGGBB`, clear for none), made opaque, or their own yellow.
func trayShapeFill(background argb: UInt32) -> Color {
    argb >> 24 != 0 ? Color(argb: argb | 0xFF00_0000) : trayShapeYellow
}

private extension GraphicsContext {
    func paintShape(_ path: Path, fill colour: Color) {
        fill(path, with: .color(colour))
        let own = ArtColor(colour, in: environment)
        if own.luminance > paleShape {
            let deeper = ArtColor.lerp(own, ArtColor(red: 0, green: 0, blue: 0), 0.18)
            stroke(path, with: .color(deeper.color), style: edge(1.2))
        }
    }
}

private let trianglePath = PathData.path("M0.8 49.2L31 0.8L61.2 49.2H0.8Z")

/// Where the three shapes stand in their slot, in units measured from the
/// middle of the slot, and how far each rises when it is pointed at or in
/// hand. The drawing and the test for which shape a pen is over share these.
enum ShapeStand {
    /// The three shapes of the tray, in the order they stand: square behind, circle, triangle in front.
    static let square = 0
    static let circle = 1
    static let triangle = 2

    // The tray is 64 tall and these count from its middle: raised, the square's top stays 8 below the tray's edge.
    static let squareLeft: CGFloat = -29
    private static let squareTop: CGFloat = -16
    static let squareSide: CGFloat = 40
    private static let squareRise: CGFloat = 8
    private static let circleX: CGFloat = -20
    private static let circleY: CGFloat = 29
    private static let circleRadius: CGFloat = 24
    private static let circleRise: CGFloat = 16
    static let circleLeft: CGFloat = circleX - circleRadius
    static let triangleLeft: CGFloat = -13
    private static let triangleTop: CGFloat = -2
    private static let triangleRise: CGFloat = 18

    static func squareTop(_ lift: CGFloat) -> CGFloat { squareTop - squareRise * lift }

    static func circleTop(_ lift: CGFloat) -> CGFloat { circleY - circleRadius - circleRise * lift }

    static func triangleTop(_ lift: CGFloat) -> CGFloat { triangleTop - triangleRise * lift }

    /// Which shape lies under a point, the one in front first, or -1 for none.
    ///
    /// - Parameters:
    ///   - lifts: how far each shape has risen, 0 to 1, by its index.
    ///   - front: the shape drawn over the others just now, or -1.
    static func shapeAt(x: CGFloat, y: CGFloat, lifts: [CGFloat], front: Int) -> Int {
        let order = (0...2).contains(front) ? [front, triangle, circle, square] : [triangle, circle, square]
        for shape in order where covers(shape, x: x, y: y, lift: lifts[shape]) { return shape }
        return -1
    }

    private static func covers(_ shape: Int, x: CGFloat, y: CGFloat, lift: CGFloat) -> Bool {
        switch shape {
        case square:
            let top = squareTop(lift)
            return x >= squareLeft && x <= squareLeft + squareSide && y >= top && y <= top + squareSide
        case circle:
            let dx = x - circleX
            let dy = y - (circleY - circleRise * lift)
            return dx * dx + dy * dy <= circleRadius * circleRadius
        default:
            // The triangle's point is at the top middle of its box, 62 wide and 50 tall.
            let top = triangleTop(lift) + 0.8
            let down = y - top
            return down >= 0 && down <= 48.4 && abs(x - (triangleLeft + 31)) <= down / 48.4 * 30.2
        }
    }
}

/// The three shapes, standing in their slot, in the background colour new
/// shapes will be filled with. Each has its own lift, from 0 at rest to 1 when
/// it is raised, and `front` names the one drawn over the others (or -1 to
/// leave them as they stand). It fills the slot it is given, and the shapes
/// may lean ten units out of either side of it.
struct ShapesArt: View {
    var square: CGFloat
    var circle: CGFloat
    var triangle: CGFloat
    var front: Int
    var fill: Color

    init(square: CGFloat, circle: CGFloat, triangle: CGFloat, front: Int, fill: Color = trayShapeYellow) {
        self.square = square
        self.circle = circle
        self.triangle = triangle
        self.front = front
        self.fill = fill
    }

    /// The three shapes raised together by the same share, for pictures of the tray.
    init(lift: CGFloat, fill: Color = trayShapeYellow) {
        self.init(square: lift, circle: lift, triangle: lift, front: -1, fill: fill)
    }

    /// How far past each side of the slot the shapes may show.
    private static let lean: CGFloat = 10

    var body: some View {
        Canvas { context, size in
            var art = context
            // The canvas reaches past the slot by the lean on either side, and is cut off there.
            art.clip(to: Path(CGRect(origin: .zero, size: size)))
            art.translateBy(x: size.width / 2, y: size.height / 2)
            let shadow = shadeOf(0.2)
            let order: [Int] = switch front {
            case ShapeStand.square: [ShapeStand.circle, ShapeStand.triangle, ShapeStand.square]
            case ShapeStand.circle: [ShapeStand.square, ShapeStand.triangle, ShapeStand.circle]
            default: [ShapeStand.square, ShapeStand.circle, ShapeStand.triangle]
            }
            for shape in order {
                var placed = art
                switch shape {
                case ShapeStand.square:
                    // Rounded square, a little smaller than the circle beside it.
                    placed.translateBy(x: ShapeStand.squareLeft, y: ShapeStand.squareTop(square))
                    let side = ShapeStand.squareSide
                    let path = roundRect(edges(0.5, 0.5, side - 0.5, side - 0.5), 4.5)
                    placed.castShadow(path, color: shadow, deviation: 2.5)
                    placed.paintShape(path, fill: fill)
                case ShapeStand.circle:
                    // Circle, 48 across.
                    placed.translateBy(x: ShapeStand.circleLeft, y: ShapeStand.circleTop(circle))
                    let path = Path(ellipseIn: edges(0.5, 0.5, 47.5, 47.5))
                    placed.castShadow(path, color: shadow, deviation: 2.5)
                    placed.paintShape(path, fill: fill)
                default:
                    // Triangle, 62 by 50.
                    placed.translateBy(x: ShapeStand.triangleLeft, y: ShapeStand.triangleTop(triangle))
                    placed.castShadow(trianglePath, color: shadow, deviation: 2.5)
                    placed.paintShape(trianglePath, fill: fill)
                }
            }
        }
        .padding(.horizontal, -ShapesArt.lean)
        .allowsHitTesting(false)
    }
}

// ---- Paper ------------------------------------------------------------------------------

extension GraphicsContext {
    /// The marks of a page template, small, as the ruling tiles of the paper
    /// card show them. `bounds` is the sheet to fill.
    func drawPattern(_ template: PaperTemplate, in bounds: CGRect, rule: Color, margin: Color) {
        let inset = bounds.width * 0.14
        let left = bounds.minX + inset
        let right = bounds.maxX - inset
        let top = bounds.minY + inset
        let bottom = bounds.maxY - inset
        let weight = max(bounds.width / 34, 0.6)

        func line(_ colour: Color, _ x0: CGFloat, _ y0: CGFloat, _ x1: CGFloat, _ y1: CGFloat, round: Bool = false) {
            var path = Path()
            path.move(to: CGPoint(x: x0, y: y0))
            path.addLine(to: CGPoint(x: x1, y: y1))
            stroke(path, with: .color(colour), style: StrokeStyle(lineWidth: weight, lineCap: round ? .round : .butt))
        }

        switch template {
        case .blank:
            break
        case .ruled:
            let gap = (bottom - top) / 5
            for row in 1...5 {
                let y = top + gap * CGFloat(row) - gap / 2
                line(rule, left, y, right, y, round: true)
            }
        case .grid:
            let columns = 4
            let cell = (right - left) / CGFloat(columns)
            let rows = Int((bottom - top) / cell)
            let height = CGFloat(rows) * cell
            let start = top + (bottom - top - height) / 2
            for column in 0...columns {
                let x = left + cell * CGFloat(column)
                line(rule, x, start, x, start + height)
            }
            for row in 0...rows {
                let y = start + cell * CGFloat(row)
                line(rule, left, y, right, y)
            }
        case .dots:
            let columns = 4
            let cell = (right - left) / CGFloat(columns - 1)
            let rows = Int((bottom - top) / cell) + 1
            let start = top + (bottom - top - CGFloat(rows - 1) * cell) / 2
            let radius = weight * 1.1
            for row in 0..<rows {
                for column in 0..<columns {
                    let x = left + cell * CGFloat(column)
                    let y = start + cell * CGFloat(row)
                    fill(Path(ellipseIn: CGRect(x: x - radius, y: y - radius, width: radius * 2, height: radius * 2)), with: .color(rule))
                }
            }
        case .cornell:
            // As the page itself has it: a title band, the cue column beside the notes, the summary at the foot.
            let head = top + (bottom - top) * 0.16
            let foot = top + (bottom - top) * 0.76
            let cue = left + (right - left) * 0.3
            let gap = (foot - head) / 4
            for row in 1...3 {
                let y = head + gap * CGFloat(row)
                line(rule, left, y, right, y, round: true)
            }
            line(rule, left, foot + gap, right, foot + gap, round: true)
            line(margin, left, head, right, head, round: true)
            line(margin, cue, head, cue, foot, round: true)
            line(margin, left, foot, right, foot, round: true)
        }
    }
}

// ---- Text and pictures -----------------------------------------------------------------

private let keyTop = Color(argb: 0xFFFF_FFFF)
private let keyTopFoot = Color(argb: 0xFFF0_F1F4)
private let keySide = Color(argb: 0xFFD6_D9E0)
private let keyEdge = Color(argb: 0xFFD0_D4DB)

/// The text tool: a key off a keyboard, its letter printed in the colour words
/// will be typed in. It stands in the tray like the pens, its foot below the edge.
struct TextKeyArt: View {
    var ink: Color

    var body: some View {
        SpillCanvas { context, _ in
            let face = CGSize(width: 40, height: 40)
            let depth: CGFloat = 5
            let round: CGFloat = 9
            let key = roundRect(CGRect(origin: CGPoint(x: 0, y: depth), size: face), round)
            context.castShadow(key, color: shadeOf(0.18), deviation: 3, dy: 2)
            // The side of the key, seen below its face.
            context.fill(key, with: .color(keySide))
            let top = roundRect(CGRect(origin: .zero, size: face), round)
            context.fill(top, with: vertical([(0, keyTop), (1, keyTopFoot)], 0, face.height))
            context.stroke(top, with: .color(keyEdge), style: edge())
            // The letter's line is set in the middle of the face, as Compose sets a measured line.
            // Android prints it in its serif, Noto Serif, in bold; the system's serif is heavier, and
            // at semibold it carries the same weight (and is the weight the app's serif titles use).
            let letter = context.resolve(
                Text("T").font(.system(size: 24, weight: .semibold, design: .serif)).foregroundStyle(ink)
            )
            let measured = letter.measure(in: CGSize(width: 200, height: 200))
            context.draw(
                letter,
                in: CGRect(
                    x: (face.width - measured.width) / 2,
                    y: (face.height - measured.height) / 2,
                    width: measured.width,
                    height: measured.height
                )
            )
        }
        .frame(width: 40, height: 52)
    }
}

private let printEdge = Color(argb: 0xFFE2_E3E6)
private let skyTop = Color(argb: 0xFF8E_C2FF)
private let skyFoot = Color(argb: 0xFFD8_ECFF)
private let sun = Color(argb: 0xFFFF_D45C)
private let hillFar = Color(argb: 0xFF7C_CB97)
private let hillNear = Color(argb: 0xFF4F_A672)

/// Stands a card in a slot: `x` units from the slot's left, 22 below its
/// middle at rest and 12 higher when raised, turned by `turn` degrees.
private func standCard(
    _ context: inout GraphicsContext, size: CGSize, x: CGFloat, lift: CGFloat, turn: Double,
    _ draw: (inout GraphicsContext) -> Void
) {
    var card = context
    card.translateBy(x: x, y: size.height / 2 + (22 - 12 * lift))
    card.rotate(by: .degrees(turn))
    draw(&card)
}

/// The picture tool: a photograph printed with a white border, standing a
/// little askew in its slot. It rises as a pen points at it. It fills the slot
/// it is given.
struct PictureArt: View {
    var lift: CGFloat

    var body: some View {
        SpillCanvas { context, size in
            // Its slot leaves room on the right only: the print stands against the left side.
            standCard(&context, size: size, x: 29, lift: lift, turn: -7 + 3 * Double(lift)) { $0.photoPrint() }
        }
    }
}

/// A link card cut from its sheet: a pale preview with a chain mark on it and
/// two lines of words beneath, leaning the other way from the print beside it.
/// It stands for links: web addresses, with or without their preview, videos
/// among them, and in time the pages a link leads to. It fills the slot it is given.
struct LinkArt: View {
    var lift: CGFloat

    var body: some View {
        SpillCanvas { context, size in
            standCard(&context, size: size, x: 28, lift: lift, turn: 6 - 3 * Double(lift)) { $0.linkCard() }
        }
    }
}

private let linkPreview = Color(argb: 0xFFE4_EFFA)
private let linkMark = Color(argb: 0xFF1E_7FD0)
// The words are tonal steps of the card's own blue, not ink: a sketch of a card, not its text.
private let linkWords = Color(argb: 0xFF9D_B8D6)
private let linkWordsQuiet = Color(argb: 0xFFD0_DDEA)

/// A table card cut from its sheet: a grid of cells with its heading row
/// shaded, leaning back the way the print does. It stands for adding a table.
/// It fills the slot it is given.
struct TableArt: View {
    var lift: CGFloat

    var body: some View {
        SpillCanvas { context, size in
            standCard(&context, size: size, x: 37, lift: lift, turn: -5 + 2.5 * Double(lift)) { $0.tableCard() }
        }
    }
}

private let tableHead = Color(argb: 0xFFDC_E9F6)
private let tableRule = Color(argb: 0xFFB4_C9DD)
/// The heading words: a deeper step of the heading's blue.
private let tableWords = Color(argb: 0xFF8D_AED0)

private extension GraphicsContext {
    /// A card's sheet: white, with a soft shadow beneath and a pale edge.
    func sheet(_ card: Path) {
        castShadow(card, color: shadeOf(0.18), deviation: 2.5, dy: 1.5)
        fill(card, with: .color(.white))
        stroke(card, with: .color(printEdge), style: edge())
    }

    mutating func linkCard() {
        let width: CGFloat = 52
        let height: CGFloat = 50
        translateBy(x: -width / 2, y: -height / 2)
        sheet(roundRect(edges(0, 0, width, height), 5))
        let preview = edges(4, 4, width - 4, 31)
        fill(roundRect(preview, 3), with: .color(linkPreview))
        // The chain mark: two rounded links, each through the other, laid along the diagonal.
        var chain = self
        chain.translateBy(x: preview.midX, y: preview.midY)
        chain.rotate(by: .degrees(-45))
        let ring = StrokeStyle(lineWidth: 2.6, lineCap: .round, lineJoin: .miter, miterLimit: 4)
        chain.stroke(roundRect(CGRect(x: -11.5, y: -4.25, width: 14, height: 8.5), 4.25), with: .color(linkMark), style: ring)
        chain.stroke(roundRect(CGRect(x: -2.5, y: -4.25, width: 14, height: 8.5), 4.25), with: .color(linkMark), style: ring)
        fill(roundRect(CGRect(x: 5, y: 36, width: 30, height: 3.4), 1.7), with: .color(linkWords))
        fill(roundRect(CGRect(x: 5, y: 42, width: 20, height: 3), 1.5), with: .color(linkWordsQuiet))
    }

    mutating func tableCard() {
        let width: CGFloat = 52
        let height: CGFloat = 48
        translateBy(x: -width / 2, y: -height / 2)
        sheet(roundRect(edges(0, 0, width, height), 5))
        let grid = edges(5, 5, width - 5, height - 5)
        let columns = 3
        let rows = 4
        let cellWidth = grid.width / CGFloat(columns)
        let cellHeight = grid.height / CGFloat(rows)
        // The heading row, shaded, its upper corners rounded to the grid's.
        fill(roundRect(CGRect(x: grid.minX, y: grid.minY, width: grid.width, height: cellHeight), 2), with: .color(tableHead))
        fill(Path(CGRect(x: grid.minX, y: grid.minY + 2, width: grid.width, height: cellHeight - 2)), with: .color(tableHead))
        var rules = Path()
        for column in 1..<columns {
            let x = grid.minX + cellWidth * CGFloat(column)
            rules.move(to: CGPoint(x: x, y: grid.minY))
            rules.addLine(to: CGPoint(x: x, y: grid.maxY))
        }
        for row in 1..<rows {
            let y = grid.minY + cellHeight * CGFloat(row)
            rules.move(to: CGPoint(x: grid.minX, y: y))
            rules.addLine(to: CGPoint(x: grid.maxX, y: y))
        }
        stroke(rules, with: .color(tableRule), style: edge())
        stroke(roundRect(grid, 2), with: .color(tableRule), style: edge())
        // A word in each heading.
        for column in 0..<columns {
            let x = grid.minX + cellWidth * CGFloat(column) + 3
            fill(
                roundRect(CGRect(x: x, y: grid.minY + cellHeight / 2 - 1.3, width: cellWidth - 7, height: 2.6), 1.3),
                with: .color(tableWords)
            )
        }
    }

    /// The photograph: a print with a white border, a sky, a sun and two hills.
    mutating func photoPrint() {
        let width: CGFloat = 50
        let height: CGFloat = 58
        translateBy(x: -width / 2, y: -height / 2)
        sheet(roundRect(edges(0, 0, width, height), 3))
        let border: CGFloat = 4.5
        let photo = edges(border, border, width - border, height - border * 3)
        var picture = self
        picture.clip(to: Path(photo))
        picture.fill(Path(photo), with: vertical([(0, skyTop), (1, skyFoot)], photo.minY, photo.maxY))
        picture.fill(
            Path(ellipseIn: CGRect(x: photo.maxX - 11 - 5.5, y: photo.minY + 11 - 5.5, width: 11, height: 11)),
            with: .color(sun)
        )
        var far = Path()
        far.move(to: CGPoint(x: photo.minX, y: photo.maxY - 12))
        far.addCurve(
            to: CGPoint(x: photo.minX + 30, y: photo.maxY - 12),
            control1: CGPoint(x: photo.minX + 10, y: photo.maxY - 24),
            control2: CGPoint(x: photo.minX + 20, y: photo.maxY - 22)
        )
        far.addLine(to: CGPoint(x: photo.maxX, y: photo.maxY - 16))
        far.addLine(to: CGPoint(x: photo.maxX, y: photo.maxY))
        far.addLine(to: CGPoint(x: photo.minX, y: photo.maxY))
        far.closeSubpath()
        picture.fill(far, with: .color(hillFar))
        var near = Path()
        near.move(to: CGPoint(x: photo.minX, y: photo.maxY - 4))
        near.addCurve(
            to: CGPoint(x: photo.maxX, y: photo.maxY - 8),
            control1: CGPoint(x: photo.minX + 16, y: photo.maxY - 14),
            control2: CGPoint(x: photo.maxX - 14, y: photo.maxY - 18)
        )
        near.addLine(to: CGPoint(x: photo.maxX, y: photo.maxY))
        near.addLine(to: CGPoint(x: photo.minX, y: photo.maxY))
        near.closeSubpath()
        picture.fill(near, with: .color(hillNear))
    }
}
