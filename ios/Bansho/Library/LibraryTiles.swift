import BanshoModel
import SwiftUI
import UIKit

// The cards on the shelf, as Android's ui/library/LibraryTiles.kt draws them.
// Every card has the same parts at the same heights, whatever it holds, so
// the grid never goes ragged: a line saying when, two lines kept for the
// name, then a picture of fixed proportions.

enum CardMetrics {
    /// Narrow enough for two cards on a phone, wide enough that a date and a time fit on one line.
    static let minWidth: CGFloat = 172
    /// The space between cards, across and down.
    static let gap: CGFloat = 20
    /// Width over height of the picture under the name.
    static let pictureAspect: CGFloat = 1.62
    static let inset: CGFloat = 14
    /// The air above the line saying when, between it and the name, and between the name and the picture.
    static let factTop: CGFloat = 12
    static let nameTop: CGFloat = 3
    static let pictureTop: CGFloat = 4
    /// The line saying when: 13 point, one line as tall as the face, as Compose sets a single line.
    static let factSize: CGFloat = 13
    static let factLine: CGFloat = 15
    /// The name: 16 over 21, medium, two lines kept for it.
    static let nameSize: CGFloat = 16
    static let nameLine: CGFloat = 21
    /// The menu button beside the name. The name's row is never shorter than this.
    static let menuSize: CGFloat = 48
    /// How far the menu button is raised, so its three dots sit level with the first line of the name.
    static let menuRaise: CGFloat = 13

    /// The height of everything in a card above its picture.
    static let headHeight: CGFloat = factTop + factLine + nameTop + menuSize + pictureTop
    /// The same for the outline of a card on an empty shelf, as Android works it out: from the line
    /// height of the line saying when (17), where a card's own line is as tall as its face (15).
    static let startHeadHeight: CGFloat = factTop + 17 + nameTop + max(nameLine * 2, menuSize) + pictureTop
}

/// The line saying when, and the counts on a folder: 13 point.
private let factFont = Font.system(size: CardMetrics.factSize)

// MARK: - The frame every card shares

/// The face of a card: a line saying when, the name with the menu beside its
/// first line, and a picture below. The shelf and the card in flight both draw it.
struct CardFace<Fact: View, Menu: View, Picture: View>: View {
    let fill: Color
    /// The edge: a hairline, or a ring 2 wide.
    let edge: Color
    var edgeWidth: CGFloat = 1
    let name: String
    let nameColor: UIColor
    @ViewBuilder let fact: () -> Fact
    @ViewBuilder let menu: () -> Menu
    @ViewBuilder let picture: () -> Picture

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 0, content: fact)
                .frame(height: CardMetrics.factLine)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, CardMetrics.inset)
                .padding(.top, CardMetrics.factTop)
            HStack(alignment: .top, spacing: 0) {
                CardName(text: name, color: nameColor)
                    .frame(maxWidth: .infinity)
                    .frame(height: CardMetrics.nameLine * 2)
                menu()
                    .frame(width: CardMetrics.menuSize, height: CardMetrics.menuSize)
                    .offset(y: -CardMetrics.menuRaise)
            }
            .frame(height: max(CardMetrics.nameLine * 2, CardMetrics.menuSize), alignment: .top)
            .padding(.leading, CardMetrics.inset)
            .padding(.top, CardMetrics.nameTop)
            Color.clear.frame(height: CardMetrics.pictureTop)
            Color.clear
                .aspectRatio(CardMetrics.pictureAspect, contentMode: .fit)
                .frame(maxWidth: .infinity)
                .overlay { picture() }
        }
        .background(fill)
        .clipShape(RoundedRectangle(cornerRadius: Corners.card))
        .overlay(RoundedRectangle(cornerRadius: Corners.card).strokeBorder(edge, lineWidth: edgeWidth))
    }
}

