/*
 * The layout, measurements, colours and behaviour of this tray follow the
 * edgeless toolbar of AFFiNE (https://github.com/toeverything/AFFiNE),
 * Copyright (c) 2022-present TOEVERYTHING PTE. LTD. and its affiliates, used
 * under the MIT licence. See THIRD_PARTY_NOTICES.md.
 *
 * Ported from Android's ui/editor/tray/ToolTray.kt with the same numbers.
 */
import BanshoModel
import SwiftUI

/// The tray's own colours, light and dark.
enum TrayColors {
    static let panel = Color.tone(0xFFFB_FBFC, 0xFF28_2725)
    static let border = Color.tone(0xFFE3_E2E4, 0xFF3B_3A37)
    static let icon = Color.tone(0xFF77_757D, 0xFFAB_A7A0)
    static let iconDisabled = Color.tone(0xFFB3_B3B3, 0xFF5E_5C58)
    static let iconPrimary = Color.tone(0xFF14_1414, 0xFFF1_EFEA)
    static let primary = Color.tone(0xFF1E_96EB, 0xFF5D_B2F5)
    static let hover = Color.tone(0x0A00_0000, 0x17FF_FFFF)
    /// The shade that pools in the slot of the tool in hand, at its deepest by the tray's foot.
    static let pool = Color.tone(0x1400_0000, 0x24FF_FFFF)
    /// The shade along the tray's foot, where the tools go down into it.
    static let sink = Color.tone(0x1200_0000, 0x5200_0000)
    static let text = Color.tone(0xFF12_1212, 0xFFF1_EFEA)
    /// Quiet text, clear enough to read as a sentence at this size.
    static let textQuiet = Color.tone(0xFF5F_5E66, 0xFFB0_ACA5)
    static let insideBorder = Color.tone(0xFFE6_E6E6, 0xFF3B_3A37)
    static let dotEdge = Color.tone(0x1A00_0000, 0x40FF_FFFF)
    static let shadow = Color.tone(0x2400_0000, 0x8000_0000)
}

enum TrayMetrics {
    static let height: CGFloat = 64
    static let margin: CGFloat = 16
    static let corner: CGFloat = 16
    static let menuHeight: CGFloat = 40
    static let menuInset: CGFloat = 20
    static let seniorWidth: CGFloat = 96
    /// The slots of the text key, the picture print and the web card, set so
    /// the gaps between drawings along the tray stay even: about ten points.
    static let textSlotWidth: CGFloat = 48
    static let pictureSlotWidth: CGFloat = 61
    static let webSlotWidth: CGFloat = 58
    static let tableSlotWidth: CGFloat = 66
    /// How much larger than AFFiNE's 64-point toolbar the tray and its tools
    /// are drawn: a tablet held in the hand is further from the eye than a
    /// desktop screen, and the drawn tools want the room to read.
    static let scale: CGFloat = 1.125
    /// How far up from the bottom of the canvas the tray reaches when its menu is shut.
    static let reach: CGFloat = height * scale + margin
    /// How far up it reaches with a menu open above it.
    static let reachWithMenu: CGFloat = reach + menuHeight
    /// The tray's own width, in its own units: every slot, the gaps and the ends.
    static let bodyWidth: CGFloat = 12 + (36 * 3 + 49 + 4 * 3) + seniorWidth + textSlotWidth
        + pictureSlotWidth + webSlotWidth + tableSlotWidth + StickerStand.width(.face) + StickerStand.width(.arrow) + 12
    /// AFFiNE's easing for the strip that slides out.
    static let ease = Animation.timingCurve(0.25, 0.1, 0.25, 1, duration: 0.23)
    /// Standing up and sinking down: 300 ms, eased in and out.
    static let stand = Animation.easeInOut(duration: 0.3)
}

enum TrayMenu: Equatable { case none, tool, stickers, arrows, insert, table }

/// The tool tray: a strip floating at the foot of the page that holds every
/// tool, with the options of the one in hand sliding out from behind it.
///
/// The tools stand in the tray with only their working ends showing, and the
/// one in hand stands a little taller. Tapping a tool picks it up and shows
/// what it offers; tapping the one in hand puts it down, and with nothing in
/// hand whatever touches the page moves it. The last ones are not tools to
/// hold but things to add, each with a card of its own.
struct ToolTray: View {
    @Binding var tools: ToolState
    var onSticker: (String, UInt32) -> Void = { _, _ in }
    var onClearPage: () -> Void = {}
    var onPicture: () -> Void = {}
    var onWeb: (String, Bool) -> Void = { _, _ in }
    var onTable: (Int, Int) -> Void = { _, _ in }

    @State private var open: TrayMenu = PanelScenes.trayMenu
    /// What the sticker card was last showing, so that it opens where it was left.
    @State private var panel = PanelScenes.stickerPanel()

    private func pick(_ tool: Tool) {
        if tools.tool != tool {
            tools.tool = tool
            open = .tool
        } else {
            tools.tool = .hand
            open = .none
        }
    }

    var body: some View {
        // What slides out from behind the tray: the options of the tool in hand, or nothing at all.
        let shown: Tool? = open == .tool && tools.tool != .hand ? tools.tool : nil
        let tray = VStack(spacing: 0) {
            menuWindow(shown)
            TrayBody(tools: $tools, open: $open, panel: panel, pick: pick, pickShape: pickShape,
                     onSticker: onSticker, onPicture: onPicture, onWeb: onWeb, onTable: onTable)
        }
        .padding(.horizontal, TrayMetrics.margin)
        .padding(.bottom, TrayMetrics.margin)
        // Centred where the screen is wide enough; it only ever scrolls where the screen is narrower than the tray.
        ViewThatFits(in: .horizontal) {
            tray
            ScrollView(.horizontal, showsIndicators: false) { tray }
        }
        .fixedSize(horizontal: false, vertical: true)
    }

