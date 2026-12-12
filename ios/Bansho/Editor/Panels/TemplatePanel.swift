import BanshoModel
import SwiftUI

// The cards that open over the last tools in the tray, stickers and arrows,
// and the page's paper, which hangs from the bar at the top: Android's
// tray/TemplatePanel.kt. They are the app's own cards, the same white sheet
// with the same head, tiles and colours as a tool's settings card, so that
// everything that opens over the tray reads as one family.

private let stickerCardWidth: CGFloat = 396
private let stickerCardHeight: CGFloat = 548
private let paperCardWidth: CGFloat = 372
private let tileCorner: CGFloat = 14

/// The colour the arrows are drawn in as they come: a quiet grey.
private let arrowsAsDrawn = Color(argb: 0xFFBF_C0BF)

/// Colours an arrow can be drawn in, the pen's black first. Zero stands for "as drawn".
private let arrowColours: [UInt32] = [
    Defaults.inkBlack, Defaults.inkRed, Defaults.inkOrange, Defaults.inkYellow, Defaults.inkGreen,
    Defaults.inkBlue, Defaults.inkPurple, Defaults.inkMagenta, 0,
]

extension View {
    /// Opens the card of the sticker, or of the arrow, over this tool while
    /// `isPresented` is true. Touching a sticker gives `onSticker` its key and
    /// the colour to draw it in (zero for a picture, or for an arrow left as
    /// drawn); touching a line to draw gives `onLine` its kind.
    func stickerCard(
        isPresented: Binding<Bool>,
        group: StickerGroup,
        state: StickerPanelState,
        arrowType: LineType?,
        onSticker: @escaping (String, UInt32) -> Void,
        onLine: @escaping (LineType) -> Void
    ) -> some View {
        banshoPopup(isPresented: isPresented, place: aboveToolPlacement()) {
            StickerPanel(state: state, group: group, arrowType: arrowType, onSticker: onSticker, onLine: onLine)
        }
    }

    /// Hangs the paper card under this button while `isPresented` is true:
    /// the colour of the page in view, then its ruling, each a tile to
    /// choose. It stays open while papers are tried.
    func paperCard(isPresented: Binding<Bool>, paper: Paper, onPaper: @escaping (Paper) -> Void) -> some View {
        banshoPopup(isPresented: isPresented, place: belowPlacement()) {
            PaperPanel(initial: paper, onPaper: onPaper)
        }
    }
}

// MARK: - Stickers and arrows

/// The card of the sticker, or of the arrow: each has its own. Its head holds
/// its name, with a way to search the stickers on one side and the way out
/// on the other. Under it comes what belongs to the group: the sticker
/// packs, each a tile with one of its stickers, or the colour arrows are
/// drawn in and the lines to draw. Then the stickers themselves, large, with
/// nothing round them. Touching one puts it on the page and shuts the card.
private struct StickerPanel: View {
    let state: StickerPanelState
    let group: StickerGroup
    let arrowType: LineType?
    let onSticker: (String, UInt32) -> Void
    let onLine: (LineType) -> Void
    @State private var searching = Snapshot.scene("editor-panel-search")
    @State private var query = Snapshot.scene("editor-panel-search") ? "pin" : ""
    @Environment(\.dismissMenu) private var dismiss

