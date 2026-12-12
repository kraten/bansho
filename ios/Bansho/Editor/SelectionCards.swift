import BanshoModel
import SwiftUI

extension View {
    /// Opens the selection bar's cards beside the selection: Style, Colour,
    /// Fill, Link, Table, Font and Arrange, as Android's `SelectionBar` does.
    func selectionCards(open: Binding<SelectionCard?>, selection: SelectionInfo, editor: EditorModel, placement: @escaping PopupPlacement) -> some View {
        banshoPopup(
            isPresented: Binding(get: { open.wrappedValue != nil }, set: { if !$0 { open.wrappedValue = nil } }),
            place: placement
        ) {
            SelectionCardFrame {
                switch open.wrappedValue {
                case .style:
                    if let look = editor.selection?.look { SelectionStyle(look: look, onEdit: editor.restyleSelection) }
                case .colour:
                    Palette(colors: Defaults.palette) { argb in
                        open.wrappedValue = nil
                        editor.recolorSelection(argb)
                    }
                case .fill:
                    FillCard(look: editor.selection?.look?.style) { argb in
                        open.wrappedValue = nil
                        editor.restyleSelection(.background(argb))
                    }
                case .link:
                    LinkCard(current: editor.selection?.link, pages: editor.pages) { link in
                        open.wrappedValue = nil
                        editor.linkSelection(link)
                    }
                case .table:
                    if let table = editor.selection?.table { TableCard(table: table, onEdit: editor.editTable) }
                case .font:
                    FontChoices(current: editor.selection?.words?.font) { id in
                        open.wrappedValue = nil
                        editor.restyleWords(.font(id))
                    }
                    .frame(width: 280)
                case .arrange:
                    // Arranging keeps the card open, so a selection can be stepped back or forth more than once.
                    VStack(alignment: .leading, spacing: 0) {
                        BanshoMenuItem(S.arrangeToFront, icon: .toFront, keepsOpen: true) { editor.arrangeSelection(.toFront) }
                        BanshoMenuItem(S.arrangeForward, icon: .forward, keepsOpen: true) { editor.arrangeSelection(.forward) }
                        BanshoMenuItem(S.arrangeBackward, icon: .backward, keepsOpen: true) { editor.arrangeSelection(.backward) }
                        BanshoMenuItem(S.arrangeToBack, icon: .toBack, keepsOpen: true) { editor.arrangeSelection(.toBack) }
                    }
                    .fixedSize()
                case nil:
                    EmptyView()
                }
            }
        }
    }
}

/// The white card the selection bar's cards are drawn on: 16 corners, a
/// hairline, a shadow six down, 6 in at the top and foot, 12 of room round it
/// for the shadow, scrolling when taller than the window allows.
private struct SelectionCardFrame<Content: View>: View {
    @ViewBuilder var content: () -> Content

    var body: some View {
        // As tall as what it holds, up to the window less 40, then it scrolls.
        CappedHeight(cap: currentWindowSize().height - 40) {
            ScrollView {
                VStack(alignment: .leading, spacing: 0, content: content).padding(.vertical, 6)
            }
            .scrollBounceBehavior(.basedOnSize)
        }
        .background(Tone.surface, in: RoundedRectangle(cornerRadius: Corners.card))
        .overlay(RoundedRectangle(cornerRadius: Corners.card).strokeBorder(Tone.line, lineWidth: 1))
        .clipShape(RoundedRectangle(cornerRadius: Corners.card))
        .background(
            RoundedRectangle(cornerRadius: Corners.card).fill(Tone.surface)
                .shadow(color: Tone.shadow, radius: androidBlur(16), x: 0, y: 6)
        )
        .padding(12)
    }
}

/// A grid of colours to choose from, five to a row, for the selection bar's Colour.
struct Palette: View {
    let colors: [UInt32]
    let onChoose: (UInt32) -> Void

    var body: some View {
        // As wide as the rows of colours, so the colour picker under them matches.
        VStack(alignment: .leading, spacing: 0) {
            SectionLabel(S.toolColourChoose).padding(.leading, 8).padding(.top, 6).padding(.bottom, 2)
            ForEach(0..<(colors.count + 4) / 5, id: \.self) { row in
                HStack(spacing: 0) {
                    ForEach(row * 5..<min(colors.count, row * 5 + 5), id: \.self) { index in
                        Swatch(color: Color(argb: colors[index]), selected: false, label: S.toolColour(index + 1)) { onChoose(colors[index]) }
                    }
                }
            }
            AnyColour(current: Defaults.inkBlue, offered: true, dot: 22, onPick: onChoose)
                .padding(.horizontal, 8)
                .padding(.vertical, 6)
        }
        .padding(.horizontal, 6)
        .padding(.vertical, 2)
        .fixedSize()
    }
}

/// The fills a selected shape can take: none, the five washes the shape tool
/// offers, then the whole palette and any colour at all.
struct FillCard: View {
    let look: VectorStyle?
    let onFill: (UInt32) -> Void

    var body: some View {
        let current: UInt32? = look.flatMap { $0.hasFill ? $0.fillColor : nil }
        VStack(alignment: .leading, spacing: 0) {
            SectionLabel(S.selectionFill).padding(.leading, 8).padding(.top, 6).padding(.bottom, 2)
            // No fill stands on a row of its own, named as Any colour is, so the swatches below keep five columns.
            HStack(spacing: 0) {
                Swatch(color: Tone.surface, selected: current == nil, label: S.fillNone, crossed: true) { onFill(0) }
                Text(S.fillNone).font(.system(size: 14)).foregroundStyle(Tone.body).padding(.leading, 4)
            }
            HStack(spacing: 0) {
                ForEach(Array(Defaults.backgrounds.dropFirst().enumerated()), id: \.offset) { index, argb in
                    Swatch(color: Color(argb: argb), selected: current == argb, label: S.fillColour(index + 1)) { onFill(argb) }
                }
            }
            ForEach(0..<5, id: \.self) { row in
                HStack(spacing: 0) {
                    ForEach(row * 5..<row * 5 + 5, id: \.self) { index in
                        let argb = Defaults.palette[index]
                        Swatch(color: Color(argb: argb), selected: current == argb, label: S.toolPaletteColour(index + 1)) { onFill(argb) }
                    }
                }
            }
            AnyColour(
                current: current ?? Defaults.backgrounds[3],
                offered: current == nil || Defaults.backgrounds.contains(current!) || Defaults.palette.contains(current!),
                dot: 22,
                onPick: onFill
            )
            .padding(.horizontal, 8)
            .padding(.vertical, 6)
        }
        .padding(.horizontal, 6)
        .padding(.vertical, 2)
        .fixedSize()
    }
}