    /// The menu lives in a window just above the tray, so that it is seen to
    /// rise from behind the tray's upper edge.
    private func menuWindow(_ shown: Tool?) -> some View {
        let travel = TrayMetrics.menuHeight + 1 + 10
        return ZStack(alignment: .bottomLeading) {
            Color.clear
            if let target = shown {
                SlideMenu(trailing: target == .lasso ? nil : AnyView(SettingsButton(tool: target, tools: $tools, onClearPage: onClearPage))) {
                    ToolMenu(tool: target, tools: $tools)
                }
                .id(target)
                .transition(.asymmetric(insertion: .offset(y: travel), removal: .offset(y: travel)))
            }
        }
        .padding(.horizontal, TrayMetrics.menuInset)
        .frame(width: TrayMetrics.bodyWidth * TrayMetrics.scale, height: TrayMetrics.menuHeight + 1)
        .clipped()
        .animation(TrayMetrics.ease, value: shown)
    }

    private func pickShape(_ shape: ShapeKind?) {
        if shape == nil || (tools.tool == .shape && tools.shapeKind == shape) {
            // The slot itself, or the shape already in use: as for any other tool.
            pick(.shape)
        } else if let shape {
            // A shape picked straight from the tray is ready to draw with. Picking the tool
            // up shows its options, as for any tool; changing shape leaves them as they are.
            if tools.tool != .shape { open = .tool }
            tools.tool = .shape
            tools.shapeKind = shape
        }
    }
}

// MARK: - The tray itself

private struct TrayBody: View {
    @Binding var tools: ToolState
    @Binding var open: TrayMenu
    let panel: StickerPanelState
    let pick: (Tool) -> Void
    let pickShape: (ShapeKind?) -> Void
    let onSticker: (String, UInt32) -> Void
    let onPicture: () -> Void
    let onWeb: (String, Bool) -> Void
    let onTable: (Int, Int) -> Void

    var body: some View {
        let k = TrayMetrics.scale
        HStack(spacing: 0) {
            HStack(spacing: 4) {
                ForEach([Tool.pen, .ballpoint, .highlighter], id: \.self) { tool in
                    let ink = Color(argb: tools.preset(tool)?.color ?? Defaults.inkBlack)
                    StandingTool(label: tool.label, picked: tools.tool == tool, width: 36, action: { pick(tool) }) {
                        switch tool {
                        case .pen: PencilArt(ink: ink)
                        case .ballpoint: BallpointArt(ink: ink)
                        default: HighlighterArt(ink: ink)
                        }
                    }
                }
                StandingTool(label: Tool.eraser.label, picked: tools.tool == .eraser, width: 49, action: { pick(.eraser) }) {
                    EraserArt()
                }
            }
            ShapesTool(picked: tools.tool == .shape, kind: tools.shapeKind, fill: trayShapeFill(tools.shapeLook), onPick: pickShape)
            StandingTool(label: Tool.text.label, picked: tools.tool == .text, width: TrayMetrics.textSlotWidth, action: { pick(.text) }) {
                // Set a little left of the middle: the slot keeps the gap to the print beyond it.
                TextKeyArt(ink: Color(argb: tools.text.color)).offset(x: -5)
            }
            // A picture is not held but brought in: the print opens the system's picker.
            SlotTool(label: S.trayPicture, picked: false, width: TrayMetrics.pictureSlotWidth, action: {
                open = .none
                onPicture()
            }) { lift in PictureArt(lift: lift) }
            // Links and videos: a link card leaning the other way from the print.
            SlotTool(label: S.trayInsert, picked: open == .insert, width: TrayMetrics.webSlotWidth, action: {
                open = open == .insert ? .none : .insert
            }) { lift in LinkArt(lift: lift) }
                .insertCard(isPresented: menuBinding(.insert)) { url, preview in
                    open = .none
                    onWeb(url, preview)
                }
            // A table: a small ruled card, leaning back the way the print does.
            SlotTool(label: S.trayTable, picked: open == .table, width: TrayMetrics.tableSlotWidth, action: {
                open = open == .table ? .none : .table
            }) { lift in TableArt(lift: lift) }
                .tableCard(isPresented: menuBinding(.table)) { rows, columns in
                    open = .none
                    onTable(rows, columns)
                }
            // The sticker and the arrow, each with a card of its own.
            ForEach([StickerStand.Which.face, .arrow], id: \.self) { which in
                let menu: TrayMenu = which == .face ? .stickers : .arrows
                StickersTool(
                    which: which,
                    open: open == menu,
                    // While arrows are being drawn, the arrow stands raised, as a tool in hand does.
                    holding: which == .arrow && tools.tool == .arrow,
                    arrowTint: panel.arrowTint,
                    action: {
                        // Raised as a tool in hand, the arrow is put down like one.
                        if which == .arrow, tools.tool == .arrow { pick(.arrow) } else { open = open == menu ? .none : menu }
                    }
                )
                .stickerCard(
                    isPresented: menuBinding(menu),
                    group: which == .face ? .stickers : .arrows,
                    state: panel,
                    arrowType: tools.tool == .arrow ? tools.arrowType : nil,
                    onSticker: { key, tint in
                        // The sticker lands selected on the page; the card steps out of its way.
                        open = .none
                        onSticker(key, tint)
                    },
                    onLine: { type in
                        // A line to draw: the arrow tool is picked up, in the colour chosen for arrows.
                        let tint = panel.arrowTint
                        var preset = tools.arrow
                        if tint != 0 {
                            if let index = preset.colors.firstIndex(of: tint) {
                                preset.colorIndex = index
                            } else {
                                preset = preset.withColor(at: preset.colorIndex, tint)
                            }
                        }
                        tools.tool = .arrow
                        tools.arrowType = type
                        tools.arrow = preset
                        open = .tool
                    }
                )
            }
        }
        .padding(.horizontal, 12)
        .frame(width: TrayMetrics.bodyWidth, height: TrayMetrics.height)
        .background(TrayColors.panel)
        .overlay(alignment: .bottom) {
            // A shade along the foot: the tools go down into the tray rather than being cut off at its edge.
            LinearGradient(colors: [.clear, TrayColors.sink], startPoint: .top, endPoint: .bottom)
                .frame(height: 14)
                .allowsHitTesting(false)
        }
        .clipShape(RoundedRectangle(cornerRadius: TrayMetrics.corner))
        // The edge is drawn last so the tools standing in the tray are cut cleanly by it.
        .overlay(RoundedRectangle(cornerRadius: TrayMetrics.corner).strokeBorder(TrayColors.border, lineWidth: 1).allowsHitTesting(false))
        .accessibilityElement(children: .contain)
        .accessibilityLabel(S.toolsLabel)
        // The tray and everything standing in it are drawn a size up; the menus and cards keep the app's own.
        .scaleEffect(k, anchor: .topLeading)
        .frame(width: TrayMetrics.bodyWidth * k, height: TrayMetrics.height * k, alignment: .topLeading)
        .background(alignment: .topLeading) { TrayShadow(corner: TrayMetrics.corner * k) }
        // A touch on the tray is never a stroke on the page beneath it.
        .contentShape(Rectangle())
        .onTapGesture {}
    }