    var body: some View {
        // The bars above and the tray below are left clear, as far as the screen allows. Android
        // measures the window here in the tray's own, larger units, so the card stands as it does there.
        let height = min(stickerCardHeight, max(300, currentWindowSize().height / TrayMetrics.scale - 176))
        let packs = StickerShelf.shared.packs
        let pictures = packs.filter { !$0.tintable }
        let arrows = packs.filter(\.tintable)
        let onArrows = group == .arrows && !arrows.isEmpty
        let pack = pictures.first { $0.id == state.pack } ?? pictures.first
        let sought = searching ? query.trimmingCharacters(in: .whitespaces) : ""

        PickerCard(width: stickerCardWidth, height: height) {
            head(onArrows: onArrows)
            Spacer().frame(height: 12)
            if !(sought.isEmpty == false || searching) {
                if onArrows {
                    Text(S.panelColour).cardText(.label).foregroundStyle(Tone.body)
                    SpaceBetweenRow {
                        ForEach(Array(arrowColours.enumerated()), id: \.offset) { index, argb in
                            Swatch(
                                color: argb == 0 ? arrowsAsDrawn : Color(argb: argb),
                                selected: argb == state.arrowTint,
                                label: argb == 0 ? S.templatesArrowAsDrawn : S.templatesArrowColour(index + 1),
                                diameter: 22
                            ) { state.arrowTint = argb }
                        }
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.top, 4)
                    Spacer().frame(height: 8)
                } else {
                    HStack(spacing: 8) {
                        ForEach(pictures, id: \.id) { entry in
                            PackTile(pack: entry, chosen: entry.id == pack?.id) { state.pack = entry.id }
                        }
                    }
                    if let pack {
                        HStack(spacing: 0) {
                            Text(pack.name).cardText(.label).foregroundStyle(Tone.ink)
                                .frame(maxWidth: .infinity, alignment: .leading)
                            Text(S.templatesStickerCount(pack.stickers.count)).cardText(.note).foregroundStyle(Tone.quiet)
                        }
                        .padding(.top, 14)
                        .padding(.bottom, 6)
                    }
                }
            }
            StickerGrid(
                columns: sought.isEmpty && onArrows ? 5 : 4,
                identity: "\(onArrows)-\(pack?.id ?? "")-\(searching)"
            ) {
                if searching {
                    let found: [(Sticker, StickerPack)] = sought.isEmpty ? [] : packs.flatMap { owner in
                        // The name of a pack finds everything in it.
                        let all = owner.name.localizedCaseInsensitiveContains(sought)
                        return owner.stickers
                            .filter { all || $0.name.localizedCaseInsensitiveContains(sought) }
                            .map { ($0, owner) }
                    }
                    StickerRows(columns: 4, wide: {
                        if found.isEmpty {
                            Text(sought.isEmpty ? S.templatesSearchHint : S.templatesNoneFound)
                                .cardText(.note)
                                .foregroundStyle(Tone.quiet)
                                .padding(.horizontal, 4)
                                .padding(.vertical, 8)
                        }
                    }, tiles: {
                        ForEach(Array(found.enumerated()), id: \.element.0.key) { index, item in
                            let tint = item.1.tintable ? state.arrowTint : 0
                            StickerTile(sticker: item.0, tint: tint, inset: inset(item.1), turn: turnAt(index)) {
                                onSticker(item.0.key, tint)
                            }
                        }
                    })
                } else if onArrows {
                    StickerRows(columns: 5, wide: {
                        // Lines first: arrows to draw, which stretch and bend and keep their heads the same size.
                        VStack(alignment: .leading, spacing: 8) {
                            Text(S.templatesLines).cardText(.label).foregroundStyle(Tone.ink)
                            Tiles(
                                options: LineType.allCases,
                                picked: arrowType,
                                label: \.label,
                                glyph: { context, size, type, color in arrowTypeGlyph(&context, size, type, color) },
                                tileWidth: 64,
                                onPick: onLine
                            )
                        }
                        .padding(.bottom, 8)
                        Text(S.templatesArrowStickers).cardText(.label).foregroundStyle(Tone.ink)
                    }, tiles: {
                        let tint = state.arrowTint
                        ForEach(arrows, id: \.id) { owner in
                            ForEach(Array(owner.stickers.enumerated()), id: \.element.key) { index, sticker in
                                StickerTile(sticker: sticker, tint: tint, inset: inset(owner), turn: turnAt(index)) {
                                    onSticker(sticker.key, tint)
                                }
                            }
                        }
                    })
                } else if let owner = pack {
                    StickerRows(columns: 4, wide: { EmptyView() }, tiles: {
                        ForEach(Array(owner.stickers.enumerated()), id: \.element.key) { index, sticker in
                            StickerTile(sticker: sticker, tint: 0, inset: inset(owner), turn: turnAt(index)) {
                                onSticker(sticker.key, 0)
                            }
                        }
                    })
                }
            }
        }
    }

    @ViewBuilder private func head(onArrows: Bool) -> some View {
        ZStack {
            if searching {
                HStack(spacing: 10) {
                    SearchField(text: $query)
                    HeadButton(icon: .close, label: S.templatesSearchClose) {
                        query = ""
                        searching = false
                    }
                }
            } else {
                Text(onArrows ? S.templatesArrows : S.templatesStickers)
                    .cardText(.title)
                    .foregroundStyle(Tone.ink)
                HStack {
                    // Search looks through the stickers; the arrows are few enough to see at once.
                    if !onArrows {
                        HeadButton(icon: .search, label: S.templatesSearch) { searching = true }
                    }
                    Spacer(minLength: 0)
                    HeadButton(icon: .close, label: S.panelClose, action: dismiss)
                }
            }
        }
        .frame(maxWidth: .infinity)
        .frame(height: 52)
    }

    /// The room left round a sticker's drawing in its tile. A picture brings
    /// its own margin; an arrow is drawn to the edge of its box and needs room made.
    private func inset(_ pack: StickerPack) -> CGFloat { pack.tintable ? 10 : 2 }

    /// How far the sticker at `index` turns when pointed at; neighbours turn opposite ways.
    private func turnAt(_ index: Int) -> Double { index % 2 == 0 ? -7 : 7 }
}

