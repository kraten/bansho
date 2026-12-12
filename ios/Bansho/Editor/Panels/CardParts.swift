import SwiftUI
import UIKit

// What the cards that open over the tray, from the bar at the top and from
// the selection bar are made of, as Android's tray/TemplatePanel.kt,
// tray/ToolPanel.kt and tray/VectorOptions.kt make them: the same white sheet
// with its head, its labels, its tiles, its sliders and switches, so that
// everything that opens over the page reads as one family.

// MARK: - Type

/// The sizes of words on the cards, each a font size and the height of its
/// line, as Android's `TextStyle`s give them.
enum CardText {
    /// A card's name in its head: 17 over 22, semibold.
    case title
    /// What a row or a section is for: 15 over 20, medium.
    case label
    /// A note under or beside a choice: 13 over 17.
    case note
    /// A figure in a pill, and small names: 13 over 17, medium.
    case value
    /// The name under a tile: 12 over 16, medium.
    case tile

    var size: CGFloat {
        switch self {
        case .title: 17
        case .label: 15
        case .note, .value: 13
        case .tile: 12
        }
    }

    var line: CGFloat {
        switch self {
        case .title: 22
        case .label: 20
        case .note, .value: 17
        case .tile: 16
        }
    }

    var weight: Font.Weight {
        switch self {
        case .title: .semibold
        case .label, .value, .tile: .medium
        case .note: .regular
        }
    }
}

extension Font.Weight {
    var ui: UIFont.Weight {
        switch self {
        case .ultraLight: .ultraLight
        case .thin: .thin
        case .light: .light
        case .medium: .medium
        case .semibold: .semibold
        case .bold: .bold
        case .heavy: .heavy
        case .black: .black
        default: .regular
        }
    }
}

extension View {
    /// Sets words in one of the cards' sizes, each line as tall as Android's.
    func cardText(_ style: CardText) -> some View {
        modifier(LineHeight(size: style.size, weight: style.weight, line: style.line))
    }

    /// Words at a size, their lines set Android's line height apart.
    func lineHeight(size: CGFloat, weight: Font.Weight = .regular, line: CGFloat) -> some View {
        modifier(LineHeight(size: size, weight: weight, line: line))
    }
}

private struct LineHeight: ViewModifier {
    let size: CGFloat
    let weight: Font.Weight
    let line: CGFloat

    func body(content: Content) -> some View {
        // Compose trims the room a line height adds above the first line and below the last, so a
        // single line stands as tall as its face; only the lines of a longer text are set apart by it.
        let natural = UIFont.systemFont(ofSize: size, weight: weight.ui).lineHeight
        content
            .font(.system(size: size, weight: weight))
            .lineSpacing(max(0, line - natural))
    }
}

// MARK: - The sheet

/// Room round a card for its shadow, which the card pads itself with.
let cardShadowRoom: CGFloat = 22

/// The room the app is drawn in: the window less what its safe area keeps
/// clear, which is the room the popups are laid out in. The cards size
/// themselves to it as Android's do from `LocalWindowInfo`.
@MainActor
func currentWindowSize() -> CGSize {
    let windows = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap(\.windows)
    guard let window = windows.first(where: \.isKeyWindow) ?? windows.first else { return CGSize(width: 1280, height: 800) }
    let insets = window.safeAreaInsets
    return CGSize(width: window.bounds.width - insets.left - insets.right, height: window.bounds.height - insets.top - insets.bottom)
}

extension View {
    /// The white sheet of a card: 28 corners, a hairline, and the shadow of
    /// something floating, eight down and softened over eighteen.
    func cardSheet(corner: CGFloat = Corners.sheet) -> some View {
        background(Tone.surface, in: RoundedRectangle(cornerRadius: corner))
            .overlay(RoundedRectangle(cornerRadius: corner).strokeBorder(Tone.line, lineWidth: 1))
            .clipShape(RoundedRectangle(cornerRadius: corner))
            .background(RoundedRectangle(cornerRadius: corner).fill(Tone.surface).floatShadow(drop: 8, blur: 18))
    }

    /// Stands a card the last few points into place as it opens: a little low
    /// and a little small, as if grown out of the tool under it, or, for a
    /// card `hanging` from the bar at the top, a little high, as if let down
    /// from it. Only where it stands changes; it is never faded, so it reads
    /// from its first frame.
    func risingCard(hanging: Bool = false) -> some View {
        modifier(RisingCard(hanging: hanging))
    }
}

