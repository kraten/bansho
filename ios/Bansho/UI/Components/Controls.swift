import SwiftUI

// The app's own controls, ported from Android's
// android/app/src/main/kotlin/app/bansho/ui/components/Controls.kt with the
// same measurements and colours. A control answers a press by changing tone,
// never by moving.

/// How much a button asks for attention.
enum ButtonWeight {
    /// The one action a screen is for. Filled with the accent.
    case primary
    /// An ordinary action. A quiet grey fill.
    case plain
    /// An action that destroys something.
    case danger
}

/// Tracks a press without moving anything, for controls that change tone under a finger.
struct PressStyle: ButtonStyle {
    let draw: (Bool) -> AnyView

    func makeBody(configuration: Configuration) -> some View {
        draw(configuration.isPressed)
            .animation(.linear(duration: 0.09), value: configuration.isPressed)
    }
}

/// A button: at least 64 by 44, a 12 corner, 18 by 10 inside.
struct BanshoButton: View {
    let text: String
    var weight: ButtonWeight = .plain
    var enabled: Bool = true
    var icon: BanshoIcon? = nil
    let action: () -> Void

    init(_ text: String, weight: ButtonWeight = .plain, enabled: Bool = true, icon: BanshoIcon? = nil, action: @escaping () -> Void) {
        self.text = text
        self.weight = weight
        self.enabled = enabled
        self.icon = icon
        self.action = action
    }

    var body: some View {
        Button(action: action) {
            EmptyView()
        }
        .buttonStyle(PressStyle { pressed in
            let rest: Color = switch weight {
            case .primary: Tone.accent
            case .plain: Tone.field
            case .danger: Tone.danger
            }
            let down: Color = switch weight {
            case .primary: Tone.accentPressed
            case .plain: Tone.pressed
            case .danger: Tone.dangerPressed
            }
            let fill = !enabled ? Tone.field : (pressed ? down : rest)
            let ink: Color = !enabled ? Tone.quiet.opacity(0.7) : (weight == .plain ? Tone.ink : Tone.onAccent)
            return AnyView(
                HStack(spacing: 8) {
                    if let icon { IconView(icon, size: 20, color: ink) }
                    // A little smaller rather than cut short, on the narrowest phones.
                    Text(text).font(BanshoType.action).foregroundStyle(ink).lineLimit(1).minimumScaleFactor(0.8)
                }
                .padding(.horizontal, 18)
                .padding(.vertical, 10)
                .frame(minWidth: 64, minHeight: 44)
                .background(fill, in: RoundedRectangle(cornerRadius: Corners.control))
                .contentShape(RoundedRectangle(cornerRadius: Corners.control))
            )
        })
        .disabled(!enabled)
    }
}

/// A quiet action written straight on the surface, for "Cancel" and the like.
struct TextAction: View {
    let text: String
    var color: Color = Tone.body
    var enabled: Bool = true
    var icon: BanshoIcon? = nil
    let action: () -> Void

    init(_ text: String, color: Color = Tone.body, enabled: Bool = true, icon: BanshoIcon? = nil, action: @escaping () -> Void) {
        self.text = text
        self.color = color
        self.enabled = enabled
        self.icon = icon
        self.action = action
    }

    var body: some View {
        Button(action: action) { EmptyView() }
            .buttonStyle(PressStyle { pressed in
                let ink = enabled ? color : Tone.quiet.opacity(0.6)
                return AnyView(
                    HStack(spacing: 7) {
                        if let icon { IconView(icon, size: 18, color: ink) }
                        Text(text).font(BanshoType.action).foregroundStyle(ink).lineLimit(1)
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 10)
                    .frame(minWidth: 48, minHeight: 44)
                    .background(pressed ? Tone.field : .clear, in: RoundedRectangle(cornerRadius: Corners.control))
                    .contentShape(RoundedRectangle(cornerRadius: Corners.control))
                )
            })
            .disabled(!enabled)
    }
}