    private func menuBinding(_ menu: TrayMenu) -> Binding<Bool> {
        Binding(get: { open == menu }, set: { shown in
            if shown { open = menu } else if open == menu { open = .none }
        })
    }
}

/// The shadow under the tray: six units down, softened over sixteen, and
/// nothing cast upward, so a menu standing on the tray stays clean.
struct TrayShadow: View {
    let corner: CGFloat
    var body: some View {
        RoundedRectangle(cornerRadius: corner)
            .fill(TrayColors.panel)
            .shadow(color: TrayColors.shadow, radius: 8, x: 0, y: 6)
            .mask(Rectangle().padding(.horizontal, -48).padding(.bottom, -48))
    }
}

/// A pen or the eraser, standing in the tray with its lower end below the
/// edge. At rest it sits eight units down. It stands up when a pen hovers
/// over it or a finger presses it, and stays standing while it is the tool in hand.
struct StandingTool<Art: View>: View {
    let label: String
    let picked: Bool
    let width: CGFloat
    let action: () -> Void
    @ViewBuilder var art: () -> Art
    @State private var hovered = false

    var body: some View {
        Button {
            // Put down, it sinks at once, though the pointer that did it is still over it.
            if picked { hovered = false }
            action()
        } label: { EmptyView() }
            .buttonStyle(PressStyle { pressed in
                AnyView(
                    ZStack(alignment: .bottom) {
                        SlotShade(amount: picked ? 1 : 0)
                        art()
                            .offset(y: picked || pressed || hovered ? 0 : 8)
                            .animation(TrayMetrics.stand, value: picked || pressed || hovered)
                    }
                    .frame(width: width, height: TrayMetrics.height)
                    .contentShape(Rectangle())
                )
            })
            .onHover { hovered = $0 }
            .accessibilityLabel(label)
            .accessibilityAddTraits(picked ? .isSelected : [])
    }
}

/// How far a drawing in a slot rises when a pen is only pointed at it.
private let hoverLift: CGFloat = 0.55

/// A tool that fills a whole slot of the tray with a drawing, which lifts while it is in hand.
struct SlotTool<Art: View>: View {
    let label: String
    let picked: Bool
    var width: CGFloat = TrayMetrics.seniorWidth
    let action: () -> Void
    @ViewBuilder var art: (CGFloat) -> Art
    @State private var hovered = false

    var body: some View {
        Button(action: action) { EmptyView() }
            .buttonStyle(PressStyle { pressed in
                // Pointed at, the drawing stirs; pressed or open, it rises all the way.
                let lift: CGFloat = picked || pressed ? 1 : (hovered ? hoverLift : 0)
                return AnyView(
                    ZStack {
                        SlotShade(amount: picked ? 1 : 0)
                        LiftedArt(lift: lift, art: art)
                    }
                    .frame(width: width, height: TrayMetrics.height)
                    .contentShape(Rectangle())
                )
            })
            .onHover { hovered = $0 }
            .accessibilityLabel(label)
            .accessibilityAddTraits(picked ? .isSelected : [])
    }
}

/// A drawing whose lift eases to where it is asked to be, frame by frame, so
/// art drawn from a lift number moves as smoothly as an offset would.
struct LiftedArt<Art: View>: View, @MainActor Animatable {
    var lift: CGFloat
    let art: (CGFloat) -> Art
    var animatableData: CGFloat {
        get { lift }
        set { lift = newValue }
    }

    var body: some View { art(lift) }
}

extension LiftedArt {
    init(lift: CGFloat, art: @escaping (CGFloat) -> Art, animated: Bool = true) {
        self.lift = lift
        self.art = art
    }
}

/// The shade that pools in a slot while its tool is in hand: deepest at the
/// tray's foot and fading out on the way up, its upper corners rounded, so
/// the slot reads as lit from above rather than boxed in.
struct SlotShade: View {
    let amount: CGFloat

    var body: some View {
        GeometryReader { box in
            UnevenRoundedRectangle(topLeadingRadius: 12, topTrailingRadius: 12)
                .fill(LinearGradient(
                    colors: [TrayColors.pool.opacity(0), TrayColors.pool],
                    startPoint: .top,
                    endPoint: .bottom
                ))
                .frame(width: box.size.width, height: box.size.height)
                .opacity(amount)
        }
        .animation(.linear(duration: 0.2), value: amount)
        .allowsHitTesting(false)
    }
}

