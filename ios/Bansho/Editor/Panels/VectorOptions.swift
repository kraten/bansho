import BanshoModel
import SwiftUI

// The options of a shape's or a line's look, what a whiteboard offers, as
// Android's tray/VectorOptions.kt sets them out: each choice a small drawing
// of itself on a tile, the chosen one on the accent's tint. Used by the
// tools' cards, for what they draw next, and by the selection's Style card,
// for what is drawn.

/// How a shape or a line looks, as the options show it: the values, and
/// which of the options apply. `widthIndex` is -1 when no width offered is the one in use.
struct LookState {
    var look: VectorStyle
    var widths: [Float]
    var widthIndex: Int
    /// Arrowheads apply: lines are among what is set.
    var lines: Bool
    /// Backgrounds apply: shapes are among what is set.
    var boxes: Bool
    /// Edges apply: shapes with corners are among what is set.
    var roundable: Bool
    var startHead: LineHead? = nil
    var endHead: LineHead? = nil
}

/// One change made on the options.
enum LookEdit: Equatable {
    case background(UInt32)
    case fill(VectorFillStyle)
    case width(Float)
    case line(VectorStrokeStyle)
    case sloppiness(Int)
    case edges(Bool)
    case opacity(Int)
    case startHead(LineHead)
    case endHead(LineHead)
}

extension VectorStyle {
    /// The style with one change made; changes to the width and the heads are not the style's and leave it alone.
    func withEdit(_ edit: LookEdit) -> VectorStyle {
        var copy = self
        switch edit {
        case .background(let argb): copy.fillColor = argb
        case .fill(let fill): copy.fillStyle = fill
        case .width(let width): copy.strokeWidth = width
        case .line(let style): copy.strokeStyle = style
        case .sloppiness(let roughness): copy.roughness = roughness
        case .edges(let round): copy.roundEdges = round
        case .opacity(let opacity): copy.opacity = opacity
        case .startHead, .endHead: break
        }
        return copy
    }
}

/// The options of a look: arrowheads, background and fill, stroke width and
/// style, sloppiness, edges and opacity, as far as each applies.
struct LookOptions: View {
    let state: LookState
    let onEdit: (LookEdit) -> Void
    @State private var anyBackground = false

    var body: some View {
        let look = state.look
        VStack(alignment: .leading, spacing: 14) {
            if state.lines {
                OptionSection(S.panelArrowheads) {
                    VStack(alignment: .leading, spacing: 8) {
                        HeadRow(label: S.panelArrowStart, picked: state.startHead, atStart: true) { onEdit(.startHead($0)) }
                        HeadRow(label: S.panelArrowEnd, picked: state.endHead, atStart: false) { onEdit(.endHead($0)) }
                    }
                }
            }
            if state.boxes {
                OptionSection(S.panelBackground) {
                    SpaceBetweenRow {
                        ForEach(Array(Defaults.backgrounds.enumerated()), id: \.offset) { index, argb in
                            BackgroundDot(
                                argb: argb,
                                picked: look.fillColor == argb || (argb == 0 && !look.hasFill),
                                label: argb == 0 ? S.backgroundNone : S.backgroundColour(index)
                            ) { onEdit(.background(argb)) }
                        }
                        AnyColourDot(
                            current: look.fillColor,
                            offered: !look.hasFill || Defaults.backgrounds.contains(look.fillColor),
                            open: anyBackground,
                            dot: 30
                        ) { anyBackground.toggle() }
                    }
                    .frame(maxWidth: .infinity)
                    if anyBackground {
                        ColourPicker(initial: look.hasFill ? look.fillColor : Defaults.backgrounds[3]) { onEdit(.background($0)) }
                    }
                }
                if look.hasFill {
                    OptionSection(S.panelFill) {
                        Tiles(
                            options: [VectorFillStyle.hachure, .crossHatch, .solid],
                            picked: look.fillStyle,
                            label: \.label,
                            glyph: { context, size, fill, color in
                                fillGlyph(&context, size, fill, color, background: look.fillColor | 0xFF00_0000)
                            }
                        ) { onEdit(.fill($0)) }
                    }
                }
            }
            OptionSection(S.panelStrokeWidth) {
                Tiles(
                    options: Array(state.widths.indices),
                    picked: state.widthIndex,
                    label: widthLabel,
                    glyph: { context, size, index, color in widthGlyph(&context, size, index, color) }
                ) { onEdit(.width(state.widths[$0])) }
            }
            OptionSection(S.panelStrokeStyle) {
                Tiles(
                    options: VectorStrokeStyle.allCases,
                    picked: look.strokeStyle,
                    label: \.label,
                    glyph: { context, size, style, color in strokeStyleGlyph(&context, size, style, color) }
                ) { onEdit(.line($0)) }
            }
            OptionSection(S.panelSloppiness) {
                Tiles(
                    options: [0, 1, 2],
                    picked: look.roughness,
                    label: sloppinessLabel,
                    glyph: { context, size, roughness, color in sloppinessGlyph(&context, size, roughness, color) }
                ) { onEdit(.sloppiness($0)) }
            }
            if state.roundable {
                OptionSection(S.panelEdges) {
                    Tiles(
                        options: [false, true],
                        picked: look.roundEdges,
                        label: { $0 ? S.edgesRound : S.edgesSharp },
                        glyph: { context, size, round, color in edgesGlyph(&context, size, round, color) }
                    ) { onEdit(.edges($0)) }
                }
            }
            OpacityOption(value: look.opacity) { onEdit(.opacity($0)) }
        }
    }
}