private struct RisingCard: ViewModifier {
    let hanging: Bool
    @State private var rise: CGFloat = 0

    func body(content: Content) -> some View {
        let left = 1 - rise
        content
            .scaleEffect(1 - left * 0.05, anchor: hanging ? .top : .bottom)
            .offset(y: left * 18 * (hanging ? -1 : 1))
            .onAppear {
                // Android's spring: a damping ratio of 0.82 at a stiffness of 520.
                withAnimation(.interpolatingSpring(mass: 1, stiffness: 520, damping: 2 * 0.82 * sqrt(520))) { rise = 1 }
            }
    }
}

/// The card the pickers are made of, standing over the tool that opened it,
/// or hanging under it when it was opened from the bar at the top: a white
/// sheet `width` wide (never wider than the window allows), `height` tall or
/// as tall as what it holds, 16 in at the sides and 10 at the top.
struct PickerCard<Content: View>: View {
    let width: CGFloat
    let height: CGFloat?
    var hanging: Bool = false
    @ViewBuilder var content: () -> Content

    var body: some View {
        let fitted = min(width, currentWindowSize().width - cardShadowRoom * 2)
        VStack(alignment: .leading, spacing: 0, content: content)
            .padding(.horizontal, 16)
            .padding(.top, 10)
            .frame(width: fitted, height: height, alignment: .top)
            .cardSheet()
            .risingCard(hanging: hanging)
            .padding(cardShadowRoom)
    }
}

/// Stands a card above the tool that opened it, centred on the tool as far
/// as the window allows. Android's `AboveToolAnchor`, line for line.
func aboveToolPlacement(gap: CGFloat = 20, room: CGFloat = cardShadowRoom) -> PopupPlacement {
    { anchor, window, content in
        let card = content.width - room * 2
        let middle = anchor.minX + anchor.width / 2
        let edge = room / 2
        let left = min(max(middle - card / 2, edge), max(edge, window.width - card - edge))
        let top = anchor.minY - gap - content.height + room
        return CGPoint(x: left - room, y: max(-room, top))
    }
}

/// Hangs a card under the button that opened it, centred on the button as
/// far as the window allows. Android's `BelowAnchor`, line for line.
func belowPlacement(gap: CGFloat = 10, room: CGFloat = cardShadowRoom) -> PopupPlacement {
    { anchor, window, content in
        let card = content.width - room * 2
        let middle = anchor.minX + anchor.width / 2
        let edge = room / 2
        let left = min(max(middle - card / 2, edge), max(edge, window.width - card - edge))
        return CGPoint(x: left - room, y: anchor.maxY + gap - room)
    }
}

/// A card's head: its name in the middle and the way out at the end, 44 high.
struct CardHead: View {
    let title: String
    var height: CGFloat = 44
    let onClose: () -> Void

    var body: some View {
        ZStack {
            Text(title).cardText(.title).foregroundStyle(Tone.ink).lineLimit(1)
            HStack {
                Spacer(minLength: 0)
                HeadButton(icon: .close, label: S.panelClose, action: onClose)
            }
        }
        .frame(maxWidth: .infinity)
        .frame(height: height)
    }
}

/// A small round button at one end of a card's head: a 16 icon on a 32 disc of field tone.
struct HeadButton: View {
    let icon: BanshoIcon
    let label: String
    let action: () -> Void

    var body: some View {
        Button(action: action) { EmptyView() }
            .buttonStyle(PressStyle { pressed in
                AnyView(
                    IconView(icon, size: 16, color: Tone.body)
                        .frame(width: 32, height: 32)
                        .background(pressed ? Tone.pressed : Tone.field, in: Circle())
                        .contentShape(Circle())
                )
            })
            .accessibilityLabel(label)
    }
}

/// A hairline across a card, between its groups of settings.
struct PanelRule: View {
    var body: some View {
        Rectangle().fill(Tone.line).frame(height: 1).frame(maxWidth: .infinity)
    }
}

/// A value in a quiet pill, as the figure beside a setting.
struct ValuePill: View {
    let text: String