/// The field search is typed in, in the head of the sticker card: a pill
/// with a magnifier before the words, which has the cursor as it appears.
private struct SearchField: View {
    @Binding var text: String
    @FocusState private var focused: Bool

    var body: some View {
        HStack(spacing: 10) {
            IconView(.search, size: 18, color: Tone.quiet)
            ZStack(alignment: .leading) {
                if text.isEmpty {
                    Text(S.templatesSearch).font(BanshoType.body).foregroundStyle(Tone.quiet).lineLimit(1)
                }
                TextField("", text: $text)
                    .font(BanshoType.body)
                    .foregroundStyle(Tone.ink)
                    .tint(Tone.accent)
                    .focused($focused)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .submitLabel(.search)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.horizontal, 16)
        .frame(minHeight: 48)
        .background(Tone.field, in: Capsule())
        .overlay {
            if focused { Capsule().strokeBorder(Tone.accent, lineWidth: 2) }
        }
        .onAppear { focused = true }
    }
}

/// The scrolling list of a card's stickers, which dissolves at an edge where
/// it goes on instead of being cut straight across by the card; where it
/// ends, it ends crisp. A list of its own for each thing shown, so a pack or
/// a group always opens at its top.
private struct StickerGrid<Content: View>: View {
    let columns: Int
    let identity: String
    @ViewBuilder var content: () -> Content
    @State private var canBack = false
    @State private var canOn = false

    private let edge: CGFloat = 28

    var body: some View {
        ScrollView {
            content().padding(.bottom, 16)
        }
        .scrollIndicators(.hidden)
        .id(identity)
        .onScrollGeometryChange(for: [Bool].self) { geometry in
            let offset = geometry.contentOffset.y + geometry.contentInsets.top
            return [offset > 0.5, offset + geometry.containerSize.height < geometry.contentSize.height - 0.5]
        } action: { _, edges in
            canBack = edges[0]
            canOn = edges[1]
        }
        .mask {
            VStack(spacing: 0) {
                LinearGradient(colors: [canBack ? .clear : .black, .black], startPoint: .top, endPoint: .bottom).frame(height: edge)
                Color.black
                LinearGradient(colors: [.black, canOn ? .clear : .black], startPoint: .top, endPoint: .bottom).frame(height: edge)
            }
        }
        .frame(maxHeight: .infinity)
    }
}

/// What a sticker list holds: rows as wide as the list first, then the
/// stickers, `columns` to a row, 6 apart each way.
private struct StickerRows<Wide: View, Tiles: View>: View {
    let columns: Int
    @ViewBuilder var wide: () -> Wide
    @ViewBuilder var tiles: () -> Tiles

    var body: some View {
        LazyVStack(alignment: .leading, spacing: 6) {
            wide()
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 6), count: columns), spacing: 6) {
                tiles()
            }
        }
    }
}

/// A sticker pack to choose: a tile with the pack's cover sticker on it,
/// outlined like the tiles of a tool's settings. The one on show is tinted
/// and ringed in blue.
private struct PackTile: View {
    let pack: StickerPack
    let chosen: Bool
    let action: () -> Void

    var body: some View {
        ZStack {
            if let cover = pack.cover { StickerPicture(key: cover.key).frame(width: 50, height: 50) }
        }
        .frame(maxWidth: .infinity)
        .frame(height: 64)
        .background(chosen ? Tone.accentSoft : Tone.surface, in: RoundedRectangle(cornerRadius: Corners.control))
        .overlay(RoundedRectangle(cornerRadius: Corners.control).strokeBorder(chosen ? Tone.accent : Tone.line, lineWidth: chosen ? 2 : 1))
        .clipShape(RoundedRectangle(cornerRadius: Corners.control))
        .contentShape(RoundedRectangle(cornerRadius: Corners.control))
        .onTapGesture(perform: action)
        .accessibilityElement()
        .accessibilityLabel(S.templatesPack(pack.name))
        .accessibilityAddTraits(chosen ? [.isButton, .isSelected] : .isButton)
    }
}

/// A sticker to choose: its drawing, large, with nothing round it until a
/// pen is pointed at it or a finger is on it, when it sits on a patch of
/// tone and turns a little, as a sticker does when it starts to come off its sheet.
private struct StickerTile: View {
    let sticker: Sticker
    let tint: UInt32
    let inset: CGFloat
    let turn: Double
    let action: () -> Void
    @State private var hovered = false

