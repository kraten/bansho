import BanshoModel
import SwiftUI

// The settings card of the tool in hand, as Android's tray/ToolPanel.kt
// draws it: a picture of the line it will draw, its thickness to a fine
// degree, its colours with the whole palette to swap them from, and whatever
// is particular to the tool.

private let panelMargin: CGFloat = 22
private let previewPaper = Color(argb: 0xFFFF_FFFF)
private let previewDots = Color(argb: 0xFFDA_DCE2)
private let panelColumns = 5

extension Tool {
    /// The finest and widest line each tool may be set to, in page points.
    var sizeRange: ClosedRange<Float> {
        switch self {
        case .highlighter: 4...36
        case .shape: 0.4...8
        case .ballpoint: 0.3...5
        // Letter sizes, in page points: from a footnote to a heading.
        case .text: 8...96
        default: 0.3...6
        }
    }
}

extension View {
    /// Opens the card that holds every setting of `tool`, standing above the
    /// tray with its right edge over this button, while `isPresented` is true.
    func toolSettingsCard(isPresented: Binding<Bool>, tool: Tool, tools: Binding<ToolState>, onClearPage: @escaping () -> Void) -> some View {
        banshoPopup(isPresented: isPresented, place: abovePanelPlacement(gap: 20, margin: panelMargin)) {
            ToolPanel(tool: tool, tools: tools, onClearPage: onClearPage)
        }
    }
}

/// Stands the panel above the tray, its right edge over the button that
/// opened it, inside the window. Android's `AbovePanelAnchor`, line for line.
func abovePanelPlacement(gap: CGFloat, margin: CGFloat) -> PopupPlacement {
    { anchor, window, content in
        let wanted = anchor.maxX - content.width + margin + (anchor.width * 0.5).rounded()
        let low = -margin + 12
        let x = min(max(wanted, low), max(low, window.width - content.width + margin - 12))
        let y = anchor.minY - gap - content.height + margin
        return CGPoint(x: x, y: max(0, y))
    }
}

/// Everything that can be set about one tool, on a card 332 wide that opens
/// above the tray and scrolls when it is taller than the room above the tray.
struct ToolPanel: View {
    let tool: Tool
    @Binding var tools: ToolState
    let onClearPage: () -> Void
    @Environment(\.dismissMenu) private var dismiss

    var body: some View {
        let roomAbove = currentWindowSize().height - 176
        CappedHeight(cap: max(280, roomAbove)) {
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    CardHead(title: tool.label, onClose: dismiss)
                    content
                }
                .padding(.horizontal, 20)
                .padding(.top, 10)
                .padding(.bottom, 20)
            }
            .scrollBounceBehavior(.basedOnSize)
            .defaultScrollAnchor(Snapshot.scene("editor-panel-any-colour") ? .bottom : .top)
        }
        .frame(width: 332)
        .cardSheet()
        .risingCard()
        // The margin is room for the card's shadow.
        .padding(panelMargin)
    }

    @ViewBuilder private var content: some View {
        switch tool {
        case .pen, .ballpoint, .highlighter, .shape, .text, .arrow:
            if let preset = tools.preset(tool) {
                ToolPreview { context, size in
                    if tool.drawsVectors {
                        drawVectorSample(&context, size, tool: tool, tools: tools)
                    } else {
                        drawSample(&context, size, tool: tool, tools: tools, preset: preset)
                    }
                }
                if tool == .text {
                    Text(S.textFont).cardText(.label).foregroundStyle(Tone.body)
                    FontButton(font: tools.textFont, width: 640) { id in tools.textFont = id }
                }
                if tool == .shape {
                    Tiles(
                        options: ShapeKind.allCases,
                        picked: tools.shapeKind,
                        label: \.label,
                        glyph: { context, size, kind, color in
                            shapeGlyph(&context, size, kind, color, fill: tools.shapeLook.backgroundOrNil)
                        },
                        tileWidth: 42
                    ) { kind in tools.shapeKind = kind }
                }
                if tool == .arrow {
                    Text(S.panelArrowType).cardText(.label).foregroundStyle(Tone.body)
                    ArrowTypeTiles(picked: tools.arrowType) { type in tools.arrowType = type }
                }
                // Shapes and arrows come in three widths, chosen with the rest of their look.
                if !tool.drawsVectors {
                    Thickness(
                        label: tool == .text ? S.panelTextSize : S.panelThickness,
                        whole: tool == .text,
                        value: preset.size,
                        range: tool.sizeRange
                    ) { size in
                        let now = tools.preset(tool) ?? preset
                        tools = tools.withPreset(tool, now.withSize(at: now.sizeIndex, size))
                    }
                }
                PanelRule()
                Colours(
                    label: tool.drawsVectors ? S.panelStroke : S.panelColour,
                    preset: preset,
                    palette: tool == .highlighter ? Defaults.highlightPalette : Defaults.palette,
                    onPick: { index in
                        var now = tools.preset(tool) ?? preset
                        now.colorIndex = index
                        tools = tools.withPreset(tool, now)
                    },
                    onSwap: swap,
                    // A shape's look comes first; the whole palette waits at the end of its card.
                    withPalette: !tool.drawsVectors
                )
                if tool.drawsVectors {
                    PanelRule()
                    VectorOptions(tool: tool, tools: $tools)
                    PanelRule()
                    SwapPalette(preset: preset, palette: Defaults.palette, onSwap: swap)
                }
            }
        case .eraser:
            ToolPreview { context, size in drawEraserSample(&context, size, tools: tools) }
            HStack(spacing: 0) {
                Text(S.panelSize).cardText(.label).foregroundStyle(Tone.body)
                    .frame(maxWidth: .infinity, alignment: .leading)
                StepSlider(
                    names: (0..<ToolState.eraserRadii.count).map { S.eraserSize($0 + 1) },
                    picked: tools.eraserSizeIndex
                ) { index in tools.eraserSizeIndex = index }
            }
            SwitchRow(label: S.panelEraseWhole, checked: tools.eraserMode == .stroke) { whole in
                tools.eraserMode = whole ? .stroke : .precise
            }
            PanelRule()
            ClearPage {
                onClearPage()
                dismiss()
            }
        case .lasso, .hand:
            EmptyView()
        }
    }

    /// Swaps the colour in use for another from the palette.
    private func swap(_ argb: UInt32) {
        guard let now = tools.preset(tool) else { return }
        tools = tools.withPreset(tool, now.withColor(at: now.colorIndex, argb))
    }
}

