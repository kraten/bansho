import BanshoModel
import SwiftUI

// The fonts typed words can be set in, as Android's tray/FontPicker.kt lists
// them: under the name of their group, each in its own face after a sample of
// its letters.

extension FontGroup {
    var label: String {
        switch self {
        case .sans: S.fontGroupSans
        case .serif: S.fontGroupSerif
        case .mono: S.fontGroupMono
        case .handwriting: S.fontGroupHandwriting
        case .display: S.fontGroupDisplay
        }
    }
}

/// The face of a font for SwiftUI: its own file, or the platform's plain sans.
@MainActor
func fontFace(_ id: String, size: CGFloat) -> Font {
    Font(FontFaces.font(id, size: size))
}

/// Every font typed words can be set in, under the name of its group: sans
/// serif, serif, monospace, handwriting and display. Each is shown in its own
/// face, after a sample of its letters, and the one in use is marked: none,
/// when `current` is nil, as for boxes in different fonts.
struct FontChoices: View {
    let current: String?
    let onPick: (String) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(FontGroup.allCases, id: \.self) { group in
                Text(group.label)
                    .font(BanshoType.note)
                    .foregroundStyle(Tone.quiet)
                    .padding(.horizontal, 16)
                    .padding(.top, 10)
                    .padding(.bottom, 4)
                ForEach(TextFonts.all.filter { $0.group == group }, id: \.id) { font in
                    FontRow(font: font, chosen: font.id == current) { onPick(font.id) }
                }
            }
        }
        .onAppear { FontFaces.preload(TextFonts.all.map(\.id)) }
    }
}

private struct FontRow: View {
    let font: TextFont
    let chosen: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) { EmptyView() }
            .buttonStyle(PressStyle { pressed in
                AnyView(
                    HStack(spacing: 0) {
                        // The font's own letters stand where an icon would: what it looks like, at a glance.
                        Text(verbatim: "Aa")
                            .font(fontFace(font.id, size: 18))
                            .foregroundStyle(Tone.ink)
                            .lineLimit(1)
                            .frame(width: 40, alignment: .leading)
                        Text(font.name)
                            .font(fontFace(font.id, size: 16))
                            .foregroundStyle(chosen ? Tone.accentPressed : Tone.ink)
                            .lineLimit(1)
                            .truncationMode(.tail)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        if chosen { IconView(.check, size: 18, color: Tone.accent) }
                    }
                    .padding(.horizontal, 16)
                    .frame(maxWidth: .infinity, minHeight: 44, maxHeight: 44)
                    // A shape of its own, square: a bare colour here would take the card's rounding.
                    .background(Rectangle().fill(chosen ? Tone.accentSoft : (pressed ? Tone.field : .clear)))
                    .contentShape(Rectangle())
                )
            })
            .accessibilityLabel(font.name)
            .accessibilityAddTraits(chosen ? [.isButton, .isSelected] : .isButton)
    }
}

/// The font in use, named in its own face, that opens the list of fonts to
/// choose from. `quiet` draws it as the tray's menu draws its words;
/// otherwise it is a field on a card, as wide as the card. `width` is the
/// most it may take.
struct FontButton: View {
    let font: String
    var quiet: Bool = false
    var width: CGFloat = 168
    let onFont: (String) -> Void
    @State private var open = Snapshot.scene("editor-text-fonts")

    var body: some View {
        let shown = TextFonts.find(font) ?? TextFonts.all[0]
        CappedWidth(cap: width) {
            HStack(spacing: 6) {
                Text(shown.name)
                    .font(fontFace(shown.id, size: quiet ? 14 : 16))
                    .foregroundStyle(quiet ? TrayColors.text : Tone.ink)
                    .lineLimit(1)
                    .truncationMode(.tail)
                    .frame(maxWidth: quiet ? nil : .infinity, alignment: .leading)
                IconView(.chevronDown, size: 16, color: quiet ? TrayColors.icon : Tone.quiet)
            }
            .padding(.leading, quiet ? 8 : 14)
            .padding(.trailing, 8)
            .frame(height: quiet ? 32 : 44)
        }
        .background(quiet ? (open ? TrayColors.hover : .clear) : Tone.field, in: RoundedRectangle(cornerRadius: Corners.control))
        .contentShape(RoundedRectangle(cornerRadius: Corners.control))
        .onTapGesture { open = true }
        .accessibilityElement()
        .accessibilityLabel("\(S.textFont): \(shown.name)")
        .accessibilityAddTraits(.isButton)
        .banshoPopup(isPresented: $open, place: fontMenuPlacement) {
            FontMenu(current: font) { id in
                open = false
                onFont(id)
            }
        }
    }
}

/// The list of fonts in a menu's white card, 280 wide, scrolling when it is taller than the window.
private struct FontMenu: View {
    let current: String
    let onPick: (String) -> Void

    var body: some View {
        CappedHeight(cap: currentWindowSize().height) {
            ScrollView {
                FontChoices(current: current, onPick: onPick)
                    .padding(.vertical, 8)
            }
            .scrollBounceBehavior(.basedOnSize)
        }
        .frame(width: 280)
        .background(Tone.surface, in: RoundedRectangle(cornerRadius: Corners.card))
        .overlay(RoundedRectangle(cornerRadius: Corners.card).strokeBorder(Tone.line, lineWidth: 1))
        .clipShape(RoundedRectangle(cornerRadius: Corners.card))
        .background(RoundedRectangle(cornerRadius: Corners.card).fill(Tone.surface).shadow(color: Tone.shadow, radius: 8, x: 0, y: 4))
    }
}

/// Where Material's drop-down menu goes: below the control 6 down, lined up
/// with its start; above it when it does not fit below; and where it can be
/// seen whole when it fits neither, as the font list, taller than the room
/// above or below, does.
private let fontMenuPlacement: PopupPlacement = { anchor, window, size in
    let x = min(max(anchor.minX, 0), max(0, window.width - size.width))
    let below = anchor.maxY + 6
    if below + size.height <= window.height { return CGPoint(x: x, y: below) }
    let above = anchor.minY - 6 - size.height
    if above >= 0 { return CGPoint(x: x, y: above) }
    return CGPoint(x: x, y: max(0, window.height - size.height))
}
