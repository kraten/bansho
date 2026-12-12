#if DEBUG
import BanshoModel
import SwiftUI

/// The tray's drawings for checking against Android's renders
/// (`editor-pen.png`, `editor-tray-hover.png`, `editor-panel-paper.png`):
/// first in a tray laid out as ToolTray.kt lays it out, at rest, raised and by
/// night; then three times their size; then the paper patterns as the paper
/// card's ruling tiles show them.
struct TrayArtGallery: View {
    private let black = Color(argb: 0xFF1C_2120)
    private let blue = Color(argb: 0xFF27_479B)
    private let yellow = Color(argb: 0xFFFF_DF3D)

    var body: some View {
        ZStack(alignment: .topLeading) {
            Color(argb: 0xFFF1_F1F3).ignoresSafeArea()
            VStack(alignment: .leading, spacing: 10) {
                HStack(alignment: .top, spacing: 24) {
                    // As Android renders the tray: with the pencil, the shapes (the square), the text
                    // key and the eraser in hand, then the pencil by night; last, the cards raised.
                    VStack(alignment: .leading, spacing: 10) {
                        GalleryTray(picked: 0, ink: [black, blue, yellow, black])
                        GalleryTray(picked: -1, shapes: true, lifts: [1, 0, 0], front: ShapeStand.square, ink: [black, blue, yellow, black])
                        GalleryTray(picked: 4, ink: [black, blue, yellow, black])
                        GalleryTray(picked: 3, ink: [black, blue, yellow, black])
                        GalleryTray(picked: 0, ink: [black, blue, yellow, black])
                            .environment(\.colorScheme, .dark)
                        GalleryTray(picked: 2, lift: 1, lifts: [0, 1, 0.55], front: ShapeStand.circle, ink: [black, black, yellow, black])
                            .environment(\.colorScheme, .dark)
                    }
                    VStack(alignment: .leading, spacing: 10) {
                        patternTiles(scale: 1)
                        patternTiles(scale: 1.8, tones: [.white, .night])
                    }
                }
                HStack(alignment: .bottom, spacing: 12) {
                    large(36, 60) { PencilArt(ink: black) }
                    large(36, 60) { BallpointArt(ink: blue) }
                    large(29, 63) { HighlighterArt(ink: yellow) }
                    large(44, 49) { EraserArt() }
                    large(40, 52) { TextKeyArt(ink: black) }
                    large(96, 64) { ShapesArt(lift: 0) }
                    large(96, 64) { ShapesArt(square: 0, circle: 0, triangle: 0.5, front: ShapeStand.triangle, fill: Color(argb: 0xFFFF_EC99)) }
                    large(36, 60) { PencilArt(ink: black) }
                        .environment(\.colorScheme, .dark)
                }
                HStack(alignment: .bottom, spacing: 12) {
                    large(61, 64) { PictureArt(lift: 0) }
                    large(61, 64) { PictureArt(lift: 1) }
                    large(58, 64) { LinkArt(lift: 0) }
                    large(58, 64) { LinkArt(lift: 1) }
                    large(66, 64) { TableArt(lift: 0) }
                    large(66, 64) { TableArt(lift: 1) }
                }
            }
            .padding(16)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }

    /// A drawing twice its size, on the tray's own white, cut off at its slot as the tray cuts it.
    private func large<Art: View>(_ width: CGFloat, _ height: CGFloat, @ViewBuilder art: () -> Art) -> some View {
        art()
            .frame(width: width, height: height)
            .background(GalleryTray.panel)
            .scaleEffect(GalleryTray.enlarged, anchor: .topLeading)
            .frame(width: width * GalleryTray.enlarged, height: height * GalleryTray.enlarged, alignment: .topLeading)
            .clipped()
    }

    /// The ruling tiles of the paper card: 36 by 46, in the page's colour, with a hairline round them.
    private func patternTiles(scale: CGFloat, tones: [PaperTone] = PaperTone.allCases) -> some View {
        VStack(alignment: .leading, spacing: 8 * scale) {
            ForEach(tones, id: \.self) { tone in
                HStack(spacing: 8 * scale) {
                    ForEach(PaperTemplate.allCases, id: \.self) { template in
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
                        .scaleEffect(scale, anchor: .topLeading)
                        .frame(width: 36 * scale, height: 46 * scale, alignment: .topLeading)
                    }
                }
            }
        }
    }
}

/// A tray as ToolTray.kt draws it, holding only the drawings this port covers:
/// the pens and the eraser standing in their slots, the shapes, the text key,
/// the print, the link card and the table card. Drawn 1.125 times larger, as
/// Android draws the tray.
private struct GalleryTray: View {
    /// The standing tool in hand (0 to 4: pencil, ballpoint, highlighter, eraser, text), or -1.
    var picked: Int
    /// True while the shape tool is in hand.
    var shapes = false
    var lift: CGFloat = 0
    var lifts: [CGFloat] = [0, 0, 0]
    var front = -1
    /// The inks of the pencil, the ballpoint, the highlighter and the text key.
    var ink: [Color]