/// "Clear this page", in red, a whole row to touch.
private struct ClearPage: View {
    let action: () -> Void

    var body: some View {
        Button(action: action) { EmptyView() }
            .buttonStyle(PressStyle { pressed in
                AnyView(
                    Text(S.panelClearPage)
                        .cardText(.label)
                        .foregroundStyle(Tone.danger)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.vertical, 12)
                        .background(pressed ? Tone.field : .clear, in: RoundedRectangle(cornerRadius: Corners.control))
                        .contentShape(RoundedRectangle(cornerRadius: Corners.control))
                )
            })
    }
}

/// A window onto dotted paper, in which the tool shows what it will do. It
/// is white paper by night too: inks are chosen for paper, and a black line
/// on the dark card would not be seen.
private struct ToolPreview: View {
    let draw: (inout GraphicsContext, CGSize) -> Void

    var body: some View {
        Canvas { context, size in
            let pitch: CGFloat = 22
            let dot: CGFloat = 1.1
            var y = pitch / 2
            while y < size.height {
                var x = pitch / 2
                while x < size.width {
                    context.fill(Path(ellipseIn: CGRect(x: x - dot, y: y - dot, width: dot * 2, height: dot * 2)), with: .color(previewDots))
                    x += pitch
                }
                y += pitch
            }
            draw(&context, size)
        }
        .frame(maxWidth: .infinity)
        .frame(height: 80)
        .background(previewPaper)
        .clipShape(RoundedRectangle(cornerRadius: Corners.control))
        .overlay(RoundedRectangle(cornerRadius: Corners.control).strokeBorder(Tone.line, lineWidth: 1))
        .accessibilityHidden(true)
    }
}

/// How many points one page point is drawn as in a preview: about what it measures on a page at rest.
private let pointInPreview: CGFloat = 1.35

/// What the text tool's card writes to show its size and colour.
private let textSample = "Aa Bb Cc"

@MainActor
private func drawSample(_ context: inout GraphicsContext, _ size: CGSize, tool: Tool, tools: ToolState, preset: InkPreset) {
    let color = Color(argb: preset.color)
    if tool == .text {
        drawTextSample(&context, size, color: color, points: CGFloat(preset.size), font: tools.textFont)
        return
    }
    let weight = CGFloat(preset.size) * pointInPreview
    let left = size.width * 0.2
    let right = size.width * 0.8
    let mid = size.height / 2
    let swing = size.height * 0.26
    var wave = Path()
    wave.move(to: CGPoint(x: left, y: mid + swing * 0.5))
    wave.addCurve(
        to: CGPoint(x: left + (right - left) * 0.62, y: mid + swing * 0.6),
        control1: CGPoint(x: left + (right - left) * 0.3, y: mid - swing * 1.6),
        control2: CGPoint(x: left + (right - left) * 0.5, y: mid - swing * 1.2)
    )
    wave.addCurve(
        to: CGPoint(x: right, y: mid),
        control1: CGPoint(x: left + (right - left) * 0.7, y: mid + swing * 1.5),
        control2: CGPoint(x: left + (right - left) * 0.86, y: mid + swing * 0.9)
    )
    let highlighter = tool == .highlighter
    context.stroke(
        wave,
        with: .color(highlighter ? color.opacity(0.55) : color),
        style: StrokeStyle(lineWidth: weight, lineCap: highlighter ? .butt : .round, lineJoin: .round)
    )
}