/// The look of what the shape tool or the arrow tool draws next.
struct VectorOptions: View {
    let tool: Tool
    @Binding var tools: ToolState

    var body: some View {
        if let preset = tools.preset(tool) {
            LookOptions(state: LookState(
                look: tools.vectorStyle(tool),
                widths: preset.sizes,
                widthIndex: preset.sizeIndex,
                lines: tool == .arrow,
                boxes: tool == .shape,
                roundable: tool == .shape && roundableShapes.contains(tools.shapeKind),
                startHead: tools.arrowStart,
                endHead: tools.arrowEnd
            )) { edit in
                var now = tools
                switch edit {
                case .width(let width):
                    if var preset = now.preset(tool), let index = preset.sizes.firstIndex(of: width) {
                        preset.sizeIndex = index
                        now = now.withPreset(tool, preset)
                    }
                case .startHead(let head): now.arrowStart = head
                case .endHead(let head): now.arrowEnd = head
                default: now = now.withLook(tool) { $0.withEdit(edit) }
                }
                tools = now
            }
        }
    }
}

/// The look of the shapes and lines selected, to change in place: the same
/// options as their tools offer, with the kind of shape or line first. What
/// the selected ones do not share is shown with nothing picked.
struct SelectionStyle: View {
    let look: SelectionLook
    let onEdit: (StyleEdit) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            if look.boxes && !look.lines {
                OptionSection(S.panelShape) {
                    Tiles(
                        options: boxShapes.map(\.0),
                        picked: look.kind,
                        label: { kind in boxShapes.first { $0.0 == kind }?.1.label ?? "" },
                        glyph: { context, size, kind, color in
                            if let shape = boxShapes.first(where: { $0.0 == kind })?.1 {
                                shapeGlyph(&context, size, shape, color, fill: look.style.backgroundOrNil)
                            }
                        },
                        tileWidth: 52
                    ) { onEdit(.kind($0)) }
                }
            }
            if look.lines && !look.boxes {
                OptionSection(S.panelArrowType) {
                    Tiles(
                        options: LineType.allCases,
                        picked: look.lineType,
                        label: \.label,
                        glyph: { context, size, type, color in arrowTypeGlyph(&context, size, type, color) }
                    ) { onEdit(.type($0)) }
                }
            }
            OptionSection(S.panelStroke) {
                VStack(alignment: .leading, spacing: 10) {
                    let colours = Defaults.pen.colors
                    ForEach(0..<(colours.count + 4) / 5, id: \.self) { row in
                        SpaceBetweenRow {
                            ForEach(row * 5..<min(colours.count, row * 5 + 5), id: \.self) { index in
                                CardColourDot(
                                    color: Color(argb: colours[index]),
                                    picked: colours[index] == look.style.strokeColor,
                                    label: S.toolColour(index + 1),
                                    dot: 28
                                ) { onEdit(.stroke(colours[index])) }
                            }
                        }
                        .frame(maxWidth: .infinity)
                    }
                    AnyColour(
                        current: look.style.strokeColor,
                        offered: colours.contains(look.style.strokeColor),
                        dot: 24,
                        onPick: { onEdit(.stroke($0)) }
                    )
                }
            }
            LookOptions(state: LookState(
                look: look.style,
                widths: Defaults.vectorWidths,
                widthIndex: Defaults.vectorWidths.firstIndex(of: look.style.strokeWidth) ?? -1,
                lines: look.lines,
                boxes: look.boxes,
                roundable: look.roundable,
                startHead: look.startHead,
                endHead: look.endHead
            )) { edit in
                switch edit {
                case .background(let argb): onEdit(.background(argb))
                case .fill(let fill): onEdit(.fill(fill))
                case .width(let width): onEdit(.width(width))
                case .line(let style): onEdit(.line(style))
                case .sloppiness(let roughness): onEdit(.sloppiness(roughness))
                case .edges(let round): onEdit(.edges(round))
                case .opacity(let opacity): onEdit(.opacity(opacity))
                case .startHead(let head): onEdit(.startHead(head))
                case .endHead(let head): onEdit(.endHead(head))
                }
            }
        }
        .padding(.horizontal, 18)
        .padding(.vertical, 12)
        .frame(width: 320)
    }
}