    @Environment(\.colorScheme) private var scheme

    static let panel = Color.tone(0xFFFB_FBFC, 0xFF28_2725)
    static let enlarged: CGFloat = 2
    private static let border = Color.tone(0xFFE3_E2E4, 0xFF3B_3A37)
    private static let sink = Color.tone(0x1200_0000, 0x5200_0000)
    private static let pool = Color.tone(0x1400_0000, 0x24FF_FFFF)
    private static let shadow = Color.tone(0x2400_0000, 0x8000_0000)

    private static let width: CGFloat = 12 + 36 * 3 + 4 * 3 + 49 + 96 + 48 + 61 + 58 + 66 + 12
    private static let height: CGFloat = 64
    private static let scale: CGFloat = 1.125

    var body: some View {
        HStack(spacing: 0) {
            HStack(spacing: 4) {
                standing(36, picked: picked == 0) { PencilArt(ink: ink[0]) }
                standing(36, picked: picked == 1) { BallpointArt(ink: ink[1]) }
                standing(36, picked: picked == 2) { HighlighterArt(ink: ink[2]) }
                standing(49, picked: picked == 3) { EraserArt() }
            }
            ShapesArt(square: lifts[0], circle: lifts[1], triangle: lifts[2], front: front)
                .frame(width: 96)
                .background { if shapes { slotShade } }
            standing(48, picked: picked == 4) { TextKeyArt(ink: ink[3]).offset(x: -5) }
            PictureArt(lift: lift).frame(width: 61)
            LinkArt(lift: lift).frame(width: 58)
            TableArt(lift: lift).frame(width: 66)
        }
        .padding(.horizontal, 12)
        .frame(width: GalleryTray.width, height: GalleryTray.height)
        .background(GalleryTray.panel)
        .overlay(alignment: .bottom) {
            // A shade along the foot: the tools go down into the tray rather than being cut off at its edge.
            LinearGradient(colors: [.clear, GalleryTray.sink], startPoint: .top, endPoint: .bottom)
                .frame(height: 14)
        }
        .overlay {
            RoundedRectangle(cornerRadius: 15.5, style: .circular)
                .stroke(GalleryTray.border, lineWidth: 1)
                .padding(0.5)
        }
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .circular))
        .background {
            RoundedRectangle(cornerRadius: 16, style: .circular)
                .fill(GalleryTray.shadow)
                .offset(y: 6)
                .blur(radius: 8)
        }
        .scaleEffect(GalleryTray.scale, anchor: .topLeading)
        .frame(width: GalleryTray.width * GalleryTray.scale, height: GalleryTray.height * GalleryTray.scale, alignment: .topLeading)
    }

    /// The shade that pools in the slot of the tool in hand, its upper corners rounded.
    private var slotShade: some View {
        RoundedRectangle(cornerRadius: 12, style: .circular)
            .fill(LinearGradient(
                colors: [GalleryTray.pool.opacity(0), GalleryTray.pool],
                startPoint: .top,
                endPoint: UnitPoint(x: 0.5, y: 64 / 76)
            ))
            .frame(height: 76)
            .frame(height: 64, alignment: .top)
            .clipped()
    }

    /// A pen or the eraser, standing in the tray with its lower end below the edge: eight units down at rest.
    private func standing<Art: View>(_ width: CGFloat, picked: Bool, @ViewBuilder art: () -> Art) -> some View {
        ZStack(alignment: .bottom) {
            if picked { slotShade }
            art().offset(y: picked ? 0 : 8)
        }
        .frame(width: width, height: 64, alignment: .bottom)
    }
}
#endif