    var body: some View {
        Text(text)
            .cardText(.value)
            .monospacedDigit()
            .foregroundStyle(Tone.ink)
            .padding(.horizontal, 14)
            .padding(.vertical, 6)
            .background(Tone.field, in: Capsule())
    }
}

/// A button as wide as the card: Android's `BanshoButton` filling its row.
struct WideButton: View {
    let text: String
    var weight: ButtonWeight = .primary
    var enabled: Bool = true
    let action: () -> Void

    init(_ text: String, weight: ButtonWeight = .primary, enabled: Bool = true, action: @escaping () -> Void) {
        self.text = text
        self.weight = weight
        self.enabled = enabled
        self.action = action
    }

    var body: some View {
        Button(action: action) { EmptyView() }
            .buttonStyle(PressStyle { pressed in
                let rest: Color = weight == .primary ? Tone.accent : (weight == .danger ? Tone.danger : Tone.field)
                let down: Color = weight == .primary ? Tone.accentPressed : (weight == .danger ? Tone.dangerPressed : Tone.pressed)
                let fill = !enabled ? Tone.field : (pressed ? down : rest)
                let ink: Color = !enabled ? Tone.quiet.opacity(0.7) : (weight == .plain ? Tone.ink : Tone.onAccent)
                return AnyView(
                    Text(text)
                        .font(BanshoType.action)
                        .foregroundStyle(ink)
                        .lineLimit(1)
                        .padding(.horizontal, 18)
                        .padding(.vertical, 10)
                        .frame(maxWidth: .infinity, minHeight: 44)
                        .background(fill, in: RoundedRectangle(cornerRadius: Corners.control))
                        .contentShape(RoundedRectangle(cornerRadius: Corners.control))
                )
            })
            .disabled(!enabled)
    }
}

// MARK: - Colours

/// A colour to pick on a card: a dot with a hair of edge, ringed in blue
/// when it is the one in use, in a square 4 larger than the dot. As on
/// Android, the ring is drawn outside that square, and nothing is cut off.
struct CardColourDot: View {
    let color: Color
    let picked: Bool
    let label: String
    var dot: CGFloat = 16
    let action: () -> Void

    /// Room drawn round the square for the ring, which lies outside it.
    private static let bleed: CGFloat = 10

    var body: some View {
        Canvas { context, size in
            let center = CGPoint(x: size.width / 2, y: size.height / 2)
            let radius = dot / 2
            context.fill(Path(ellipseIn: CGRect(x: center.x - radius, y: center.y - radius, width: dot, height: dot)), with: .color(color))
            let hair: CGFloat = 0.5
            let edge = radius - hair / 2
            context.stroke(
                Path(ellipseIn: CGRect(x: center.x - edge, y: center.y - edge, width: edge * 2, height: edge * 2)),
                with: .color(TrayColors.dotEdge), lineWidth: hair
            )
            if picked {
                let ring: CGFloat = 1.5
                let reach = radius + 5.5 - ring / 2
                context.stroke(
                    Path(ellipseIn: CGRect(x: center.x - reach, y: center.y - reach, width: reach * 2, height: reach * 2)),
                    with: .color(TrayColors.primary), lineWidth: ring
                )
            }
        }
        .frame(width: dot + 4 + Self.bleed * 2, height: dot + 4 + Self.bleed * 2)
        .padding(-Self.bleed)
        .contentShape(Rectangle().inset(by: -6))
        .onTapGesture(perform: action)
        .accessibilityElement()
        .accessibilityLabel(label)
        .accessibilityAddTraits(picked ? [.isButton, .isSelected] : .isButton)
    }
}

// MARK: - Rows

/// A row whose children are spread across all the room it is given, the
/// first at the start, the last at the end and the gaps between them even:
/// Compose's `Arrangement.SpaceBetween`.
struct SpaceBetweenRow: Layout {
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let sizes = subviews.map { $0.sizeThatFits(.unspecified) }
        let natural = sizes.reduce(0) { $0 + $1.width }
        return CGSize(width: proposal.width ?? natural, height: sizes.map(\.height).max() ?? 0)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let sizes = subviews.map { $0.sizeThatFits(.unspecified) }
        let natural = sizes.reduce(0) { $0 + $1.width }
        let gap = subviews.count > 1 ? max(0, bounds.width - natural) / CGFloat(subviews.count - 1) : 0
        var x = bounds.minX
        for (subview, size) in zip(subviews, sizes) {
            subview.place(at: CGPoint(x: x, y: bounds.midY - size.height / 2), proposal: ProposedViewSize(size))
            x += size.width + gap
        }
    }
}