/// The arrow types as tiles, for the card of the arrow tool.
struct ArrowTypeTiles: View {
    let picked: LineType
    let onPick: (LineType) -> Void

    var body: some View {
        Tiles(
            options: LineType.allCases,
            picked: picked,
            label: \.label,
            glyph: { context, size, type, color in arrowTypeGlyph(&context, size, type, color) },
            onPick: onPick
        )
    }
}

/// The shapes a shape can be changed into, with the tool's drawing and name for each.
private let boxShapes: [(VectorKind, ShapeKind)] = [
    (.rectangle, .rectangle),
    (.diamond, .diamond),
    (.ellipse, .ellipse),
    (.triangle, .triangle),
]

/// The shapes that have corners to round.
let roundableShapes: Set<ShapeKind> = [.rectangle, .diamond, .triangle]

/// A group of options under its name.
struct OptionSection<Content: View>: View {
    let title: String
    @ViewBuilder var content: () -> Content

    init(_ title: String, @ViewBuilder content: @escaping () -> Content) {
        self.title = title
        self.content = content
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(title).cardText(.label).foregroundStyle(Tone.body)
            content()
        }
    }
}

private struct HeadRow: View {
    let label: String
    let picked: LineHead?
    let atStart: Bool
    let onPick: (LineHead) -> Void

    var body: some View {
        HStack(spacing: 0) {
            Text(label)
                .cardText(.value)
                .foregroundStyle(Tone.quiet)
                .lineLimit(1)
                .frame(width: 40, height: 20, alignment: .topLeading)
            Tiles(
                options: LineHead.allCases,
                picked: picked,
                label: \.label,
                glyph: { context, size, head, color in headGlyph(&context, size, head, atStart, color) },
                tileWidth: 40,
                onPick: onPick
            )
        }
    }
}

/// A background swatch; the first stands for none, and shows the paper through as a small chequer.
private struct BackgroundDot: View {
    let argb: UInt32
    let picked: Bool
    let label: String
    let action: () -> Void