/// The shapes tool: three shapes standing in one slot. Each is a way to pick
/// the tool up with that shape already chosen, with no menu to open first. A
/// shape rises when a pen is pointed at it or a finger is on it, and the one
/// in use stays raised, in front of the others.
private struct ShapesTool: View {
    let picked: Bool
    let kind: ShapeKind
    let fill: Color
    /// Called with the shape that was touched, or nil for the slot between the shapes.
    let onPick: (ShapeKind?) -> Void
    @State private var hovered = -1
    @State private var pressed = -1
    /// True once the shape in hand is put down by the pointer over it: it sinks at once, and stirs again at the next visit.
    @State private var putDown = false

    private static let trayShapes: [ShapeKind] = [.rectangle, .ellipse, .triangle]

    var body: some View {
        let inUse = picked ? (Self.trayShapes.firstIndex(of: kind) ?? -1) : -1
        let front = pressed >= 0 ? pressed : (hovered >= 0 ? hovered : inUse)
        let lifts: [CGFloat] = (0..<3).map { $0 == hovered || $0 == pressed || $0 == inUse ? 1 : 0 }
        GeometryReader { box in
            ZStack {
                SlotShade(amount: picked ? 1 : 0)
                ShapeLifts(square: lifts[0], circle: lifts[1], triangle: lifts[2], front: front, fill: fill)
                    .animation(TrayMetrics.stand, value: lifts)
            }
            .contentShape(Rectangle())
            .onContinuousHover { phase in
                switch phase {
                case .active(let point): if !putDown { hovered = shapeAt(point, box.size, lifts: lifts, front: front) }
                case .ended:
                    hovered = -1
                    putDown = false
                }
            }
            .gesture(SpotTap(
                onDown: { pressed = shapeAt($0, box.size, lifts: lifts, front: front) },
                onTap: { point in
                    let shape = shapeAt(point, box.size, lifts: lifts, front: front)
                    putDown = hovered >= 0 && picked && (shape < 0 || shape == inUse)
                    if putDown { hovered = -1 }
                    onPick(Self.trayShapes.indices.contains(shape) ? Self.trayShapes[shape] : nil)
                },
                onOver: { pressed = -1 }
            ))
        }
        .frame(width: TrayMetrics.seniorWidth, height: TrayMetrics.height)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(S.toolShape)
        .accessibilityAddTraits(picked ? .isSelected : [])
        .accessibilityAction { onPick(nil) }
    }

    /// Which shape lies under a point of the slot, as it stands at this moment.
    private func shapeAt(_ point: CGPoint, _ size: CGSize, lifts: [CGFloat], front: Int) -> Int {
        ShapeStand.shapeAt(
            x: point.x - size.width / 2,
            y: point.y - size.height / 2,
            lifts: lifts,
            front: front
        )
    }
}

/// A tap that tells where it is, from the moment it comes down. A touch that
/// moves on is let go of, so the tray scrolls under it as it does under any
/// other tool; a SwiftUI drag from its first point would keep it from the tray.
private struct SpotTap: UIGestureRecognizerRepresentable {
    let onDown: (CGPoint) -> Void
    let onTap: (CGPoint) -> Void
    /// The touch is over, whatever came of it.
    let onOver: () -> Void

    final class Coordinator {
        let converter: CoordinateSpaceConverter
        init(_ converter: CoordinateSpaceConverter) { self.converter = converter }
    }

    final class Recognizer: UIGestureRecognizer {
        var onDown: () -> Void = {}
        var onOver: () -> Void = {}
        private var start: CGPoint = .zero

        override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
            guard numberOfTouches == 1 else {
                state = .failed
                return
            }
            start = location(in: nil)
            onDown()
        }

        override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent) {
            let now = location(in: nil)
            // As far as a scroll view lets a finger wander before it scrolls.
            if hypot(now.x - start.x, now.y - start.y) > 10 { state = .failed }
        }

        override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) { state = .recognized }
        override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) { state = .failed }

        override func reset() {
            super.reset()
            onOver()
        }
    }

    func makeCoordinator(converter: CoordinateSpaceConverter) -> Coordinator { Coordinator(converter) }

    func makeUIGestureRecognizer(context: Context) -> Recognizer {
        let recognizer = Recognizer()
        listen(recognizer, context)
        return recognizer
    }

    func updateUIGestureRecognizer(_ recognizer: Recognizer, context: Context) { listen(recognizer, context) }

    private func listen(_ recognizer: Recognizer, _ context: Context) {
        let converter = context.coordinator.converter
        recognizer.onDown = { onDown(converter.localLocation) }
        recognizer.onOver = onOver
    }

    func handleUIGestureRecognizerAction(_ recognizer: Recognizer, context: Context) {
        onTap(context.converter.localLocation)
    }
}

/// The three shapes, their lifts eased frame by frame.
private struct ShapeLifts: View, @MainActor Animatable {
    var square: CGFloat
    var circle: CGFloat
    var triangle: CGFloat
    let front: Int
    let fill: Color

    var animatableData: AnimatablePair<CGFloat, AnimatablePair<CGFloat, CGFloat>> {
        get { AnimatablePair(square, AnimatablePair(circle, triangle)) }
        set {
            square = newValue.first
            circle = newValue.second.first
            triangle = newValue.second.second
        }
    }

    var body: some View {
        ShapesArt(square: square, circle: circle, triangle: triangle, front: front, fill: fill)
    }
}

/// The background new shapes are filled with in the tray: the shape look's
/// fill when it has one, else AFFiNE's yellow.
func trayShapeFill(_ look: VectorStyle) -> Color {
    trayShapeFill(background: look.hasFill ? look.fillColor : 0)
}

// MARK: - The menu that slides out