// MARK: - Height

/// Lays its one child out as tall as it would like to be, but no taller than
/// `cap`: a card that grows with what it holds and scrolls past the room there is.
struct CappedHeight: Layout {
    let cap: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        guard let child = subviews.first else { return .zero }
        let ideal = child.sizeThatFits(ProposedViewSize(width: proposal.width, height: nil))
        return CGSize(width: ideal.width, height: min(ideal.height, cap))
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        subviews.first?.place(at: bounds.origin, proposal: ProposedViewSize(bounds.size))
    }
}

/// Lays its one child out at the width it would like, or the width offered,
/// whichever is less, but never wider than `cap`: Compose's `widthIn(max =)`.
struct CappedWidth: Layout {
    let cap: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        guard let child = subviews.first else { return .zero }
        return child.sizeThatFits(ProposedViewSize(width: width(proposal, child), height: proposal.height))
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        subviews.first?.place(at: bounds.origin, proposal: ProposedViewSize(bounds.size))
    }

    private func width(_ proposal: ProposedViewSize, _ child: LayoutSubview) -> CGFloat {
        let wanted = proposal.width ?? child.sizeThatFits(.unspecified).width
        return min(wanted, cap)
    }
}

// MARK: - Slider

/// Material 3's slider, as Android's cards draw it: a 16 high track, the part
/// reached filled with the accent and the rest with its tint, a 4 by 44 bar
/// for a thumb with a gap of 6 either side, and a dot at the far end of the
/// track. A tap anywhere on it moves the thumb there; it can be dragged along.
struct PanelSlider: View {
    let value: Float
    let range: ClosedRange<Float>
    var label: String = ""
    let onChange: (Float) -> Void

    private static let inset: CGFloat = 4
    private static let track: CGFloat = 16
    private static let thumb = CGSize(width: 4, height: 44)
    private static let gap: CGFloat = 6

    var body: some View {
        let span = range.upperBound - range.lowerBound
        let fraction = CGFloat(span > 0 ? (min(max(value, range.lowerBound), range.upperBound) - range.lowerBound) / span : 0)
        Canvas { context, size in
            let start = Self.inset
            let end = size.width - Self.inset
            let x = start + fraction * (end - start)
            let mid = size.height / 2
            let top = mid - Self.track / 2
            let outer = Self.track / 2
            let inner: CGFloat = 2
            let activeEnd = x - Self.thumb.width / 2 - Self.gap
            if activeEnd > start {
                let rect = CGRect(x: start, y: top, width: activeEnd - start, height: Self.track)
                let shape = UnevenRoundedRectangle(
                    topLeadingRadius: min(outer, rect.width / 2), bottomLeadingRadius: min(outer, rect.width / 2),
                    bottomTrailingRadius: min(inner, rect.width / 2), topTrailingRadius: min(inner, rect.width / 2)
                )
                context.fill(shape.path(in: rect), with: .color(Tone.accent))
            }
            let restStart = x + Self.thumb.width / 2 + Self.gap
            if restStart < end {
                let rect = CGRect(x: restStart, y: top, width: end - restStart, height: Self.track)
                let shape = UnevenRoundedRectangle(
                    topLeadingRadius: min(inner, rect.width / 2), bottomLeadingRadius: min(inner, rect.width / 2),
                    bottomTrailingRadius: min(outer, rect.width / 2), topTrailingRadius: min(outer, rect.width / 2)
                )
                context.fill(shape.path(in: rect), with: .color(Tone.accentSoft))
            }
            // The stop at the far end, in the accent, half the track's height in from its end.
            let stop = CGPoint(x: end - Self.track / 2, y: mid)
            if stop.x > restStart {
                context.fill(Path(ellipseIn: CGRect(x: stop.x - 2, y: stop.y - 2, width: 4, height: 4)), with: .color(Tone.accent))
            }
            let bar = CGRect(x: x - Self.thumb.width / 2, y: mid - Self.thumb.height / 2, width: Self.thumb.width, height: Self.thumb.height)
            context.fill(Path(roundedRect: bar, cornerRadius: Self.thumb.width / 2), with: .color(Tone.accent))
        }
        .frame(height: 48)
        .frame(maxWidth: .infinity)
        .contentShape(Rectangle())
        .gesture(
            DragGesture(minimumDistance: 0, coordinateSpace: .local)
                .onChanged { drag in onChange(valueAt(drag.location.x)) }
        )
        .onGeometryChange(for: CGFloat.self, of: { $0.size.width }) { width = $0 }
        .accessibilityElement()
        .accessibilityLabel(label)
        .accessibilityValue(String(format: "%.1f", value))
        .accessibilityAdjustableAction { direction in
            let step = span / 40
            switch direction {
            case .increment: onChange(min(value + step, range.upperBound))
            case .decrement: onChange(max(value - step, range.lowerBound))
            @unknown default: break
            }
        }
    }