    var body: some View {
        Canvas { context, size in
            let center = CGPoint(x: size.width / 2, y: size.height / 2)
            let radius: CGFloat = 15
            let circle = Path(ellipseIn: CGRect(x: center.x - radius, y: center.y - radius, width: radius * 2, height: radius * 2))
            if argb == 0 {
                context.drawLayer { layer in
                    layer.clip(to: circle)
                    layer.fill(circle, with: .color(Tone.surface))
                    let cell: CGFloat = 5
                    var y = center.y - radius
                    var row = 0
                    while y < center.y + radius {
                        var x = center.x - radius + (row % 2 == 0 ? 0 : cell)
                        while x < center.x + radius {
                            layer.fill(Path(CGRect(x: x, y: y, width: cell, height: cell)), with: .color(Tone.pressed))
                            x += cell * 2
                        }
                        y += cell
                        row += 1
                    }
                }
            } else {
                context.fill(circle, with: .color(Color(argb: argb)))
            }
            let edge = radius - 0.25
            context.stroke(
                Path(ellipseIn: CGRect(x: center.x - edge, y: center.y - edge, width: edge * 2, height: edge * 2)),
                with: .color(TrayColors.dotEdge), lineWidth: 0.5
            )
            if picked {
                let ring = radius + 3.5
                context.stroke(
                    Path(ellipseIn: CGRect(x: center.x - ring, y: center.y - ring, width: ring * 2, height: ring * 2)),
                    with: .color(Tone.accent), lineWidth: 1.5
                )
            }
        }
        // The ring of the one picked lies outside the dot's square, so the drawing is given room round it.
        .frame(width: 34 + 12, height: 34 + 12)
        .padding(-6)
        .contentShape(Rectangle())
        .onTapGesture(perform: action)
        .accessibilityElement()
        .accessibilityLabel(label)
        .accessibilityAddTraits(picked ? [.isButton, .isSelected] : .isButton)
    }
}

private struct OpacityOption: View {
    let value: Int
    let onChange: (Int) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 0) {
                Text(S.panelOpacity).cardText(.label).foregroundStyle(Tone.body)
                    .frame(maxWidth: .infinity, alignment: .leading)
                ValuePill(text: "\(value)")
            }
            PanelSlider(value: Float(value), range: 0...100, label: S.panelOpacity) { moved in
                let whole = Int(moved.rounded())
                if whole != value { onChange(whole) }
            }
        }
    }
}

// MARK: - What the tool will draw