/// A strip of options standing on the tray's upper edge. If its contents are
/// wider than the tray allows they scroll, and a round button at either end
/// says so and moves them on. Whatever is given as `trailing` stays at the far
/// end and never scrolls away.
private struct SlideMenu<Content: View>: View {
    let trailing: AnyView?
    @ViewBuilder var content: () -> Content
    @State private var offset: CGFloat = 0
    @State private var contentWidth: CGFloat = 0
    @State private var viewport: CGFloat = 0

    var body: some View {
        HStack(spacing: 0) {
            ScrollViewReader { _ in
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 0, content: content)
                        .padding(.trailing, 10)
                        .frame(maxHeight: .infinity)
                        .onGeometryChange(for: CGFloat.self, of: { $0.size.width }) { contentWidth = $0 }
                }
                .scrollBounceBehavior(.basedOnSize, axes: .horizontal)
                .onScrollGeometryChange(for: CGFloat.self, of: { $0.contentOffset.x }) { _, new in offset = new }
                .onGeometryChange(for: CGFloat.self, of: { $0.size.width }) { viewport = $0 }
                .overlay(alignment: .leading) {
                    if offset > 1 { SlideButton(forward: false).offset(x: -12).allowsHitTesting(false) }
                }
                .overlay(alignment: .trailing) {
                    if offset + viewport < contentWidth - 1 { SlideButton(forward: true).offset(x: 4).allowsHitTesting(false) }
                }
            }
            .fixedSize(horizontal: contentWidth <= viewport || viewport == 0, vertical: false)
            if let trailing {
                HStack(spacing: 0) {
                    Rectangle().fill(TrayColors.border).frame(width: 1, height: 24).padding(.trailing, 8)
                    trailing
                }
                .padding(.trailing, 8)
            }
        }
        .padding(.leading, 10)
        .frame(height: TrayMetrics.menuHeight + 1)
        .background(MenuPlate())
        .background(alignment: .top) {
            MenuPlateShape().fill(TrayColors.panel)
                .shadow(color: TrayColors.shadow, radius: 8, x: 0, y: 6)
                .mask(Rectangle().padding(.horizontal, -48).padding(.bottom, -48))
        }
        .contentShape(Rectangle())
        .onTapGesture {}
    }
}

/// The menu's plate: rounded above, open below where it meets the tray.
private struct MenuPlateShape: Shape {
    func path(in rect: CGRect) -> Path {
        let radius: CGFloat = 8
        var path = Path()
        path.move(to: CGPoint(x: 0, y: rect.height))
        path.addLine(to: CGPoint(x: 0, y: radius))
        path.addArc(center: CGPoint(x: radius, y: radius), radius: radius, startAngle: .degrees(180), endAngle: .degrees(270), clockwise: false)
        path.addLine(to: CGPoint(x: rect.width - radius, y: 0))
        path.addArc(center: CGPoint(x: rect.width - radius, y: radius), radius: radius, startAngle: .degrees(270), endAngle: .degrees(360), clockwise: false)
        path.addLine(to: CGPoint(x: rect.width, y: rect.height))
        path.closeSubpath()
        return path
    }
}

private struct MenuPlate: View {
    var body: some View {
        Canvas { context, size in
            let radius: CGFloat = 8
            context.fill(MenuPlateShape().path(in: CGRect(origin: .zero, size: size)), with: .color(TrayColors.panel))
            let half: CGFloat = 0.5
            var edge = Path()
            edge.move(to: CGPoint(x: half, y: size.height))
            edge.addLine(to: CGPoint(x: half, y: radius))
            edge.addArc(center: CGPoint(x: radius, y: radius), radius: radius - half, startAngle: .degrees(180), endAngle: .degrees(270), clockwise: false)
            edge.addLine(to: CGPoint(x: size.width - radius, y: half))
            edge.addArc(center: CGPoint(x: size.width - radius, y: radius), radius: radius - half, startAngle: .degrees(270), endAngle: .degrees(360), clockwise: false)
            edge.addLine(to: CGPoint(x: size.width - half, y: size.height))
            context.stroke(edge, with: .color(TrayColors.border), lineWidth: 1)
        }
    }
}

/// The round button at an end of a strip that scrolls: a chevron on a small white disc.
private struct SlideButton: View {
    let forward: Bool
    var body: some View {
        Canvas { context, size in
            let center = CGPoint(x: size.width / 2, y: size.height / 2)
            let disc = CGRect(x: center.x - 10, y: center.y - 10, width: 20, height: 20)
            context.fill(Path(ellipseIn: disc), with: .color(TrayColors.panel))
            context.stroke(Path(ellipseIn: disc.insetBy(dx: 0.5, dy: 0.5)), with: .color(TrayColors.border), lineWidth: 1)
            let reach: CGFloat = 3
            let turn: CGFloat = forward ? 1 : -1
            var chevron = Path()
            chevron.move(to: CGPoint(x: center.x - reach / 2 * turn, y: center.y - reach))
            chevron.addLine(to: CGPoint(x: center.x + reach / 2 * turn, y: center.y))
            chevron.addLine(to: CGPoint(x: center.x - reach / 2 * turn, y: center.y + reach))
            context.stroke(chevron, with: .color(TrayColors.icon), style: StrokeStyle(lineWidth: 1.5, lineCap: .round, lineJoin: .round))
        }
        .frame(width: 32, height: 32)
        .accessibilityLabel(forward ? S.trayScrollOn : S.trayScrollBack)
    }
}

private struct MenuDivider: View {
    var body: some View {
        Rectangle().fill(TrayColors.border).frame(width: 1, height: 24).padding(.horizontal, 9)
    }
}

/// The options of one tool that are used most. The rest are on its settings card.
private struct ToolMenu: View {
    let tool: Tool
    @Binding var tools: ToolState