/// An icon that acts as a button: 44 round. The icon is bare; only one that
/// is switched on, or under a finger, sits on a round patch of tone.
struct IconAction: View {
    let icon: BanshoIcon
    let label: String
    var enabled: Bool = true
    var active: Bool = false
    var tint: Color = Tone.ink
    let action: () -> Void

    init(_ icon: BanshoIcon, label: String, enabled: Bool = true, active: Bool = false, tint: Color = Tone.ink, action: @escaping () -> Void) {
        self.icon = icon
        self.label = label
        self.enabled = enabled
        self.active = active
        self.tint = tint
        self.action = action
    }

    var body: some View {
        Button(action: action) { EmptyView() }
            .buttonStyle(PressStyle { pressed in
                let color: Color = !enabled ? Tone.quiet.opacity(0.45) : (active ? Tone.accent : tint)
                let patch: Color = active ? Tone.accentSoft : (pressed ? Tone.field : .clear)
                return AnyView(
                    IconView(icon, size: 24, color: color)
                        .frame(width: 44, height: 44)
                        .background(patch, in: Circle())
                        // Android's minimum touch size: 48 in the layout, the patch 44 in its middle.
                        .frame(width: 48, height: 48)
                        .contentShape(Circle())
                )
            })
            .disabled(!enabled)
            .accessibilityLabel(label)
            .accessibilityAddTraits(active ? .isSelected : [])
    }
}

/// A single-line text field: a quiet filled shape, at least 48 high, that
/// takes a blue edge while it has the cursor.
struct BanshoField<Leading: View, Trailing: View>: View {
    @Binding var text: String
    let placeholder: String
    var maxLength: Int = 120
    var font: Font = BanshoType.body
    var corner: CGFloat = Corners.control
    var onDone: (() -> Void)? = nil
    @ViewBuilder var leading: () -> Leading
    @ViewBuilder var trailing: () -> Trailing
    @FocusState private var focused: Bool