/// What the shape or arrow tool will draw, fitted to the window, in a frame
/// of 300 by 80 page points as Android's `drawVectorSample` lays it.
///
/// Android draws it with the whiteboard's sketcher, in its true hand-drawn
/// look. Until the sketcher comes to the Swift model, this draws the outline
/// the sketch would follow, in the same colours, widths, dashes and fill.
func drawVectorSample(_ context: inout GraphicsContext, _ size: CGSize, tool: Tool, tools: ToolState) {
    let unit = min(size.width / 300, size.height / 80)
    let left = (size.width - 300 * unit) / 2
    let top = (size.height - 80 * unit) / 2
    let style = tools.vectorStyle(tool)
    let line = tool == .arrow || tools.shapeKind == .line || tools.shapeKind == .arrow
    let elbow = tools.arrowType == .elbow && tool == .arrow
    let (x0, y0, x1, y1): (CGFloat, CGFloat, CGFloat, CGFloat) = line
        ? (60, elbow ? 18 : 52, 240, elbow ? 62 : 28)
        : (105, 12, 195, 68)
    func at(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: left + x * unit, y: top + y * unit) }
    let width = CGFloat(style.strokeWidth) * unit
    let ink = Color(argb: style.strokeColor | 0xFF00_0000)
    let dash: [CGFloat] = switch style.strokeStyle {
    case .solid: []
    case .dashed: [8 * unit, (8 + CGFloat(style.strokeWidth)) * unit]
    case .dotted: [0.01, (6 + CGFloat(style.strokeWidth)) * unit]
    }
    let stroke = StrokeStyle(lineWidth: width, lineCap: .round, lineJoin: .round, dash: dash)
    context.opacity = Double(style.opacity) / 100
    if line {
        let type: LineType = tool == .arrow ? tools.arrowType : .straight
        var path = Path()
        let start = at(x0, y0)
        let end = at(x1, y1)
        var startAngle = atan2(end.y - start.y, end.x - start.x) + .pi
        var endAngle = atan2(end.y - start.y, end.x - start.x)
        switch type {
        case .straight:
            path.move(to: start)
            path.addLine(to: end)
        case .curved:
            // Gently bowed, as a curved arrow comes out: the middle lifted off the straight line.
            let mid = CGPoint(x: (start.x + end.x) / 2, y: (start.y + end.y) / 2)
            let length = hypot(end.x - start.x, end.y - start.y)
            let normal = CGPoint(x: (end.y - start.y) / length, y: -(end.x - start.x) / length)
            let control = CGPoint(x: mid.x + normal.x * length * 0.35, y: mid.y + normal.y * length * 0.35)
            path.move(to: start)
            path.addQuadCurve(to: end, control: control)
            startAngle = atan2(control.y - start.y, control.x - start.x) + .pi
            endAngle = atan2(end.y - control.y, end.x - control.x)
        case .elbow:
            let middle = (start.x + end.x) / 2
            path.addLines([start, CGPoint(x: middle, y: start.y), CGPoint(x: middle, y: end.y), end])
            startAngle = .pi
            endAngle = 0
        }
        context.stroke(path, with: .color(ink), style: stroke)
        let startHead: LineHead = tool == .arrow ? tools.arrowStart : .none
        let endHead: LineHead = tool == .arrow ? tools.arrowEnd : (tools.shapeKind == .arrow ? .arrow : .none)
        let length = CGFloat(VectorElement.headLength(style.strokeWidth)) * unit
        drawHead(&context, startHead, at: start, angle: startAngle, length: length, width: width, ink: ink)
        drawHead(&context, endHead, at: end, angle: endAngle, length: length, width: width, ink: ink)
        return
    }
    let box = CGRect(x: at(x0, y0).x, y: at(x0, y0).y, width: (x1 - x0) * unit, height: (y1 - y0) * unit)
    let shape: Path = switch tools.shapeKind {
    case .ellipse: Path(ellipseIn: box)
    case .triangle:
        Path { path in
            path.addLines([CGPoint(x: box.midX, y: box.minY), CGPoint(x: box.maxX, y: box.maxY), CGPoint(x: box.minX, y: box.maxY)])
            path.closeSubpath()
        }
    case .diamond:
        Path { path in
            path.addLines([CGPoint(x: box.midX, y: box.minY), CGPoint(x: box.maxX, y: box.midY), CGPoint(x: box.midX, y: box.maxY), CGPoint(x: box.minX, y: box.midY)])
            path.closeSubpath()
        }
    default:
        Path(roundedRect: box, cornerRadius: style.roundEdges ? min(box.width, box.height) * 0.25 : 0)
    }
    if style.hasFill {
        let wash = Color(argb: style.fillColor | 0xFF00_0000)
        if style.fillStyle == .solid {
            context.fill(shape, with: .color(wash))
        } else {
            context.drawLayer { layer in
                layer.clip(to: shape)
                let gap = max(4, CGFloat(style.strokeWidth) * 4) * unit
                var x = box.minX - box.height
                while x < box.maxX {
                    var hachure = Path()
                    hachure.move(to: CGPoint(x: x, y: box.maxY))
                    hachure.addLine(to: CGPoint(x: x + box.height, y: box.minY))
                    if style.fillStyle == .crossHatch {
                        hachure.move(to: CGPoint(x: x, y: box.minY))
                        hachure.addLine(to: CGPoint(x: x + box.height, y: box.maxY))
                    }
                    layer.stroke(hachure, with: .color(wash), lineWidth: max(1, width / 2))
                    x += gap
                }
            }
        }
    }
    context.stroke(shape, with: .color(ink), style: stroke)
}