    var body: some View {
        switch tool {
        case .pen, .ballpoint, .highlighter, .shape, .text, .arrow:
            if let preset = tools.preset(tool) {
                if tool == .shape {
                    ShapeKinds(picked: tools.shapeKind, fill: tools.shapeLook.backgroundOrNil) { tools.shapeKind = $0 }
                    MenuDivider()
                }
                if tool == .arrow {
                    HStack(spacing: 14) {
                        ForEach(LineType.allCases, id: \.self) { type in
                            let chosen = type == tools.arrowType
                            MenuGlyph(label: type.label, picked: chosen, action: { tools.arrowType = type }) { context, size in
                                arrowTypeGlyph(&context, size, type, chosen ? TrayColors.iconPrimary : TrayColors.icon)
                            }
                        }
                    }
                    MenuDivider()
                }
                if tool == .text {
                    FontButton(font: tools.textFont, quiet: true, width: 150) { id in tools.textFont = id }
                    MenuDivider()
                }
                StepSlider(
                    names: (0..<preset.sizes.count).map { tool == .text ? S.textSize($0 + 1) : S.toolWidth($0 + 1) },
                    picked: preset.sizeIndex
                ) { index in
                    var changed = preset
                    changed.sizeIndex = index
                    tools = tools.withPreset(tool, changed)
                }
                MenuDivider()
                ColourRow(
                    preset: preset,
                    palette: tool == .highlighter ? Defaults.highlightPalette : Defaults.palette,
                    onPick: { index in
                        var changed = tools.preset(tool) ?? preset
                        changed.colorIndex = index
                        tools = tools.withPreset(tool, changed)
                    },
                    onEdit: { index, argb in
                        let current = tools.preset(tool) ?? preset
                        tools = tools.withPreset(tool, current.withColor(at: index, argb))
                    }
                )
            }
        case .eraser:
            HStack(spacing: 4) {
                MenuChoice(text: S.eraserWhole, picked: tools.eraserMode == .stroke) { tools.eraserMode = .stroke }
                MenuChoice(text: S.eraserPrecise, picked: tools.eraserMode == .precise) { tools.eraserMode = .precise }
            }
            MenuDivider()
            StepSlider(names: (0..<ToolState.eraserRadii.count).map { S.eraserSize($0 + 1) }, picked: tools.eraserSizeIndex) {
                tools.eraserSizeIndex = $0
            }
        case .lasso:
            Text(S.lassoHint)
                .font(.system(size: 13))
                .foregroundStyle(TrayColors.textQuiet)
                .lineLimit(1)
                .padding(.horizontal, 2)
        case .hand:
            EmptyView()
        }
    }
}

/// Opens the card that holds every setting of the tool in hand.
private struct SettingsButton: View {
    let tool: Tool
    @Binding var tools: ToolState
    let onClearPage: () -> Void
    @State private var open = Snapshot.scene("editor-panel")

    var body: some View {
        IconView(.tune, size: 20, color: open ? TrayColors.iconPrimary : TrayColors.icon)
            .frame(width: 28, height: 28)
            .background(open ? TrayColors.hover : .clear, in: RoundedRectangle(cornerRadius: 4))
            .contentShape(Rectangle())
            .onTapGesture { open.toggle() }
            .accessibilityElement()
            .accessibilityLabel(S.trayToolSettings)
            .accessibilityAddTraits(.isButton)
            .toolSettingsCard(isPresented: $open, tool: tool, tools: $tools, onClearPage: onClearPage)
    }
}

/// A worded choice in a menu. The one in force sits on a patch of tone.
private struct MenuChoice: View {
    let text: String
    let picked: Bool
    let action: () -> Void

    var body: some View {
        Text(text)
            .font(.system(size: 13, weight: picked ? .medium : .regular))
            .foregroundStyle(picked ? TrayColors.text : TrayColors.textQuiet)
            .lineLimit(1)
            .padding(.horizontal, 8)
            .frame(height: 28)
            .background(picked ? TrayColors.hover : .clear, in: RoundedRectangle(cornerRadius: 4))
            .contentShape(Rectangle())
            .onTapGesture(perform: action)
            .accessibilityAddTraits(picked ? [.isButton, .isSelected] : .isButton)
    }
}

/// A stepped slider: a row of points on a hairline with a knob on the one
/// chosen. A tap on a point picks it; the knob can also be dragged along.
struct StepSlider: View {
    let names: [String]
    let picked: Int
    let onPick: (Int) -> Void

    private let step: CGFloat = 16

    var body: some View {
        let count = names.count
        KnobTrack(count: count, picked: picked, knob: CGFloat(picked), step: step)
            .animation(.linear(duration: 0.12), value: picked)
            .frame(width: step * CGFloat(count), height: TrayMetrics.menuHeight)
            .contentShape(Rectangle())
            .gesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { value in
                        let index = min(max(Int(value.location.x / step), 0), count - 1)
                        if index != picked { onPick(index) }
                    }
            )
            .accessibilityElement()
            .accessibilityValue(names.indices.contains(picked) ? names[picked] : "")
            .accessibilityAdjustableAction { direction in
                switch direction {
                case .increment: if picked < count - 1 { onPick(picked + 1) }
                case .decrement: if picked > 0 { onPick(picked - 1) }
                @unknown default: break
                }
            }
    }
}

private struct KnobTrack: View, @MainActor Animatable {
    let count: Int
    let picked: Int
    var knob: CGFloat
    let step: CGFloat
    var animatableData: CGFloat {
        get { knob }
        set { knob = newValue }
    }