/// A card's name: two lines kept for it, a long word broken with a hyphen
/// where the language allows rather than cut wherever the line ends, as
/// Android sets it. SwiftUI's text does not hyphenate, so a label does.
struct CardName: UIViewRepresentable {
    let text: String
    let color: UIColor

    func makeUIView(context: Context) -> TopLabel { TopLabel() }

    func updateUIView(_ view: TopLabel, context: Context) {
        view.set(text: text, color: color)
    }

    func sizeThatFits(_ proposal: ProposedViewSize, uiView: TopLabel, context: Context) -> CGSize? {
        CGSize(width: proposal.width ?? 120, height: CardMetrics.nameLine * 2)
    }
}

/// A label that sits at the top of the room it is given.
final class TopLabel: UIView {
    private let label = UILabel()
    private var shown: (String, UIColor)?

    override init(frame: CGRect) {
        super.init(frame: frame)
        label.numberOfLines = 2
        label.lineBreakMode = .byTruncatingTail
        isUserInteractionEnabled = false
        addSubview(label)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("not from a storyboard") }

    func set(text: String, color: UIColor) {
        if let shown, shown.0 == text, shown.1 == color { return }
        shown = (text, color)
        setNeedsLayout()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        guard let (text, color) = shown else { return }
        let font = UIFont.systemFont(ofSize: CardMetrics.nameSize, weight: .medium)
        let paragraph = NSMutableParagraphStyle()
        // Lines 21 apart, the first starting at the top, as Compose sets them.
        paragraph.lineSpacing = max(0, CardMetrics.nameLine - font.lineHeight)
        // A word too long for a line is broken with a hyphen; a name that fits by words is left whole.
        let longest = text.split(whereSeparator: \.isWhitespace)
            .map { (String($0) as NSString).size(withAttributes: [.font: font]).width }
            .max() ?? 0
        paragraph.hyphenationFactor = longest > bounds.width ? 1 : 0
        paragraph.lineBreakMode = .byTruncatingTail
        label.attributedText = NSAttributedString(string: text, attributes: [
            .font: font,
            .foregroundColor: color,
            .paragraphStyle: paragraph,
        ])
        let fits = label.sizeThatFits(CGSize(width: bounds.width, height: .greatestFiniteMagnitude))
        label.frame = CGRect(x: 0, y: 0, width: bounds.width, height: min(bounds.height, fits.height))
    }
}

/// The frame shared by notebook and folder cards on the shelf: the face, a
/// tap that opens it, the menu, and the hold that carries it. While it is
/// carried it leaves only a dashed outline of where it stood.
struct CardFrame<Fact: View, Picture: View, MenuItems: View>: View {
    let description: String
    var state: String? = nil
    let onClick: () -> Void
    let fill: Color
    let edge: Color
    let name: String
    let nameColor: UIColor
    let menuLabel: String
    let menuTint: Color
    var carry: CardCarry? = nil
    /// A ring drawn round the card in place of its edge, or nil.
    var ring: Color? = nil
    var menuStartsOpen = false
    @ViewBuilder let fact: () -> Fact
    @ViewBuilder let menu: () -> MenuItems
    @ViewBuilder let picture: () -> Picture
    @State private var menuOpen = false
    @State private var frame: CGRect = .zero