private func drawHead(_ context: inout GraphicsContext, _ head: LineHead, at tip: CGPoint, angle: CGFloat, length: CGFloat, width: CGFloat, ink: Color) {
    let back = angle + .pi
    func point(_ turn: CGFloat, _ reach: CGFloat) -> CGPoint {
        CGPoint(x: tip.x + reach * cos(back + turn), y: tip.y + reach * sin(back + turn))
    }
    let stroke = StrokeStyle(lineWidth: width, lineCap: .round, lineJoin: .round)
    switch head {
    case .none: break
    case .arrow:
        var path = Path()
        path.addLines([point(.pi / 7, length), tip, point(-.pi / 7, length)])
        context.stroke(path, with: .color(ink), style: stroke)
    case .triangle:
        var path = Path()
        path.addLines([point(.pi / 7, length), tip, point(-.pi / 7, length)])
        path.closeSubpath()
        context.fill(path, with: .color(ink))
        context.stroke(path, with: .color(ink), style: stroke)
    case .dot:
        let radius = length * 0.3
        let center = point(0, radius)
        context.fill(Path(ellipseIn: CGRect(x: center.x - radius, y: center.y - radius, width: radius * 2, height: radius * 2)), with: .color(ink))
    case .bar:
        var path = Path()
        path.move(to: point(.pi / 2, length * 0.45))
        path.addLine(to: point(-.pi / 2, length * 0.45))
        context.stroke(path, with: .color(ink), style: stroke)
    }
}

// MARK: - Names

private func widthLabel(_ index: Int) -> String {
    switch index {
    case 0: S.widthThin
    case 1: S.widthBold
    default: S.widthExtraBold
    }
}

private func sloppinessLabel(_ roughness: Int) -> String {
    switch roughness {
    case 0: S.sloppinessArchitect
    case 1: S.sloppinessArtist
    default: S.sloppinessCartoonist
    }
}

extension VectorStrokeStyle {
    var label: String {
        switch self {
        case .solid: S.styleSolid
        case .dashed: S.styleDashed
        case .dotted: S.styleDotted
        }
    }
}

extension VectorFillStyle {
    var label: String {
        switch self {
        case .hachure: S.fillHachure
        case .crossHatch: S.fillCrossHatch
        case .solid: S.fillSolid
        }
    }
}

extension LineHead {
    var label: String {
        switch self {
        case .none: S.headNone
        case .arrow: S.headArrow
        case .triangle: S.headTriangle
        case .dot: S.headDot
        case .bar: S.headBar
        }
    }
}

// MARK: - Glyphs, each on a square 24 units across

private struct Grid24 {
    let size: CGSize
    func at(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: x * size.width / 24, y: y * size.height / 24) }
    func u(_ value: CGFloat) -> CGFloat { value * size.width / 24 }
    func stroke(_ width: CGFloat = 1.6) -> StrokeStyle { StrokeStyle(lineWidth: u(width), lineCap: .round, lineJoin: .round) }
}

private func line(_ context: inout GraphicsContext, _ color: Color, _ a: CGPoint, _ b: CGPoint, _ style: StrokeStyle) {
    var path = Path()
    path.move(to: a)
    path.addLine(to: b)
    context.stroke(path, with: .color(color), style: style)
}

private func widthGlyph(_ context: inout GraphicsContext, _ size: CGSize, _ index: Int, _ color: Color) {
    let g = Grid24(size: size)
    let weight: CGFloat = switch index {
    case 0: 1.2
    case 1: 2.4
    default: 4
    }
    line(&context, color, g.at(5, 12), g.at(19, 12), StrokeStyle(lineWidth: g.u(weight), lineCap: .round))
}