    var body: some View {
        HStack(spacing: 0) {
            leading()
            if Leading.self != EmptyView.self { Spacer().frame(width: 10) }
            ZStack(alignment: .leading) {
                if text.isEmpty {
                    Text(placeholder).font(font).foregroundStyle(Tone.quiet).lineLimit(1)
                }
                TextField("", text: $text)
                    .font(font)
                    .foregroundStyle(Tone.ink)
                    .tint(Tone.accent)
                    .focused($focused)
                    .textInputAutocapitalization(.sentences)
                    .submitLabel(onDone != nil ? .done : .return)
                    .onSubmit { onDone?() }
                    .onChange(of: text) { _, new in
                        if new.count > maxLength { text = String(new.prefix(maxLength)) }
                    }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if Trailing.self != EmptyView.self { Spacer().frame(width: 6) }
            trailing()
        }
        .padding(.horizontal, 16)
        .frame(minHeight: 48)
        .background(Tone.field, in: RoundedRectangle(cornerRadius: corner))
        .overlay {
            if focused { RoundedRectangle(cornerRadius: corner).strokeBorder(Tone.accent, lineWidth: 2) }
        }
    }
}

extension BanshoField where Leading == EmptyView, Trailing == EmptyView {
    init(text: Binding<String>, placeholder: String, maxLength: Int = 120, font: Font = BanshoType.body, corner: CGFloat = Corners.control, onDone: (() -> Void)? = nil) {
        self.init(text: text, placeholder: placeholder, maxLength: maxLength, font: font, corner: corner, onDone: onDone, leading: { EmptyView() }, trailing: { EmptyView() })
    }
}

/// A colour to pick, in a 40 round touch area. The chosen one wears a blue
/// ring set off by a gap, so the mark reads on any colour.
struct Swatch: View {
    let color: Color
    let selected: Bool
    let label: String
    var diameter: CGFloat = 24
    /// Drawn crossed through, standing for no colour at all.
    var crossed: Bool = false
    /// How little room across it can do with, where its row is short of it.
    var narrowest: CGFloat = 40
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            ZStack {
                if selected {
                    Circle().strokeBorder(Tone.accent, lineWidth: 2).frame(width: diameter + 10, height: diameter + 10)
                }
                Circle().fill(color).frame(width: diameter, height: diameter)
                    .overlay(Circle().strokeBorder(Tone.swatchEdge, lineWidth: 1))
                    .overlay {
                        if crossed {
                            Canvas { context, size in
                                let reach = min(size.width, size.height) * 0.32
                                let c = CGPoint(x: size.width / 2, y: size.height / 2)
                                var path = Path()
                                path.move(to: CGPoint(x: c.x - reach, y: c.y + reach))
                                path.addLine(to: CGPoint(x: c.x + reach, y: c.y - reach))
                                context.stroke(path, with: .color(Tone.quiet), style: StrokeStyle(lineWidth: 1.5, lineCap: .round))
                            }
                        }
                    }
            }
            .frame(minWidth: narrowest, idealWidth: 40, maxWidth: 40)
            .frame(height: 40)
            .contentShape(Circle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(label)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

/// A dialog: a white sheet with 28 corners, 28 in from the sides, its title in
/// the display face, its actions at the end of a row at the foot.
struct BanshoDialog<Content: View, Actions: View>: View {
    let title: String
    @ViewBuilder var content: () -> Content
    @ViewBuilder var actions: () -> Actions

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(title).font(BanshoType.title).foregroundStyle(Tone.ink)
            Spacer().frame(height: 18)
            content()
            Spacer().frame(height: 22)
            HStack(spacing: 8) { actions() }
                .frame(maxWidth: .infinity, alignment: .trailing)
        }
        .padding(.leading, 28)
        .padding(.trailing, 28)
        .padding(.top, 26)
        .padding(.bottom, 18)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Tone.surface, in: RoundedRectangle(cornerRadius: Corners.sheet))
    }
}

/// What a dialog holds, as tall as it is while the window has room for it, and
/// scrolled where it has not. It is one scroll view either way, so a field in
/// it keeps the cursor when the keyboard comes up and takes the room.
/// Where there is more to see it fades towards that edge.
struct DialogScroll<Content: View>: View {
    /// The tallest it may be, however much room there is.
    var most: CGFloat = .infinity
    @ViewBuilder var content: () -> Content
    @State private var more = Beyond()

    private struct Beyond: Equatable {
        var above = false
        var below = false
    }

    var body: some View {
        AsTallAsItsContent(most: most) {
            // It reaches a little past what it holds on both sides, so that nothing at the edge is cut.
            ScrollView { content().padding(.horizontal, 12) }
                .scrollBounceBehavior(.basedOnSize)
                .onScrollGeometryChange(for: Beyond.self) { view in
                    Beyond(
                        above: view.contentOffset.y > 1,
                        below: view.contentOffset.y + view.containerSize.height < view.contentSize.height - 1
                    )
                } action: { _, now in more = now }
                .mask {
                    VStack(spacing: 0) {
                        LinearGradient(colors: [.clear, .black], startPoint: .top, endPoint: .bottom).frame(height: more.above ? 28 : 0)
                        Color.black
                        LinearGradient(colors: [.black, .clear], startPoint: .top, endPoint: .bottom).frame(height: more.below ? 28 : 0)
                    }
                }
                .padding(.horizontal, -12)
        }
    }
}

/// Gives the one view in it the height it would like, or what there is if that is less, and never over `most`.
private struct AsTallAsItsContent: Layout {
    let most: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        guard let view = subviews.first else { return .zero }
        let ideal = view.sizeThatFits(ProposedViewSize(width: proposal.width, height: nil))
        return CGSize(width: proposal.width ?? ideal.width, height: min(ideal.height, proposal.height ?? ideal.height, most))
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        subviews.first?.place(at: bounds.origin, proposal: ProposedViewSize(bounds.size))
    }
}

