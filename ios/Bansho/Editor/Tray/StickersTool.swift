import SwiftUI
import UIKit

/// What the sticker card was last showing, so that it opens where it was
/// left, and the colour arrows are placed in. Android's `StickerPanelState`.
@MainActor
@Observable
final class StickerPanelState {
    var group: String
    var pack: String
    var arrowTint: UInt32

    /// The names the two groups go by when one is remembered or asked for.
    static let stickers = "stickers"
    static let arrows = "arrows"

    init(group: String = "", pack: String = "", arrowTint: UInt32 = Defaults.inkBlue) {
        self.group = group
        self.pack = pack
        self.arrowTint = arrowTint
    }
}

/// Which of the two sticker cards: the stickers or the arrows.
enum StickerGroup: Sendable {
    case stickers
    case arrows
}

/// Where the sticker and the arrow stand, each in a slot of its own, in units
/// measured from the middle of its slot. Like every tool in the tray they
/// stand with their lower ends below its edge, and rise a little when pointed at.
enum StickerStand {
    enum Which: Hashable { case face, arrow }

    /// The width of each one's slot. With where each stands in it, they keep
    /// the gaps even: about ten points from the table before the sticker,
    /// between the sticker and the arrow, and from the arrow to the tray's end.
    static func width(_ which: Which) -> CGFloat { which == .face ? 85 : 59 }

    // The sticker is a pig drawn in the middle of a square, looking over an edge of its own
    // that lies 78 parts in 100 down the square. That edge is kept under the tray's.
    private static let faceSide: CGFloat = 80
    private static let faceX: CGFloat = 1
    private static let faceTop: CGFloat = -22
    private static let arrowSide: CGFloat = 42
    private static let arrowX: CGFloat = -2
    private static let arrowTop: CGFloat = -4

    /// How far either rises when it is pointed at, or while its card is open.
    private static let rise: CGFloat = 8

    static func side(_ which: Which) -> CGFloat { which == .face ? faceSide : arrowSide }
    static func left(_ which: Which) -> CGFloat { which == .face ? faceX - faceSide / 2 : arrowX - arrowSide / 2 }
    static func top(_ which: Which, lift: CGFloat) -> CGFloat { (which == .face ? faceTop : arrowTop) - rise * lift }
}

/// The two stickers that stand for all the others wherever the app needs a
/// small picture of "stickers" or of "arrows": on the tray and in its card.
enum StickerMarks {
    /// A pig drawn looking over an edge, which is how it stands in the tray: looking over the tray's own.
    static let face = "cheeky-piggies/love-blows"
    static let arrow = "arrows/arrow-28"
}

/// The sticker or the arrow, standing in its own slot of the tray, shown as a
/// sticker cut from its sheet. It is not a tool to hold: touching it opens its
/// card. It rises when a pen points at it, a finger presses it, or its card is
/// open, and the arrow while arrows are drawn. The arrow is drawn in the
/// colour arrows are placed in, the way a pen in the tray shows its ink.
struct StickersTool: View {
    let which: StickerStand.Which
    let open: Bool
    var holding: Bool = false
    let arrowTint: UInt32
    let action: () -> Void
    @State private var hovered = false
    @Environment(\.displayScale) private var displayScale

    var body: some View {
        let cut = DieCuts.cut(which: which, tint: which == .arrow ? arrowTint : 0, scale: displayScale * TrayMetrics.scale)
        Button(action: action) { EmptyView() }
            .buttonStyle(PressStyle { pressed in
                let lift: CGFloat = open || holding || pressed || hovered ? 1 : 0
                return AnyView(
                    ZStack {
                        SlotShade(amount: open ? 1 : 0)
                        GeometryReader { box in
                            if let cut {
                                let left = box.size.width / 2 + StickerStand.left(which) - cut.margin
                                let top = box.size.height / 2 + StickerStand.top(which, lift: lift) - cut.margin
                                Image(decorative: cut.image, scale: displayScale * TrayMetrics.scale)
                                    .position(x: left.rounded() + cut.size / 2, y: top + cut.size / 2)
                                    .animation(TrayMetrics.stand, value: lift)
                            }
                        }
                    }
                    .frame(width: StickerStand.width(which), height: TrayMetrics.height)
                    .contentShape(Rectangle())
                )
            })
            .onHover { hovered = $0 }
            .accessibilityLabel(which == .face ? S.trayStickers : S.trayArrows)
            .accessibilityAddTraits(open ? .isSelected : [])
    }
}