    var body: some View {
        Canvas { context, size in
            let y = size.height / 2
            let knobX = step / 2 + knob * step
            var track = Path()
            track.move(to: CGPoint(x: step / 2, y: y))
            track.addLine(to: CGPoint(x: size.width - step / 2, y: y))
            context.stroke(track, with: .color(TrayColors.insideBorder), lineWidth: 1)
            var reached = Path()
            reached.move(to: CGPoint(x: step / 2, y: y))
            reached.addLine(to: CGPoint(x: knobX, y: y))
            context.stroke(reached, with: .color(TrayColors.iconPrimary), lineWidth: 1)
            for index in 0..<count {
                let x = step / 2 + CGFloat(index) * step
                context.fill(Path(ellipseIn: CGRect(x: x - 4, y: y - 4, width: 8, height: 8)),
                             with: .color(index <= picked ? TrayColors.iconPrimary : TrayColors.insideBorder))
            }
            context.fill(Path(ellipseIn: CGRect(x: knobX - 7, y: y - 7, width: 14, height: 14)), with: .color(TrayColors.iconPrimary))
        }
    }
}

/// The colours a tool keeps at hand. Tapping the one in use opens the wider
/// palette, and a pick from that replaces the colour in this place.
private struct ColourRow: View {
    let preset: InkPreset
    let palette: [UInt32]
    let onPick: (Int) -> Void
    let onEdit: (Int, UInt32) -> Void
    @State private var editing = Snapshot.scene("editor-palette") ? 1 : -1

    var body: some View {
        // Ten apart keeps all of them in view beside the settings button.
        HStack(spacing: 10) {
            ForEach(Array(preset.colors.enumerated()), id: \.offset) { index, argb in
                let chosen = index == preset.colorIndex
                ColourDot(color: Color(argb: argb), picked: chosen, label: S.toolColour(index + 1)) {
                    if chosen { editing = index } else { onPick(index) }
                }
                .banshoPopup(
                    isPresented: Binding(get: { editing == index }, set: { if !$0, editing == index { editing = -1 } }),
                    place: abovePlacement(gap: 14, margin: 20)
                ) {
                    PalettePopup(colors: palette, current: argb) { picked in
                        onEdit(index, picked)
                        editing = -1
                    }
                }
            }
        }
        .padding(.horizontal, 2)
    }
}

/// A colour to pick: a dot with a hair of edge, ringed in blue when it is the one in use.
struct ColourDot: View {
    let color: Color
    let picked: Bool
    let label: String
    var dot: CGFloat = 16
    let action: () -> Void

    var body: some View {
        Canvas { context, size in
            let center = CGPoint(x: size.width / 2, y: size.height / 2)
            let radius = dot / 2
            context.fill(Path(ellipseIn: CGRect(x: center.x - radius, y: center.y - radius, width: dot, height: dot)), with: .color(color))
            let hair: CGFloat = 0.5
            let edge = radius - hair / 2
            context.stroke(Path(ellipseIn: CGRect(x: center.x - edge, y: center.y - edge, width: edge * 2, height: edge * 2)),
                           with: .color(TrayColors.dotEdge), lineWidth: hair)
            if picked {
                let ring: CGFloat = 1.5
                let reach = radius + 5.5 - ring / 2
                context.stroke(Path(ellipseIn: CGRect(x: center.x - reach, y: center.y - reach, width: reach * 2, height: reach * 2)),
                               with: .color(TrayColors.primary), lineWidth: ring)
            }
        }
        // The ring reaches 5.5 past the dot: the drawing gets the room, the layout keeps Android's dot + 4.
        .frame(width: dot + 16, height: dot + 16)
        .padding(-6)
        .contentShape(Rectangle())
        .onTapGesture(perform: action)
        .accessibilityLabel(label)
        .accessibilityAddTraits(picked ? [.isButton, .isSelected] : .isButton)
    }
}

/// Centres a popup above what it belongs to, kept inside the window.
/// `margin` is the room around a card for its shadow, which the card pads itself with.
func abovePlacement(gap: CGFloat, margin: CGFloat) -> PopupPlacement {
    { anchor, window, size in
        let centred = anchor.midX - size.width / 2
        let x = min(max(centred, -margin), max(-margin, window.width - size.width + margin))
        let y = anchor.minY - gap - size.height + margin
        return CGPoint(x: x, y: max(0, y))
    }
}

private let paletteColumns = 5

/// The wider palette, in a small light panel that opens above the colour it will replace.
struct PalettePopup: View {
    let colors: [UInt32]
    let current: UInt32
    let onChoose: (UInt32) -> Void

    var body: some View {
        // The margin is room for the panel's shadow.
        VStack(alignment: .leading, spacing: 10) {
            Text(S.toolColourChoose).font(.system(size: 12)).foregroundStyle(TrayColors.textQuiet)
            ForEach(0..<(colors.count + paletteColumns - 1) / paletteColumns, id: \.self) { row in
                HStack(spacing: 10) {
                    ForEach(row * paletteColumns..<min(colors.count, row * paletteColumns + paletteColumns), id: \.self) { index in
                        ColourDot(color: Color(argb: colors[index]), picked: colors[index] == current,
                                  label: S.toolPaletteColour(index + 1), dot: 22) { onChoose(colors[index]) }
                    }
                }
            }
            AnyColour(current: current, offered: colors.contains(current), dot: 22, onPick: onChoose)
        }
        .fixedSize()
        .padding(12)
        .background(
            RoundedRectangle(cornerRadius: 8).fill(TrayColors.panel)
                .shadow(color: TrayColors.shadow, radius: 8, x: 0, y: 6)
        )
        .overlay(RoundedRectangle(cornerRadius: 8).strokeBorder(TrayColors.border, lineWidth: 1))
        .padding(20)
    }
}

// MARK: - Shapes

/// A small icon in a menu that can be picked: it sits on a patch of tone when it is.
struct MenuGlyph: View {
    let label: String
    let picked: Bool
    let action: () -> Void
    let draw: (inout GraphicsContext, CGSize) -> Void

