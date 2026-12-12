import BanshoModel
import SwiftUI

/// Where the selection bar stands: beside the selection, never over the bars
/// at the top or the tray at the foot, and over as little of the selection as
/// can be. The spots are tried in order (above it, below it, to its right, to
/// its left, then along the top and the foot of the room there is); the first
/// that covers none of it wins, or, when every spot covers some, the one that
/// covers least. When even that covers most of the bar's own room, the
/// selection fills the screen and the bar stands at the top, where it is
/// looked for. Android's `selectionBarSpot`, line for line.
func selectionBarSpot(selection: CGRect, bar: CGSize, canvas: CGSize, topLimit: CGFloat, bottomLimit: CGFloat, margin: CGFloat) -> CGPoint {
    let centredX = (selection.minX + (selection.width - bar.width) / 2).rounded(.towardZero)
    let rightX = selection.maxX + margin
    let leftX = selection.minX - margin - bar.width
    let aboveY = selection.minY - bar.height - margin
    let belowY = selection.maxY + margin
    let middleY = (selection.minY + (selection.height - bar.height) / 2).rounded(.towardZero)
    let footY = bottomLimit - bar.height
    let spots: [(CGFloat, CGFloat)] = [
        (centredX, aboveY), (centredX, belowY), (rightX, middleY), (leftX, middleY),
        (rightX, topLimit), (leftX, topLimit), (rightX, footY), (leftX, footY),
        (centredX, topLimit), (centredX, footY),
    ]
    let maxX = max(canvas.width - bar.width - margin, margin)
    let maxY = max(footY, topLimit)
    func clamp(_ v: CGFloat, _ low: CGFloat, _ high: CGFloat) -> CGFloat { min(max(v, low), high) }
    var best = CGPoint(x: clamp(centredX, margin, maxX), y: topLimit)
    var least = CGFloat.greatestFiniteMagnitude
    for (x, y) in spots {
        let spot = CGPoint(x: clamp(x, margin, maxX), y: clamp(y, topLimit, maxY))
        let covered = overlap(selection, CGRect(origin: spot, size: bar))
        if covered < least {
            least = covered
            best = spot
            if covered == 0 { break }
        }
    }
    let room = bar.width * bar.height
    return least * 2 > room ? CGPoint(x: clamp(centredX, margin, maxX), y: topLimit) : best
}

private func overlap(_ a: CGRect, _ b: CGRect) -> CGFloat {
    let width = min(a.maxX, b.maxX) - max(a.minX, b.minX)
    let height = min(a.maxY, b.maxY) - max(a.minY, b.minY)
    return width <= 0 || height <= 0 ? 0 : width * height
}

/// Where a card about a selection goes in a window: beside the selection,
/// never over it, so what is being changed stays in view. To its right when
/// the card fits there, else to its left; when neither side has the room, on
/// the roomier side against the window's edge. Level with the selection's
/// top, moved up or down as far as needed to stay in the window.
func besideSelection(window: CGSize, selection: CGRect, card: CGSize, margin: CGFloat, gap: CGFloat) -> CGPoint {
    let roomRight = window.width - margin - selection.maxX
    let roomLeft = selection.minX - margin
    let x: CGFloat
    if roomRight >= card.width + gap {
        x = selection.maxX + gap
    } else if roomLeft >= card.width + gap {
        x = selection.minX - gap - card.width
    } else if roomRight >= roomLeft {
        x = window.width - margin - card.width
    } else {
        x = margin
    }
    let y = min(max(selection.minY, margin), max(window.height - margin - card.height, margin))
    return CGPoint(x: max(x, 0), y: y)
}

/// The cards that open from the selection bar.
enum SelectionCard { case style, colour, fill, arrange, link, table, font }

/// Actions for what is selected, as icons, placed beside the selection
/// without covering it, and between the bars at the top and the tray at the
/// foot. Boxes of words add their own: font, letter size, bold, italic,
/// underline, strike-through and alignment.
struct SelectionBar: View {
    let selection: SelectionInfo
    let canvas: CGSize
    @Bindable var editor: EditorModel
    var topReserve: CGFloat = 0
    var bottomReserve: CGFloat = 0
    @State private var size: CGSize = .zero
    /// Which of the bar's cards is open, if any. Each opens beside the selection, never over it.
    @State private var open: SelectionCard? = nil

    var body: some View {
        let margin: CGFloat = 10
        let spot = selectionBarSpot(
            selection: selection.box,
            bar: size,
            canvas: canvas,
            topLimit: topReserve + margin,
            bottomLimit: canvas.height - bottomReserve - margin,
            margin: margin
        )
        bar
            .fixedSize()
            .onGeometryChange(for: CGSize.self, of: { $0.size }) { size = $0 }
            .selectionCards(open: $open, selection: selection, editor: editor, placement: cardPlacement(margin: margin))
            .offset(x: spot.x, y: spot.y)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .opacity(size == .zero ? 0.001 : 1)
            .task { if let card = await PanelScenes.selectionCard() { open = card } }
    }