    @State private var width: CGFloat = 0

    private func valueAt(_ x: CGFloat) -> Float {
        let start = Self.inset
        let end = max(start + 1, width - Self.inset)
        let fraction = Float(min(max((x - start) / (end - start), 0), 1))
        return range.lowerBound + fraction * (range.upperBound - range.lowerBound)
    }
}

// MARK: - Switch

/// Material 3's switch, coloured as Android's cards colour it: a 52 by 32
/// track in the accent with a white thumb when on, and in field tone with a
/// quiet edge and a small quiet thumb when off. It stands in a 48 high row.
struct PanelSwitch: View {
    let checked: Bool
    let label: String
    let onChange: (Bool) -> Void

    var body: some View {
        ZStack(alignment: .leading) {
            Capsule().fill(checked ? Tone.accent : Tone.field)
            if !checked {
                Capsule().strokeBorder(Tone.quiet, lineWidth: 2)
            }
            Circle()
                .fill(checked ? Tone.onAccent : Tone.quiet)
                .frame(width: checked ? 24 : 16, height: checked ? 24 : 16)
                .offset(x: checked ? 52 - 16 - 12 : 16 - 8)
        }
        .frame(width: 52, height: 32)
        .animation(.easeOut(duration: 0.15), value: checked)
        .frame(height: 48)
        .contentShape(Rectangle())
        .onTapGesture { onChange(!checked) }
        .accessibilityElement()
        .accessibilityLabel(label)
        .accessibilityValue(checked ? "1" : "0")
        .accessibilityAddTraits(.isButton)
        .accessibilityAction { onChange(!checked) }
    }
}

/// A setting that is on or off: its words, and the switch at the end of the row.
struct SwitchRow: View {
    let label: String
    let checked: Bool
    let onChange: (Bool) -> Void

    var body: some View {
        HStack(spacing: 0) {
            Text(label).cardText(.label).foregroundStyle(Tone.body)
                .frame(maxWidth: .infinity, alignment: .leading)
            PanelSwitch(checked: checked, label: label, onChange: onChange)
        }
    }
}

// MARK: - Tiles

/// Choices as small tiles in a row, each a drawing of itself on a 24 square;
/// the chosen one sits on the accent's tint and is drawn in the accent.
struct Tiles<Option: Hashable>: View {
    let options: [Option]
    let picked: Option?
    let label: (Option) -> String
    let glyph: (inout GraphicsContext, CGSize, Option, Color) -> Void
    var tileWidth: CGFloat = 48
    let onPick: (Option) -> Void

    var body: some View {
        HStack(spacing: 8) {
            ForEach(options, id: \.self) { option in
                let chosen = option == picked
                let ink = chosen ? Tone.accent : Tone.body
                Canvas { context, size in glyph(&context, size, option, ink) }
                    .frame(width: 24, height: 24)
                    .frame(width: tileWidth, height: 40)
                    .background(chosen ? Tone.accentSoft : Tone.field, in: RoundedRectangle(cornerRadius: Corners.control))
                    .contentShape(RoundedRectangle(cornerRadius: Corners.control))
                    .onTapGesture { onPick(option) }
                    .accessibilityElement()
                    .accessibilityLabel(label(option))
                    .accessibilityAddTraits(chosen ? [.isButton, .isSelected] : .isButton)
            }
        }
    }
}