    var body: some View {
        Canvas { context, size in draw(&context, size) }
            .frame(width: 20, height: 20)
            .frame(width: 24, height: 24)
            .background(picked ? TrayColors.hover : .clear, in: RoundedRectangle(cornerRadius: 4))
            .contentShape(Rectangle().inset(by: -6))
            .onTapGesture(perform: action)
            .accessibilityLabel(label)
            .accessibilityAddTraits(picked ? [.isButton, .isSelected] : .isButton)
    }
}

private struct ShapeKinds: View {
    let picked: ShapeKind
    let fill: Color?
    let onPick: (ShapeKind) -> Void

    var body: some View {
        HStack(spacing: 14) {
            ForEach(ShapeKind.allCases, id: \.self) { kind in
                let chosen = kind == picked
                MenuGlyph(label: kind.label, picked: chosen, action: { onPick(kind) }) { context, size in
                    shapeGlyph(&context, size, kind, chosen ? TrayColors.iconPrimary : TrayColors.icon, fill: fill)
                }
            }
        }
    }
}

extension VectorStyle {
    /// The background new or chosen shapes are filled with, or nil for none.
    var backgroundOrNil: Color? { hasFill ? Color(argb: fillColor | 0xFF00_0000) : nil }
}

/// Each shape as a line drawing on a 20 unit square. With a fill, the closed
/// shapes are filled with it, as the shapes they stand for will be.
func shapeGlyph(_ context: inout GraphicsContext, _ size: CGSize, _ kind: ShapeKind, _ color: Color, fill: Color? = nil) {
    let unit = size.width / 20
    let weight = 1.5 * unit
    let stroke = StrokeStyle(lineWidth: weight, lineCap: .round, lineJoin: .round)
    func at(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: x * unit, y: y * unit) }
    func polygon(_ points: [CGPoint]) -> Path {
        var path = Path()
        path.addLines(points)
        path.closeSubpath()
        return path
    }
    let rectangle = Path(roundedRect: CGRect(origin: at(2.75, 4.75), size: CGSize(width: 14.5 * unit, height: 10.5 * unit)), cornerRadius: 1.5 * unit)
    let ellipse = Path(ellipseIn: CGRect(origin: at(2.5, 4.25), size: CGSize(width: 15 * unit, height: 11.5 * unit)))
    let triangle = polygon([at(10, 3.5), at(17.25, 16), at(2.75, 16)])
    let diamond = polygon([at(10, 2.75), at(17.25, 10), at(10, 17.25), at(2.75, 10)])
    if let fill {
        switch kind {
        case .rectangle: context.fill(rectangle, with: .color(fill))
        case .ellipse: context.fill(ellipse, with: .color(fill))
        case .triangle: context.fill(triangle, with: .color(fill))
        case .diamond: context.fill(diamond, with: .color(fill))
        case .line, .arrow: break
        }
    }
    switch kind {
    case .line:
        var path = Path()
        path.move(to: at(3.5, 16.5))
        path.addLine(to: at(16.5, 3.5))
        context.stroke(path, with: .color(color), style: stroke)
    case .arrow:
        var path = Path()
        path.move(to: at(3.5, 16.5))
        path.addLine(to: at(16, 4))
        context.stroke(path, with: .color(color), style: stroke)
        var head = Path()
        head.addLines([at(9.5, 3.75), at(16.25, 3.75), at(16.25, 10.5)])
        context.stroke(head, with: .color(color), style: stroke)
    case .rectangle: context.stroke(rectangle, with: .color(color), style: stroke)
    case .ellipse: context.stroke(ellipse, with: .color(color), style: stroke)
    case .triangle: context.stroke(triangle, with: .color(color), style: stroke)
    case .diamond: context.stroke(diamond, with: .color(color), style: stroke)
    }
}

/// Each way a line runs, on a 24 unit square, with an open arrowhead at its end.
func arrowTypeGlyph(_ context: inout GraphicsContext, _ size: CGSize, _ type: LineType, _ color: Color) {
    let unit = size.width / 24
    func at(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: x * unit, y: y * unit) }
    let stroke = StrokeStyle(lineWidth: 1.7 * unit, lineCap: .round, lineJoin: .round)
    func head(_ tip: CGPoint, _ degrees: Double) {
        let length = 4.6 * unit
        for side in [-1.0, 1.0] {
            let angle = (degrees + 180 + side * 38) * .pi / 180
            var line = Path()
            line.move(to: tip)
            line.addLine(to: CGPoint(x: tip.x + length * cos(angle), y: tip.y + length * sin(angle)))
            context.stroke(line, with: .color(color), style: stroke)
        }
    }
    var path = Path()
    switch type {
    case .straight:
        path.move(to: at(5.5, 18.5))
        path.addLine(to: at(18, 6))
        context.stroke(path, with: .color(color), style: stroke)
        head(at(18, 6), -45)
    case .curved:
        path.move(to: at(5.5, 19))
        path.addCurve(to: at(18.5, 7), control1: at(6, 11), control2: at(11, 7))
        context.stroke(path, with: .color(color), style: stroke)
        head(at(18.5, 7), 0)
    case .elbow:
        path.addLines([at(5, 18.5), at(11.5, 18.5), at(11.5, 7), at(18.5, 7)])
        context.stroke(path, with: .color(color), style: stroke)
        head(at(18.5, 7), 0)
    }
}

extension ShapeKind {
    var label: String {
        switch self {
        case .line: S.shapeLine
        case .arrow: S.shapeArrow
        case .rectangle: S.shapeRectangle
        case .ellipse: S.shapeEllipse
        case .triangle: S.shapeTriangle
        case .diamond: S.shapeDiamond
        }
    }
}

extension LineType {
    var label: String {
        switch self {
        case .straight: S.arrowStraight
        case .curved: S.arrowCurved
        case .elbow: S.arrowElbow
        }
    }
}