/// A sheet that says what is being done, with how far it has got, until it is
/// done. It has no way out, as what it waits for cannot be stopped half way.
struct WorkingDialog: View {
    let title: String
    /// A line under the title: which page is being written, say.
    var text: String? = nil
    /// How much is done, from 0 to 1, or nil when that cannot be told.
    var done: Double? = nil

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(title).font(BanshoType.title).foregroundStyle(Tone.ink)
            if let text {
                Text(text)
                    .font(BanshoType.body)
                    .monospacedDigit()
                    .foregroundStyle(Tone.body)
                    .padding(.top, 18)
            }
            ProgressTrack(done: done).padding(.top, 16)
        }
        .padding(.horizontal, 28)
        .padding(.vertical, 26)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Tone.surface, in: RoundedRectangle(cornerRadius: Corners.sheet))
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isModal)
    }
}

/// Android's linear progress: a track 4 high with round ends, filled as far as
/// the work has got; when that cannot be told, a length of it runs along the
/// track, over and over.
struct ProgressTrack: View {
    let done: Double?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    /// How long the running length takes to cross, and how much of the track it is.
    private static let crossing: Double = 1.6
    private static let length: CGFloat = 0.4

    var body: some View {
        GeometryReader { track in
            let width = track.size.width
            if let done {
                Capsule().fill(Tone.accent).frame(width: max(4, width * min(max(done, 0), 1)))
            } else if reduceMotion {
                // Nothing moves: the whole track is filled, softly.
                Capsule().fill(Tone.accent.opacity(0.5))
            } else {
                TimelineView(.animation) { time in
                    let along = time.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: Self.crossing) / Self.crossing
                    let eased = along * along * (3 - 2 * along)
                    Capsule()
                        .fill(Tone.accent)
                        .frame(width: width * Self.length)
                        .offset(x: -width * Self.length + eased * width * (1 + Self.length))
                }
            }
        }
        .frame(height: 4)
        .background(Tone.field)
        .clipShape(Capsule())
        .accessibilityHidden(done == nil)
        .accessibilityValue(done.map { Text($0, format: .percent.precision(.fractionLength(0))) } ?? Text(""))
    }
}

/// One option in a menu. Every option has an icon before its words, so a menu
/// can be read at a glance; the option in force is drawn in blue and ticked.
/// Android's Material menu row: 48 high, 12 in from the sides, a 20 icon 12
/// from the words.
struct BanshoMenuItem: View {
    let text: String
    let icon: BanshoIcon
    var danger: Bool = false
    var enabled: Bool = true
    var checked: Bool = false
    var trailing: String? = nil
    /// Leave the menu open after the action, for a choice tried in place.
    var keepsOpen: Bool = false
    let action: () -> Void
    @Environment(\.dismissMenu) private var dismissMenu

    init(_ text: String, icon: BanshoIcon, danger: Bool = false, enabled: Bool = true, checked: Bool = false, trailing: String? = nil, keepsOpen: Bool = false, action: @escaping () -> Void) {
        self.text = text
        self.icon = icon
        self.danger = danger
        self.enabled = enabled
        self.checked = checked
        self.trailing = trailing
        self.keepsOpen = keepsOpen
        self.action = action
    }