/// A drawing made into a sticker, with the room its border and shadow take on every side.
struct DieCut {
    let image: CGImage
    /// Room on every side, in points.
    let margin: CGFloat
    /// The whole image's side, in points.
    let size: CGFloat
}

/// The sticker and the arrow as stickers cut from their sheet: the drawing
/// itself, on a white sheet that follows its outline a little way out, with a
/// soft shadow falling straight down from the sheet. Each is made once for
/// the size it stands at, and kept: it is a few milliseconds' work, so the
/// tray is whole from its first frame.
@MainActor
enum DieCuts {
    private static var made: [String: DieCut] = [:]

    private static let border: CGFloat = 2.5
    private static let shadowBlur: CGFloat = 3.5
    private static let shadowDrop: CGFloat = 1.5
    private static let shadowColor = UIColor(argb: 0x3810_1828)

    static func cut(which: StickerStand.Which, tint: UInt32, scale: CGFloat) -> DieCut? {
        let key = "\(which)-\(tint)-\(scale)"
        if let done = made[key] { return done }
        let sticker = which == .face ? StickerMarks.face : StickerMarks.arrow
        guard let art = StickerShelf.shared.art(sticker, tint: tint) else { return nil }
        let side = StickerStand.side(which)
        let margin = ceil(border + shadowBlur + shadowDrop) + 1
        let extent = side + margin * 2
        let fit = min(side / CGFloat(art.width), side / CGFloat(art.height))
        let drawn = CGSize(width: CGFloat(art.width) * fit, height: CGFloat(art.height) * fit)
        let place = CGRect(x: margin + (side - drawn.width) / 2, y: margin + (side - drawn.height) / 2, width: drawn.width, height: drawn.height)

        let format = UIGraphicsImageRendererFormat()
        format.scale = scale
        format.opaque = false
        let canvas = CGSize(width: extent, height: extent)
        let drawing = UIGraphicsImageRenderer(size: canvas, format: format).image { context in
            art.draw(in: context.cgContext, rect: place)
        }
        // The sheet: the drawing's own outline in white, stamped round a small circle so that it grows by the border.
        let sheet = UIGraphicsImageRenderer(size: canvas, format: format).image { context in
            let cg = context.cgContext
            let stamps = 28
            for stamp in 0...stamps {
                let angle = 2 * Double.pi * Double(stamp) / Double(stamps)
                let offset = stamp == stamps ? CGPoint.zero : CGPoint(x: cos(angle) * border, y: sin(angle) * border)
                cg.beginTransparencyLayer(auxiliaryInfo: nil)
                drawing.draw(at: offset)
                cg.setBlendMode(.sourceIn)
                cg.setFillColor(UIColor.white.cgColor)
                cg.fill(CGRect(origin: .zero, size: canvas))
                cg.endTransparencyLayer()
            }
        }
        let result = UIGraphicsImageRenderer(size: canvas, format: format).image { context in
            let cg = context.cgContext
            // The shadow: the sheet's outline, blurred and let fall. Core Graphics' blur is twice Android's sigma.
            cg.saveGState()
            cg.setShadow(offset: CGSize(width: 0, height: shadowDrop), blur: androidBlur(shadowBlur) * 2, color: shadowColor.cgColor)
            sheet.draw(at: .zero)
            cg.restoreGState()
            sheet.draw(at: .zero)
            drawing.draw(at: .zero)
        }
        guard let image = result.cgImage else { return nil }
        let cut = DieCut(image: image, margin: margin, size: extent)
        made[key] = cut
        return cut
    }
}