/// Words at the size, in the colour and in the font they will be typed, as large as the window allows.
@MainActor
private func drawTextSample(_ context: inout GraphicsContext, _ size: CGSize, color: Color, points: CGFloat, font: String) {
    let face = FontFaces.font(font, size: min(points * pointInPreview, size.height * 0.62))
    let text = context.resolve(Text(textSample).font(Font(face)).foregroundStyle(color))
    let measured = text.measure(in: CGSize(width: CGFloat.greatestFiniteMagnitude, height: .greatestFiniteMagnitude))
    let width = min(measured.width, size.width * 0.9)
    let x = (size.width - width) / 2
    // The baseline where Android puts it: the face's ascent and descent centred on the window's middle.
    let baseline = size.height / 2 + (face.ascender + face.descender) / 2
    context.draw(text, at: CGPoint(x: x, y: baseline - face.ascender), anchor: .topLeading)
}

private func drawEraserSample(_ context: inout GraphicsContext, _ size: CGSize, tools: ToolState) {
    let radius = CGFloat(tools.eraserRadius) * pointInPreview
    let circle = Path(ellipseIn: CGRect(x: size.width / 2 - radius, y: size.height / 2 - radius, width: radius * 2, height: radius * 2))
    context.fill(circle, with: .color(Tone.accentSoft))
    context.stroke(circle, with: .color(Tone.accent), lineWidth: 2)
}

/// Thickness to a fine degree: its figure, and a slider with a step down and a step up at its ends.
private struct Thickness: View {
    let label: String
    var whole: Bool = false
    let value: Float
    let range: ClosedRange<Float>
    let onChange: (Float) -> Void

    var body: some View {
        let step = (range.upperBound - range.lowerBound) / 40
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 0) {
                Text(label).cardText(.label).foregroundStyle(Tone.body)
                    .frame(maxWidth: .infinity, alignment: .leading)
                ValuePill(text: String(format: whole ? "%.0f" : "%.1f", value))
            }
            HStack(spacing: 0) {
                // Android's icon buttons take a 48 square for the touch, about their 44 drawn.
                IconAction(.minus, label: S.panelThinner, enabled: value > range.lowerBound) {
                    onChange(min(max(value - step, range.lowerBound), range.upperBound))
                }
                .frame(width: 48, height: 48)
                PanelSlider(value: value, range: range, label: label, onChange: onChange)
                    .padding(.horizontal, 4)
                IconAction(.plus, label: S.panelThicker, enabled: value < range.upperBound) {
                    onChange(min(max(value + step, range.lowerBound), range.upperBound))
                }
                .frame(width: 48, height: 48)
            }
        }
    }
}

/// The colours a tool keeps at hand, and under them the whole palette: a tap
/// there swaps the colour in use for another.
private struct Colours: View {
    let label: String
    let preset: InkPreset
    let palette: [UInt32]
    let onPick: (Int) -> Void
    let onSwap: (UInt32) -> Void
    var withPalette: Bool = true

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(label).cardText(.label).foregroundStyle(Tone.body)
            VStack(alignment: .leading, spacing: 10) {
                ForEach(0..<(preset.colors.count + panelColumns - 1) / panelColumns, id: \.self) { row in
                    SpaceBetweenRow {
                        ForEach(row * panelColumns..<min(preset.colors.count, row * panelColumns + panelColumns), id: \.self) { index in
                            CardColourDot(
                                color: Color(argb: preset.colors[index]),
                                picked: index == preset.colorIndex,
                                label: S.toolColour(index + 1),
                                dot: 30
                            ) { onPick(index) }
                        }
                    }
                    .frame(maxWidth: .infinity)
                }
            }
            if withPalette { SwapPalette(preset: preset, palette: palette, onSwap: onSwap) }
        }
    }
}

/// The whole palette, a tap on which swaps the colour in use for another.
private struct SwapPalette: View {
    let preset: InkPreset
    let palette: [UInt32]
    let onSwap: (UInt32) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(S.panelSwap).cardText(.value).foregroundStyle(Tone.quiet).padding(.top, 6)
            VStack(alignment: .leading, spacing: 8) {
                ForEach(0..<(palette.count + panelColumns - 1) / panelColumns, id: \.self) { row in
                    SpaceBetweenRow {
                        ForEach(row * panelColumns..<min(palette.count, row * panelColumns + panelColumns), id: \.self) { index in
                            CardColourDot(
                                color: Color(argb: palette[index]),
                                picked: palette[index] == preset.color,
                                label: S.toolPaletteColour(index + 1),
                                dot: 24
                            ) { onSwap(palette[index]) }
                        }
                    }
                    .frame(maxWidth: .infinity)
                }
            }
            AnyColour(current: preset.color, offered: palette.contains(preset.color), dot: 24, onPick: onSwap)
        }
    }
}