    var body: some View {
        Button {
            if !keepsOpen { dismissMenu() }
            action()
        } label: { EmptyView() }
            .buttonStyle(PressStyle { pressed in
                let ink: Color = danger ? Tone.danger : (checked ? Tone.accent : Tone.ink)
                let shown = enabled ? ink : Tone.quiet.opacity(0.6)
                return AnyView(
                    HStack(spacing: 12) {
                        IconView(icon, size: 20, color: shown)
                        Text(text)
                            .font(.system(size: 15, weight: checked ? .semibold : .medium))
                            .foregroundStyle(shown)
                            .lineLimit(1)
                        Spacer(minLength: 12)
                        if let trailing {
                            Text(trailing).font(BanshoType.note).foregroundStyle(Tone.quiet)
                        } else if checked {
                            IconView(.check, size: 18, color: Tone.accent)
                        }
                    }
                    .padding(.horizontal, 12)
                    .frame(minHeight: 48)
                    .background(Rectangle().fill(pressed ? Tone.field : .clear))
                    .contentShape(Rectangle())
                )
            })
            .disabled(!enabled)
            .accessibilityAddTraits(checked ? .isSelected : [])
    }
}

/// A choice between a few named options, side by side in one quiet well. The
/// chosen option is a white tab lifted out of it.
struct ChoiceRow: View {
    let options: [String]
    let selected: Int
    let onSelect: (Int) -> Void

    var body: some View {
        HStack(spacing: 0) {
            ForEach(Array(options.enumerated()), id: \.offset) { index, text in
                let chosen = index == selected
                Text(text)
                    .font(BanshoType.action)
                    .foregroundStyle(chosen ? Tone.ink : Tone.quiet)
                    .lineLimit(1)
                    .padding(.horizontal, 12)
                    .frame(maxWidth: .infinity, minHeight: 42)
                    .background {
                        if chosen {
                            RoundedRectangle(cornerRadius: Corners.small).fill(Tone.surface)
                                .floatShadow(drop: 1, blur: 4)
                        }
                    }
                    .contentShape(Rectangle())
                    .onTapGesture { onSelect(index) }
                    .accessibilityAddTraits(chosen ? [.isButton, .isSelected] : .isButton)
            }
        }
        .padding(3)
        .background(Tone.field, in: RoundedRectangle(cornerRadius: Corners.control))
    }
}

/// A small heading inside a menu or panel, set apart by weight alone.
struct SectionLabel: View {
    let text: String
    init(_ text: String) { self.text = text }
    var body: some View {
        Text(text).font(BanshoType.note).foregroundStyle(Tone.quiet)
    }
}

/// A chip that filters a list. The one in force is a tinted pill; the others
/// are plain until they are picked.
struct FilterChip: View {
    let text: String
    let selected: Bool
    var icon: BanshoIcon? = nil
    /// A chip with an icon shows the icon alone while it waits, and opens out
    /// to show its name once it is the one in force.
    var nameOnlyWhenChosen: Bool = false
    let action: () -> Void

    var body: some View {
        let named = icon == nil || selected || !nameOnlyWhenChosen
        Button(action: action) { EmptyView() }
            .buttonStyle(PressStyle { pressed in
                let ink: Color = selected ? Tone.accentPressed : (named ? Tone.body : Tone.quiet)
                return AnyView(
                    HStack(spacing: 7) {
                        if let icon { IconView(icon, size: 20, color: ink) }
                        if named {
                            Text(text)
                                .font(.system(size: 15, weight: selected ? .semibold : .medium))
                                .foregroundStyle(ink)
                                .lineLimit(1)
                        }
                    }
                    .padding(.horizontal, named ? 16 : 10)
                    .frame(minHeight: 40)
                    .background(selected ? Tone.accentSoft : (pressed ? Tone.field : .clear), in: Capsule())
                    .contentShape(Capsule())
                )
            })
            .animation(.easeInOut(duration: 0.18), value: selected)
            .accessibilityLabel(text)
            .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

/// A white bar that floats over a page: round ends, a hairline, a soft shadow,
/// at least 48 high, 2 in at the ends.
struct FloatingBar<Content: View>: View {
    @ViewBuilder var content: () -> Content

    var body: some View {
        HStack(spacing: 0, content: content)
            .padding(.horizontal, 2)
            .frame(minHeight: 48)
            .background(Capsule().fill(Tone.surface).floatShadow())
            .overlay(Capsule().strokeBorder(Tone.line, lineWidth: 1))
    }
}