    var body: some View {
        let drag = carry?.drag
        let key = carry?.what().key
        let leftBehind = drag != nil && drag?.carried?.key == key
        Button {
            if drag?.swallowsTap == true { return }
            onClick()
        } label: {
            EmptyView()
        }
        .buttonStyle(PressStyle { pressed in
            AnyView(
                CardFace(
                    fill: fill,
                    edge: ring ?? (pressed ? Tone.accent : edge),
                    edgeWidth: ring != nil ? 2 : 1,
                    name: name,
                    nameColor: nameColor,
                    fact: fact,
                    menu: { Color.clear },
                    picture: picture
                )
                .contentShape(RoundedRectangle(cornerRadius: Corners.card))
            )
        })
        .overlay(alignment: .topTrailing) {
            LibraryIconAction(.more, label: menuLabel, tint: menuTint) { menuOpen = true }
                .libraryMenu(isPresented: $menuOpen) { menu() }
                .offset(y: -CardMetrics.menuRaise)
                .padding(.top, CardMetrics.factTop + CardMetrics.factLine + CardMetrics.nameTop)
        }
        .opacity(leftBehind ? 0 : 1)
        .overlay {
            if leftBehind { DashedPlace() }
        }
        .onGeometryChange(for: CGRect.self, of: { $0.frame(in: .named(librarySpace)) }) { new in
            frame = new
            if let drag, let key {
                drag.cardFrames[key] = new
                // Its place on the shelf, for a carried card to fly back to.
                if drag.carried?.key == key { drag.home = new }
            }
        }
        .carriable(carry, frame: frame) { menuOpen = true }
        .accessibilityElement(children: .contain)
        .accessibilityLabel(description)
        .accessibilityValue(state ?? "")
        .onAppear { if menuStartsOpen { menuOpen = true } }
    }
}

/// A place on an empty shelf where the first notebook will stand: the outline
/// of a card, drawn in dashes, that starts one when it is touched. It is
/// exactly the size of the cards that will follow it.
struct StartCard: View {
    let icon: BanshoIcon
    let label: String
    let action: () -> Void

    var body: some View {
        Button(action: action) { EmptyView() }
            .buttonStyle(PressStyle { pressed in
                AnyView(
                    ZStack {
                        // Holds the tile to the height of a real card at any width.
                        VStack(spacing: 0) {
                            Color.clear.frame(height: CardMetrics.startHeadHeight)
                            Color.clear.aspectRatio(CardMetrics.pictureAspect, contentMode: .fit)
                        }
                        VStack(spacing: 10) {
                            IconView(icon, size: 28, color: Tone.accent)
                            Text(label)
                                .font(.system(size: CardMetrics.nameSize, weight: .medium))
                                .foregroundStyle(Tone.ink)
                                .multilineTextAlignment(.center)
                                .lineLimit(2)
                        }
                        .padding(.horizontal, CardMetrics.inset)
                    }
                    .frame(maxWidth: .infinity)
                    .background(pressed ? Tone.field : .clear, in: RoundedRectangle(cornerRadius: Corners.card))
                    .overlay(DashedPlace(color: pressed ? Tone.accent : Tone.dashes))
                    .contentShape(RoundedRectangle(cornerRadius: Corners.card))
                )
            })
            .accessibilityLabel(label)
    }
}

// MARK: - Notebooks

/// A notebook: when it was last written in, its name, and the top of its first page.
struct NotebookCard<MenuItems: View>: View {
    let item: NotebookSummary
    let inTrash: Bool
    var firstPage: ((String) -> AnyView?)? = nil
    let onOpen: () -> Void
    var carry: CardCarry? = nil
    var menuStartsOpen = false
    @ViewBuilder let menu: () -> MenuItems

    var body: some View {
        let notebook = item.notebook
        let favourite = notebook.favorite && !inTrash
        let pages = S.libraryPageCount(item.pageCount)
        CardFrame(
            description: notebook.title,
            // How long it runs is not drawn on the card; a screen reader still says it.
            state: favourite ? "\(pages), \(S.libraryFavouriteMark)" : pages,
            onClick: onOpen,
            fill: Tone.surface,
            edge: Tone.line,
            name: notebook.title,
            nameColor: UIColor(Tone.ink),
            menuLabel: S.notebookMenu(notebook.title),
            menuTint: Tone.quiet,
            carry: carry,
            menuStartsOpen: menuStartsOpen,
            fact: { NotebookFact(item: item, inTrash: inTrash) },
            menu: menu,
            picture: { NotebookPicture(item: item, firstPage: firstPage) }
        )
    }
}

/// The notebook card as it flies, drawn without its controls.
struct NotebookFace: View {
    let item: NotebookSummary
    var firstPage: ((String) -> AnyView?)? = nil