    var body: some View {
        Button(action: action) { EmptyView() }
            .buttonStyle(PressStyle { pressed in
                let tilt = hovered || pressed ? turn : 0
                return AnyView(
                    Color.clear
                        .aspectRatio(1, contentMode: .fit)
                        .overlay {
                            StickerPicture(key: sticker.key, tint: tint)
                                .padding(inset)
                                .rotationEffect(.degrees(tilt))
                                .animation(.interpolatingSpring(mass: 1, stiffness: 520, damping: 2 * 0.55 * sqrt(520)), value: tilt)
                        }
                        .background(pressed ? Tone.pressed : (hovered ? Tone.field : .clear), in: RoundedRectangle(cornerRadius: tileCorner))
                        .clipShape(RoundedRectangle(cornerRadius: tileCorner))
                        .contentShape(RoundedRectangle(cornerRadius: tileCorner))
                )
            })
            .onHover { hovered = $0 }
            .accessibilityLabel(sticker.name)
    }
}

// MARK: - Paper

/// The paper card: the colour of the page in view, then its ruling, each a
/// tile to choose. It hangs from the paper button in the bar at the top. It
/// is only as tall as what it holds, and stays open while papers are tried,
/// so one can be laid over another.
private struct PaperPanel: View {
    let initial: Paper
    let onPaper: (Paper) -> Void
    /// The paper as tried here; the card is the only thing changing it while it is open.
    @State private var tried: Paper?
    @Environment(\.dismissMenu) private var dismiss

    var body: some View {
        let paper = tried ?? initial
        PickerCard(width: paperCardWidth, height: nil, hanging: true) {
            CardHead(title: S.trayPaper, onClose: dismiss)
            HStack(spacing: 0) {
                Text(S.panelColour).cardText(.label).foregroundStyle(Tone.body)
                    .frame(maxWidth: .infinity, alignment: .leading)
                HStack(spacing: 0) {
                    ForEach(PaperTone.allCases, id: \.self) { tone in
                        Swatch(color: Color(argb: tone.argb), selected: tone == paper.tone, label: tone.label, diameter: 24) {
                            choose(Paper(template: paper.template, tone: tone))
                        }
                    }
                }
            }
            .padding(.top, 6)
            Text(S.paperRuling).cardText(.label).foregroundStyle(Tone.body)
                .padding(.top, 10)
                .padding(.bottom, 10)
            HStack(spacing: 8) {
                ForEach(PaperTemplate.allCases, id: \.self) { template in
                    RulingTile(template: template, tone: paper.tone, chosen: template == paper.template) {
                        choose(Paper(template: template, tone: paper.tone))
                    }
                }
            }
            .padding(.bottom, 18)
        }
    }

    private func choose(_ paper: Paper) {
        tried = paper
        onPaper(paper)
    }
}

/// A ruling to choose: a small sheet in the page's own colour, ruled that way, with its name under it.
private struct RulingTile: View {
    let template: PaperTemplate
    let tone: PaperTone
    let chosen: Bool
    let action: () -> Void

    var body: some View {
        VStack(spacing: 6) {
            Canvas { context, size in
                context.drawPattern(
                    template,
                    in: CGRect(origin: .zero, size: size),
                    rule: Color(argb: tone.rulingArgb),
                    margin: Color(argb: tone.accentRulingArgb)
                )
            }
            .frame(width: 36, height: 46)
            .background(Color(argb: tone.argb), in: RoundedRectangle(cornerRadius: 4))
            .overlay(RoundedRectangle(cornerRadius: 4).strokeBorder(Tone.line, lineWidth: 1))
            Text(template.label)
                .cardText(.tile)
                .foregroundStyle(chosen ? Tone.accentPressed : Tone.body)
                .lineLimit(1)
                .truncationMode(.tail)
        }
        .padding(.top, 10)
        .padding(.bottom, 8)
        .frame(maxWidth: .infinity)
        .background(chosen ? Tone.accentSoft : Tone.surface, in: RoundedRectangle(cornerRadius: Corners.control))
        .overlay(RoundedRectangle(cornerRadius: Corners.control).strokeBorder(chosen ? Tone.accent : Tone.line, lineWidth: chosen ? 2 : 1))
        .contentShape(RoundedRectangle(cornerRadius: Corners.control))
        .onTapGesture(perform: action)
        .accessibilityElement()
        .accessibilityLabel(template.label)
        .accessibilityAddTraits(chosen ? [.isButton, .isSelected] : .isButton)
    }
}

extension PaperTemplate {
    /// The ruling's name, as the paper card and the paper dialog give it.
    var label: String {
        switch self {
        case .blank: S.paperBlank
        case .ruled: S.paperRuled
        case .grid: S.paperGrid
        case .dots: S.paperDots
        case .cornell: S.paperCornell
        }
    }
}

extension PaperTone {
    /// The paper colour's name, as the paper card and the paper dialog give it.
    var label: String {
        switch self {
        case .white: S.toneWhite
        case .ivory: S.toneIvory
        case .mist: S.toneMist
        case .night: S.toneNight
        }
    }
}