private func strokeStyleGlyph(_ context: inout GraphicsContext, _ size: CGSize, _ style: VectorStrokeStyle, _ color: Color) {
    let g = Grid24(size: size)
    let dash: [CGFloat] = switch style {
    case .solid: []
    case .dashed: [g.u(3.6), g.u(2.6)]
    case .dotted: [0.01, g.u(2.6)]
    }
    line(&context, color, g.at(4.5, 12), g.at(19.5, 12), StrokeStyle(lineWidth: g.u(2), lineCap: .round, dash: dash))
}

/// A short scribble: once for a steady hand, a looser one for an artist, doubled for a cartoonist.
private func sloppinessGlyph(_ context: inout GraphicsContext, _ size: CGSize, _ roughness: Int, _ color: Color) {
    let g = Grid24(size: size)
    func wave(_ dy: CGFloat, _ swing: CGFloat, _ tilt: CGFloat) -> Path {
        var path = Path()
        path.move(to: g.at(4, 15 + dy))
        let steps = 24
        for i in 1...steps {
            let t = CGFloat(i) / CGFloat(steps)
            path.addLine(to: g.at(4 + 16 * t, 15 + dy - 6 * t * tilt + swing * sin(t * .pi * 2)))
        }
        return path
    }
    switch roughness {
    case 0: context.stroke(wave(0, 1.6, 0.4), with: .color(color), style: g.stroke())
    case 1: context.stroke(wave(0, 3, 0.5), with: .color(color), style: g.stroke(2))
    default:
        context.stroke(wave(-1.4, 3, 0.5), with: .color(color), style: g.stroke(1.6))
        context.stroke(wave(1.2, 2.6, 0.62), with: .color(color), style: g.stroke(1.6))
    }
}

/// A corner of a box drawn in dots, and its edge: square or rounded.
private func edgesGlyph(_ context: inout GraphicsContext, _ size: CGSize, _ round: Bool, _ color: Color) {
    let g = Grid24(size: size)
    context.stroke(
        Path(CGRect(origin: g.at(5, 5), size: CGSize(width: g.u(14), height: g.u(14)))),
        with: .color(color),
        style: StrokeStyle(lineWidth: g.u(1.2), lineCap: .round, dash: [0.01, g.u(2.4)])
    )
    var corner = Path()
    corner.move(to: g.at(5, 19))
    if round {
        corner.addLine(to: g.at(5, 10))
        corner.addQuadCurve(to: g.at(10, 5), control: g.at(5, 5))
    } else {
        corner.addLine(to: g.at(5, 5))
    }
    corner.addLine(to: g.at(19, 5))
    context.stroke(corner, with: .color(color), style: g.stroke(2))
}

/// A way of filling, drawn in the background colour it will fill with: solid,
/// or lines of it a shade deeper, so pale washes still show on the tile.
private func fillGlyph(_ context: inout GraphicsContext, _ size: CGSize, _ fill: VectorFillStyle, _ color: Color, background: UInt32) {
    let g = Grid24(size: size)
    let box = Path(roundedRect: CGRect(x: g.u(5), y: g.u(5), width: g.u(14), height: g.u(14)), cornerRadius: g.u(2.5))
    let wash = Color(argb: background)
    let lines = Color(argb: oklabLerp(background, 0xFF00_0000, 0.22))
    switch fill {
    case .solid: context.fill(box, with: .color(wash))
    default:
        context.drawLayer { layer in
            layer.clip(to: box)
            var x: CGFloat = -24
            while x < 24 {
                line(&layer, lines, g.at(x, 24), g.at(x + 24, 0), StrokeStyle(lineWidth: g.u(1.4)))
                if fill == .crossHatch { line(&layer, lines, g.at(x, 0), g.at(x + 24, 24), StrokeStyle(lineWidth: g.u(1.4))) }
                x += 4.2
            }
        }
    }
    context.stroke(box, with: .color(color), style: g.stroke(1.4))
}