    var body: some View {
        CardFace(
            fill: Tone.surface,
            edge: Tone.line,
            name: item.notebook.title,
            nameColor: UIColor(Tone.ink),
            fact: { NotebookFact(item: item, inTrash: false) },
            menu: { IconView(.more, size: 24, color: Tone.quiet) },
            picture: { NotebookPicture(item: item, firstPage: firstPage) }
        )
    }
}

/// When the notebook was last written in, trailed by one mark in its own
/// colour: a dot, or a star once it is a favourite.
private struct NotebookFact: View {
    let item: NotebookSummary
    let inTrash: Bool

    var body: some View {
        let notebook = item.notebook
        let mark = coverColors[floorMod(notebook.cover, coverColors.count)]
        let time = inTrash ? (notebook.trashedAt ?? item.contentAt) : item.contentAt
        HStack(spacing: 0) {
            TimelineView(.everyMinute) { timeline in
                Text(describeTime(time, now: timeline.date))
                    .font(factFont)
                    .foregroundStyle(Tone.quiet)
                    .lineLimit(1)
            }
            .layoutPriority(1)
            Color.clear.frame(width: 7, height: 1)
            if notebook.favorite && !inTrash {
                IconView(.starFilled, size: 13, color: mark)
            } else {
                Circle().fill(mark).frame(width: 7, height: 7)
            }
            Spacer(minLength: 0)
        }
    }
}

/// The top of the notebook's first page, on its own paper, under a hairline.
/// The ink comes from `firstPage`, laid out at the page's own size in points.
struct NotebookPicture: View {
    let item: NotebookSummary
    var firstPage: ((String) -> AnyView?)? = nil
    @Environment(\.displayScale) private var displayScale

    var body: some View {
        let notebook = item.notebook
        GeometryReader { box in
            let page = CGSize(width: CGFloat(notebook.pageSize.width), height: CGFloat(notebook.pageSize.height))
            // Filled across and kept to the top, as a cover picture is cropped.
            let scale = max(box.size.width / page.width, box.size.height / page.height)
            let left = (box.size.width - page.width * scale) / 2
            ZStack(alignment: .topLeading) {
                Color(argb: notebook.paper.tone.argb)
                Canvas { context, _ in
                    context.translateBy(x: left, y: 0)
                    context.scaleBy(x: scale, y: scale)
                    context.withCGContext { cg in
                        PagePainter.drawBackground(cg, size: notebook.pageSize, paper: notebook.paper, scale: scale, pixel: 1 / displayScale)
                    }
                }
                if let ink = firstPage?(notebook.id) {
                    ink
                        .frame(width: page.width, height: page.height)
                        .scaleEffect(scale, anchor: .topLeading)
                        .offset(x: left)
                }
                Tone.line.frame(height: 1)
            }
            .clipped()
        }
    }
}

// MARK: - Folders

/// A folder's colours: the card, the board at the folder's back, its front
/// from top to foot, and an ink of the same hue dark enough to read on all of them.
struct FolderTint: Equatable {
    let card: Color
    let back: Color
    let front: Color
    let frontFoot: Color
    let ink: Color

    init(_ card: UInt32, _ back: UInt32, _ front: UInt32, _ frontFoot: UInt32, _ ink: UInt32) {
        self.card = Color(argb: card)
        self.back = Color(argb: back)
        self.front = Color(argb: front)
        self.frontFoot = Color(argb: frontFoot)
        self.ink = Color(argb: ink)
    }
}