    /// Cards stand beside the selection, which is in the canvas; the canvas's
    /// corner is the bar's place less where the bar stands on it.
    private func cardPlacement(margin: CGFloat) -> PopupPlacement {
        let selectionBox = selection.box
        let spot = selectionBarSpot(
            selection: selectionBox, bar: size, canvas: canvas,
            topLimit: topReserve + margin, bottomLimit: canvas.height - bottomReserve - margin, margin: margin
        )
        return { anchor, window, card in
            let origin = CGPoint(x: anchor.minX - spot.x, y: anchor.minY - spot.y)
            let chosen = selectionBox.offsetBy(dx: origin.x, dy: origin.y)
            // The card pads itself by 12 for its shadow.
            let placed = besideSelection(window: window, selection: chosen, card: CGSize(width: card.width - 24, height: card.height - 24), margin: margin, gap: 14)
            return CGPoint(x: placed.x - 12, y: placed.y - 12)
        }
    }

    private var bar: some View {
        HStack(spacing: 0) {
            if let words = selection.words {
                BarButton(icon: .font, label: S.textFont) { open = .font }
                SizeStepper(points: words.fontSize) { editor.restyleWords(.size($0)) }
                BarRule()
                BarButton(icon: .bold, label: S.textBold, active: words.look.bold) { editor.restyleWords(.bold(!words.look.bold)) }
                BarButton(icon: .italic, label: S.textItalic, active: words.look.italic) { editor.restyleWords(.italic(!words.look.italic)) }
                BarButton(icon: .underline, label: S.textUnderline, active: words.look.underline) { editor.restyleWords(.underline(!words.look.underline)) }
                BarButton(icon: .strike, label: S.textStrike, active: words.look.strike) { editor.restyleWords(.strike(!words.look.strike)) }
                // One button for where the lines stand: each touch moves to the next of start, centre and end.
                let aligns = TextAlign.allCases
                let next = aligns[(aligns.firstIndex(of: words.look.align)! + 1) % aligns.count]
                BarButton(
                    icon: words.look.align == .start ? .alignStart : (words.look.align == .center ? .alignCenter : .alignEnd),
                    label: words.look.align == .start ? S.textAlignStart : (words.look.align == .center ? S.textAlignCenter : S.textAlignEnd)
                ) { editor.restyleWords(.align(next)) }
                BarRule()
            }
            // Shapes and lines have a look of their own to change, as their tools offer.
            if selection.look != nil { BarButton(icon: .tune, label: S.selectionStyle) { open = .style } }
            // A shape's fill, a touch away as its outline's colour is, not only inside its style.
            if selection.look?.boxes == true { BarButton(icon: .fill, label: S.selectionFill) { open = .fill } }
            // Colour is for ink and line art. With only pictures in hand there is nothing it could change.
            if selection.canRecolour { BarButton(icon: .colour, label: S.selectionColour) { open = .colour } }
            if selection.table != nil { BarButton(icon: .table, label: S.selectionTable) { open = .table } }
            BarButton(icon: .link, label: S.selectionLink, active: selection.link != nil) { open = .link }
            BarButton(icon: .toFront, label: S.selectionArrange) { open = .arrange }
            BarButton(icon: .copy, label: S.selectionDuplicate, action: editor.duplicateSelection)
            BarButton(icon: .trash, label: S.selectionDelete, tint: Tone.danger, action: editor.deleteSelection)
            BarRule()
            BarButton(icon: .check, label: S.selectionDone, tint: Tone.accent, action: editor.clearSelection)
        }
        .padding(4)
        .background(
            RoundedRectangle(cornerRadius: Corners.control).fill(Tone.surface)
                .shadow(color: Tone.shadow, radius: androidBlur(12), x: 0, y: 4)
        )
        .overlay(RoundedRectangle(cornerRadius: Corners.control).strokeBorder(Tone.line.opacity(0.7), lineWidth: 1))
    }
}

/// A button of the selection bar: an icon alone, 40 square, named for a
/// screen reader and in a tip. A toggle that is on sits on a patch of the
/// accent's tint.
struct BarButton: View {
    let icon: BanshoIcon
    let label: String
    var active: Bool = false
    var tint: Color = Tone.ink
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            IconView(icon, size: 22, color: active ? Tone.accent : tint)
                .frame(width: 40, height: 40)
                .background(active ? Tone.accentSoft : .clear, in: RoundedRectangle(cornerRadius: Corners.control))
                .contentShape(RoundedRectangle(cornerRadius: Corners.control))
        }
        .buttonStyle(.plain)
        .help(label)
        .accessibilityLabel(label)
        .accessibilityAddTraits(active ? .isSelected : [])
    }
}

/// The letter size of the words selected, in whole points, a point less or more a touch.
private struct SizeStepper: View {
    let points: Float
    let onSize: (Float) -> Void

    var body: some View {
        let whole = Int(points.rounded())
        HStack(spacing: 0) {
            BarButton(icon: .minus, label: S.textSizeSmaller) { onSize(Float(whole - 1)) }
            Text("\(whole)")
                .font(BanshoType.action)
                .foregroundStyle(Tone.ink)
                .frame(width: 32)
                .accessibilityLabel("\(whole) pt")
            BarButton(icon: .plus, label: S.textSizeLarger) { onSize(Float(whole + 1)) }
        }
    }
}