/// A short line with the head at its start or its end.
private func headGlyph(_ context: inout GraphicsContext, _ size: CGSize, _ head: LineHead, _ atStart: Bool, _ color: Color) {
    let g = Grid24(size: size)
    let tipX: CGFloat = atStart ? 4.5 : 19.5
    let tailX: CGFloat = atStart ? 19.5 : 4.5
    let back: CGFloat = atStart ? 1 : -1
    let round = StrokeStyle(lineWidth: g.u(1.6), lineCap: .round)
    if head == .none {
        line(&context, color.opacity(0.55), g.at(tipX - back * 1.5, 12), g.at(tailX, 12), round)
        // A small cross where a head would be.
        let c = g.at(tipX - back * 1.5, 12)
        let r = g.u(1.8)
        let cross = StrokeStyle(lineWidth: g.u(1.3), lineCap: .round)
        line(&context, color, CGPoint(x: c.x - r, y: c.y - r), CGPoint(x: c.x + r, y: c.y + r), cross)
        line(&context, color, CGPoint(x: c.x - r, y: c.y + r), CGPoint(x: c.x + r, y: c.y - r), cross)
        return
    }
    line(&context, color, g.at(tipX, 12), g.at(tailX, 12), round)
    switch head {
    case .arrow:
        line(&context, color, g.at(tipX, 12), g.at(tipX + back * 5, 8), round)
        line(&context, color, g.at(tipX, 12), g.at(tipX + back * 5, 16), round)
    case .triangle:
        var triangle = Path()
        triangle.addLines([g.at(tipX, 12), g.at(tipX + back * 6, 8.2), g.at(tipX + back * 6, 15.8)])
        triangle.closeSubpath()
        context.fill(triangle, with: .color(color))
    case .dot:
        let c = g.at(tipX + back * 1.5, 12)
        let r = g.u(2.8)
        context.fill(Path(ellipseIn: CGRect(x: c.x - r, y: c.y - r, width: r * 2, height: r * 2)), with: .color(color))
    case .bar:
        line(&context, color, g.at(tipX, 7.5), g.at(tipX, 16.5), round)
    case .none: break
    }
}

// MARK: - Mixing colours as Compose does

/// Two colours mixed a fraction of the way from the first to the second, in
/// the Oklab space Compose's `lerp` mixes in.
func oklabLerp(_ from: UInt32, _ to: UInt32, _ fraction: Double) -> UInt32 {
    func linear(_ c: Double) -> Double { c <= 0.04045 ? c / 12.92 : pow((c + 0.055) / 1.055, 2.4) }
    func gamma(_ c: Double) -> Double { c <= 0.0031308 ? c * 12.92 : 1.055 * pow(c, 1 / 2.4) - 0.055 }
    func lab(_ argb: UInt32) -> (Double, Double, Double, Double) {
        let r = linear(Double((argb >> 16) & 0xFF) / 255)
        let g = linear(Double((argb >> 8) & 0xFF) / 255)
        let b = linear(Double(argb & 0xFF) / 255)
        let l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        let m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        let s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        return (
            0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
            1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s,
            Double(argb >> 24) / 255
        )
    }
    let a = lab(from)
    let b = lab(to)
    let mix = (
        a.0 + (b.0 - a.0) * fraction, a.1 + (b.1 - a.1) * fraction,
        a.2 + (b.2 - a.2) * fraction, a.3 + (b.3 - a.3) * fraction
    )
    let l = pow(mix.0 + 0.3963377774 * mix.1 + 0.2158037573 * mix.2, 3)
    let m = pow(mix.0 - 0.1055613458 * mix.1 - 0.0638541728 * mix.2, 3)
    let s = pow(mix.0 - 0.0894841775 * mix.1 - 1.2914855480 * mix.2, 3)
    let r = gamma(4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s)
    let g = gamma(-1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s)
    let bl = gamma(-0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s)
    func byte(_ v: Double) -> UInt32 { UInt32((min(max(v, 0), 1) * 255 + 0.5).rounded(.down)) }
    return byte(mix.3) << 24 | byte(r) << 16 | byte(g) << 8 | byte(bl)
}