/// The folder colours. A folder stores its colour as a place in this list, so
/// a colour is never moved or taken out, only added at the end.
let folderTints: [FolderTint] = [
    // Sky, leaf, amber, coral, lagoon: the five a folder nobody has painted can get.
    FolderTint(0xFF7A_AEFF, 0xFF5F_96F2, 0xFFA9_CAFF, 0xFF9B_C0FF, 0xFF0A_2A66),
    FolderTint(0xFF7F_D28B, 0xFF62_BD70, 0xFFA8_E5B0, 0xFF9A_DDA3, 0xFF0D_3A18),
    FolderTint(0xFFFF_C35F, 0xFFF3_AB3C, 0xFFFF_D98F, 0xFFFF_D07C, 0xFF47_2C00),
    FolderTint(0xFFFF_9E8C, 0xFFF2_8571, 0xFFFF_BDB0, 0xFFFF_B1A2, 0xFF5A_1507),
    FolderTint(0xFF61_D0C3, 0xFF45_BBAD, 0xFF92_E2D8, 0xFF83_DBD0, 0xFF05_3F39),
    // Rose, plum and graphite, for painting by hand.
    FolderTint(0xFFF5_9AC0, 0xFFE7_7FAC, 0xFFFA_C1DA, 0xFFF7_B3D0, 0xFF5C_0F33),
    FolderTint(0xFFB9_A3F2, 0xFFA0_88E8, 0xFFD5_C8F8, 0xFFCB_BDF6, 0xFF2D_1763),
    FolderTint(0xFFB6_BCC6, 0xFF9C_A3AF, 0xFFD4_D8DE, 0xFFC8_CDD5, 0xFF1E_232B),
]

/// How many of the colours a folder nobody has painted can get: the five there were before painting.
private let unpaintedTints = 5

/// The place in `folderTints` of the colour a folder is drawn in.
func folderTintIndex(_ folder: Folder) -> Int {
    folderTints.indices.contains(folder.colour) ? folder.colour : floorMod(Int(javaHash(folder.id)), unpaintedTints)
}

extension Folder {
    var tint: FolderTint { folderTints[folderTintIndex(self)] }
}

/// The order the folder colours are offered in: once round the colour wheel, then grey.
let folderColourOrder = [3, 2, 1, 4, 0, 6, 5, 7]

/// A folder: a card in a colour of its own, with a file folder standing in
/// its foot and what it holds written on the folder's front.
struct FolderCard<MenuItems: View>: View {
    let item: FolderItem
    let onOpen: () -> Void
    var carry: CardCarry? = nil
    var menuStartsOpen = false
    @ViewBuilder let menu: () -> MenuItems
    @State private var gulp: CGFloat = 1

    var body: some View {
        let tint = item.folder.tint
        let drag = carry?.drag
        let targetKey = folderTargetKey(item.id)
        let awaited = drag?.over == targetKey
        // Something carried over it: the folder leans in and opens its mouth.
        let open: CGFloat = awaited ? 1 : 0
        let landed = drag?.landings[targetKey] ?? 0
        CardFrame(
            description: item.folder.name,
            onClick: onOpen,
            fill: tint.card,
            edge: tint.card,
            name: item.folder.name,
            nameColor: UIColor(tint.ink),
            menuLabel: S.folderMenu(item.folder.name),
            menuTint: tint.ink,
            carry: carry,
            ring: awaited ? tint.ink.opacity(0.55) : nil,
            menuStartsOpen: menuStartsOpen,
            fact: { FolderFact(item: item) },
            menu: menu,
            picture: { FolderPicture(item: item, open: open) }
        )
        .dropTarget(drag, key: targetKey, folderId: item.id, clipped: true)
        .scaleEffect((1 + 0.045 * open) * gulp)
        .animation(composeSpring(0.62, 420), value: awaited)
        .onChange(of: landed) { _, count in
            // Something landed in it: it gulps.
            guard count > 0 else { return }
            withAnimation(fastOutSlowIn(110)) { gulp = 1.07 } completion: {
                withAnimation(composeSpring(0.42, 520)) { gulp = 1 }
            }
        }
    }
}

/// The folder card as it flies, drawn without its controls.
struct FolderFace: View {
    let item: FolderItem

    var body: some View {
        let tint = item.folder.tint
        CardFace(
            fill: tint.card,
            edge: tint.card,
            name: item.folder.name,
            nameColor: UIColor(tint.ink),
            fact: { FolderFact(item: item) },
            menu: { IconView(.more, size: 24, color: tint.ink) },
            picture: { FolderPicture(item: item, open: 0) }
        )
    }
}

private struct FolderFact: View {
    let item: FolderItem

    var body: some View {
        HStack(spacing: 0) {
            TimelineView(.everyMinute) { timeline in
                Text(describeTime(item.changedAt, now: timeline.date))
                    .font(factFont)
                    // Thinned only a little: on the deepest of the folder colours it must still read with ease.
                    .foregroundStyle(item.folder.tint.ink.opacity(0.88))
                    .lineLimit(1)
            }
            Spacer(minLength: 0)
        }
    }
}

/// The file folder in the foot of the card, and what it holds written on its front.
private struct FolderPicture: View {
    let item: FolderItem
    let open: CGFloat

    var body: some View {
        let tint = item.folder.tint
        let holds = item.notebookCount > 0 || item.folderCount > 0
        ZStack(alignment: .bottomLeading) {
            FolderArt(tint: tint, holdsSomething: holds, open: open)
            VStack(alignment: .leading, spacing: 0) {
                if item.notebookCount > 0 { countLine(S.libraryNotebookCount(item.notebookCount), tint) }
                if item.folderCount > 0 { countLine(S.libraryFolderCount(item.folderCount), tint) }
                if !holds { countLine(S.folderEmpty, tint) }
            }
            .padding(.horizontal, CardMetrics.inset)
            .padding(.bottom, 12)
        }
    }

    private func countLine(_ text: String, _ tint: FolderTint) -> some View {
        Text(text)
            .font(factFont)
            .foregroundStyle(tint.ink)
            .lineLimit(1)
            .frame(height: CardMetrics.factLine)
    }
}

/// A file folder seen from the front, standing in the foot of its card: the
/// back board with its tab, sheets showing over it when the folder holds
/// something, and the front board, whose upper edge catches a little light.
/// `open`, 0 to 1, is how far it opens its mouth for something carried over
/// it: the front board drops and the sheets rise.
struct FolderArt: View, Animatable {
    let tint: FolderTint
    let holdsSomething: Bool
    var open: CGFloat

    nonisolated var animatableData: CGFloat {
        get { open }
        set { open = newValue }
    }

    var body: some View {
        let open = open
        let tint = tint
        let shows = holdsSomething || open > 0.01
        Canvas { context, size in
            let w = size.width
            let h = size.height
            let round: CGFloat = 12
            let tabTop: CGFloat = 2
            let tabWidth = w * 0.38
            let slope: CGFloat = 22
            // The upper edge of the back board, right of the tab, and of the front board below it.
            let shoulder = tabTop + 15
            let lip = shoulder + 13 + 9 * open
            let rise = 7 * open

            var back = Path()
            back.move(to: CGPoint(x: 0, y: h))
            back.addLine(to: CGPoint(x: 0, y: tabTop + round))
            back.addQuadCurve(to: CGPoint(x: round, y: tabTop), control: CGPoint(x: 0, y: tabTop))
            back.addLine(to: CGPoint(x: tabWidth, y: tabTop))
            back.addCurve(
                to: CGPoint(x: tabWidth + slope, y: shoulder),
                control1: CGPoint(x: tabWidth + slope * 0.5, y: tabTop),
                control2: CGPoint(x: tabWidth + slope * 0.5, y: shoulder)
            )
            back.addLine(to: CGPoint(x: w - round, y: shoulder))
            back.addQuadCurve(to: CGPoint(x: w, y: shoulder + round), control: CGPoint(x: w, y: shoulder))
            back.addLine(to: CGPoint(x: w, y: h))
            back.closeSubpath()
            context.fill(back, with: .color(tint.back))

            if shows {
                // Two sheets standing in the folder, the one behind a little askew. Both run on down behind the front.
                let left = tabWidth + slope + 2
                let sheet = CGSize(width: w - 10 - left, height: lip - shoulder + 16)
                let pivot = CGPoint(x: w - 10, y: lip)
                var behind = context
                behind.translateBy(x: pivot.x, y: pivot.y)
                behind.rotate(by: .degrees(Double(-3 - 4 * open)))
                behind.translateBy(x: -pivot.x, y: -pivot.y)
                behind.fill(
                    Path(roundedRect: CGRect(origin: CGPoint(x: left, y: shoulder - 11 - rise), size: sheet), cornerRadius: 5),
                    with: .color(.white.opacity(0.62))
                )
                context.fill(
                    Path(roundedRect: CGRect(origin: CGPoint(x: left, y: shoulder - 7 - rise * 0.6), size: sheet), cornerRadius: 5),
                    with: .color(.white)
                )
            }

            var front = Path()
            front.move(to: CGPoint(x: 0, y: h))
            front.addLine(to: CGPoint(x: 0, y: lip + round))
            front.addQuadCurve(to: CGPoint(x: round, y: lip), control: CGPoint(x: 0, y: lip))
            front.addLine(to: CGPoint(x: w - round, y: lip))
            front.addQuadCurve(to: CGPoint(x: w, y: lip + round), control: CGPoint(x: w, y: lip))
            front.addLine(to: CGPoint(x: w, y: h))
            front.closeSubpath()
            context.fill(
                front,
                with: .linearGradient(
                    Gradient(colors: [tint.front, tint.frontFoot]),
                    startPoint: CGPoint(x: 0, y: lip),
                    endPoint: CGPoint(x: 0, y: h)
                )
            )
            // Where the front board's upper edge catches the light.
            var glint = Path()
            glint.move(to: CGPoint(x: round, y: lip + 1))
            glint.addLine(to: CGPoint(x: w - round, y: lip + 1))
            context.stroke(glint, with: .color(.white.opacity(0.5)), style: StrokeStyle(lineWidth: 1.5, lineCap: .round))
        }
    }
}

// MARK: - Time

/// A moment the way a person would say it: "Today, 5:57 PM", "Yesterday,
/// 9:02 PM", then the day and month with the time, and in any other year the
/// date alone. The words and their order come from the system, so they follow
/// the reader's language and clock.
func describeTime(_ millis: Int64, now: Date = Date()) -> String {
    let time = Date(timeIntervalSince1970: Double(millis) / 1000)
    let calendar = Calendar.current
    let clock = DateFormatter.localizedString(from: time, dateStyle: .none, timeStyle: .short)
    let yesterday = calendar.date(byAdding: .day, value: -1, to: now) ?? now
    let day: String
    if calendar.isDate(time, inSameDayAs: now) || calendar.isDate(time, inSameDayAs: yesterday) {
        day = TimeWords.relative.string(from: time)
    } else if calendar.component(.year, from: time) == calendar.component(.year, from: now) {
        day = TimeWords.dayAndMonth.string(from: time)
    } else {
        return TimeWords.fullDate.string(from: time)
    }
    return S.libraryDayAndTime(day, clock)
}

private enum TimeWords {
    static let relative: DateFormatter = {
        let formatter = DateFormatter()
        formatter.dateStyle = .medium
        formatter.timeStyle = .none
        formatter.doesRelativeDateFormatting = true
        return formatter
    }()

    static let dayAndMonth: DateFormatter = {
        let formatter = DateFormatter()
        formatter.setLocalizedDateFormatFromTemplate("MMMd")
        return formatter
    }()

    static let fullDate: DateFormatter = {
        let formatter = DateFormatter()
        formatter.setLocalizedDateFormatFromTemplate("yMMMd")
        return formatter
    }()
}

/// Human names for the paper tones and patterns, shared by the dialogs.
extension PaperTone {
    var label: String {
        switch self {
        case .white: S.toneWhite
        case .ivory: S.toneIvory
        case .mist: S.toneMist
        case .night: S.toneNight
        }
    }
}

extension PaperTemplate {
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
