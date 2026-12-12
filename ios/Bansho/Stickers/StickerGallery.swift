#if DEBUG
import SwiftUI
import UIKit

/// The stickers for checking against Android's renders. `stickers` shows
/// every pack at a glance, the Core Graphics drawing of a few beside the
/// SwiftUI one, the arrow in the colours arrows are placed in, and the result
/// of reading and drawing every sticker (also printed, for a script to read).
/// `stickers-<pack>` is one pack's sheet as `StickerShelfTest` lays it out
/// (`stickers-<pack>.png`), and `stickers-cg-<pack>` the same sheet drawn
/// through Core Graphics.
struct StickerGallery: View {
    let scene: String
    private let shelf = StickerShelf.shared

    var body: some View {
        if scene == "stickers" {
            overview
        } else if scene.hasPrefix("stickers-cg-"), let pack = pack(named: String(scene.dropFirst("stickers-cg-".count))) {
            sheet(pack, coreGraphics: true)
        } else if let pack = pack(named: String(scene.dropFirst("stickers-".count))) {
            sheet(pack, coreGraphics: false)
        } else {
            Text("No pack for the scene \(scene)").padding()
        }
    }

    private func pack(named id: String) -> StickerPack? { shelf.packs.first { $0.id == id } }

    // ---- One pack, as Android's test draws it ---------------------------------------------

    /// Android's sheet: five columns of 200 pixels, or sixteen of 72 for a large pack, on white,
    /// each sticker fitted 12 pixels inside its cell. Here in points, at two pixels to the point.
    private func sheet(_ pack: StickerPack, coreGraphics: Bool) -> some View {
        let large = pack.stickers.count > 40
        let columns = large ? 16 : 5
        let cell: CGFloat = large ? 36 : 100
        let rows = (pack.stickers.count + columns - 1) / columns
        let size = CGSize(width: CGFloat(columns) * cell, height: CGFloat(rows) * cell)
        let place = { (index: Int, art: StickerArt) -> CGRect in
            let scale = min((cell - 6) / art.width, (cell - 6) / art.height)
            let drawn = CGSize(width: art.width * scale, height: art.height * scale)
            return CGRect(
                x: CGFloat(index % columns) * cell + (cell - drawn.width) / 2,
                y: CGFloat(index / columns) * cell + (cell - drawn.height) / 2,
                width: drawn.width,
                height: drawn.height
            )
        }
        let stickers = pack.stickers
        return ZStack(alignment: .topLeading) {
            Color.white.ignoresSafeArea()
            if coreGraphics {
                Image(uiImage: UIGraphicsImageRenderer(size: size).image { drawing in
                    for (index, sticker) in stickers.enumerated() {
                        guard let art = shelf.art(sticker.key) else { continue }
                        art.draw(in: drawing.cgContext, rect: place(index, art))
                    }
                })
            } else {
                Canvas { context, _ in
                    for (index, sticker) in stickers.enumerated() {
                        guard let art = shelf.art(sticker.key) else { continue }
                        art.draw(in: context, rect: place(index, art))
                    }
                }
                .frame(width: size.width, height: size.height)
            }
        }
    }

    // ---- Every pack at a glance -------------------------------------------------------------

    private var overview: some View {
        let report = StickerGallery.check(shelf)
        return ZStack(alignment: .topLeading) {
            Color.white.ignoresSafeArea()
            VStack(alignment: .leading, spacing: 14) {
                Text(report.summary).font(.system(size: 13)).foregroundStyle(report.failed.isEmpty ? Color.black : Color.red)
                HStack(alignment: .top, spacing: 20) {
                    VStack(alignment: .leading, spacing: 12) {
                        ForEach(shelf.packs.filter { $0.stickers.count <= 40 }, id: \.id) { pack in
                            grid(pack, columns: 8, cell: 52)
                        }
                    }
                    VStack(alignment: .leading, spacing: 12) {
                        ForEach(shelf.packs.filter { $0.stickers.count > 40 }, id: \.id) { pack in
                            grid(pack, columns: 19, cell: 30)
                        }
                        comparison
                        arrowColours
                    }
                }
            }
            .padding(16)
        }
    }

    private func grid(_ pack: StickerPack, columns: Int, cell: CGFloat) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("\(pack.name): \(pack.stickers.count), cover \(pack.cover?.name ?? "none"), \(pack.tintable ? "tintable" : "as drawn"), scale \(pack.scale)")
                .font(.system(size: 11))
                .foregroundStyle(.secondary)
            LazyVGrid(columns: Array(repeating: GridItem(.fixed(cell), spacing: 0), count: columns), alignment: .leading, spacing: 0) {
                ForEach(pack.stickers, id: \.key) { sticker in
                    StickerArtView(art: shelf.art(sticker.key))
                        .padding(3)
                        .frame(width: cell, height: cell)
                }
            }
        }
    }

    /// Stickers with shadows, masks, gradients and a tint, drawn by SwiftUI (left of each pair) and by Core Graphics.
    private var comparison: some View {
        let keys: [(String, UInt32)] = [
            ("paper/medal", 0), ("paper/pin", 0), ("paper/magic-wand", 0), ("paper/plus-one", 0),
            ("paper/local-first", 0), ("paper/blue-screen", 0), ("cheeky-piggies/love-blows", 0), ("arrows/arrow-28", 0xFFC2_382E),
        ]
        return VStack(alignment: .leading, spacing: 4) {
            Text("SwiftUI, then Core Graphics, on grey so white edges show").font(.system(size: 11)).foregroundStyle(.secondary)
            LazyVGrid(columns: Array(repeating: GridItem(.fixed(70), spacing: 4), count: 8), alignment: .leading, spacing: 4) {
                ForEach(keys, id: \.0) { key, tint in
                    let art = shelf.art(key, tint: tint)
                    VStack(spacing: 2) {
                        StickerArtView(art: art).frame(width: 70, height: 70)
                            .background(Color(argb: 0xFFE4_E6EA))
                        Image(uiImage: UIGraphicsImageRenderer(size: CGSize(width: 70, height: 70)).image { drawing in
                            guard let art else { return }
                            art.draw(in: drawing.cgContext, rect: art.fitted(in: CGRect(x: 0, y: 0, width: 70, height: 70)))
                        })
                        .background(Color(argb: 0xFFE4_E6EA))
                    }
                }
            }
        }
    }

    /// The arrow in the colours the arrows' card offers, beside the pig, as the tray shows them.
    private var arrowColours: some View {
        let inks: [(String, UInt32)] = [
            ("Red", 0xFFC2_382E), ("Green", 0xFF1F_7A54), ("Blue", 0xFF27_479B),
            ("Orange", 0xFFE2_742B), ("Pink", 0xFFCF_4A8F), ("Black", 0xFF1C_2120),
        ]
        return HStack(spacing: 14) {
            ForEach(inks, id: \.0) { name, ink in
                VStack(spacing: 2) {
                    HStack(spacing: 2) {
                        StickerPicture(key: StickerMarks.face).frame(width: 52, height: 52)
                        StickerPicture(key: StickerMarks.arrow, tint: ink).frame(width: 40, height: 40)
                    }
                    Text(name).font(.system(size: 11))
                }
            }
        }
    }

    // ---- Every sticker reads and draws -----------------------------------------------------

    struct Report {
        var drawn = 0
        var failed: [String] = []
        var seconds: Double = 0

        var summary: String {
            let time = String(format: "%.2f", seconds)
            return failed.isEmpty
                ? "Every sticker read and drew: \(drawn) of \(drawn), read in \(time) s."
                : "\(drawn) stickers drew; \(failed.count) failed: \(failed.joined(separator: ", "))"
        }
    }

    /// Reads every sticker, plain and tinted where its pack takes a tint, and
    /// draws each alone on nothing at 64 by 64: it must leave a mark, as
    /// Android's test asks.
    static func check(_ shelf: StickerShelf) -> Report {
        var report = Report()
        let start = Date()
        for pack in shelf.packs {
            for sticker in pack.stickers {
                guard let art = shelf.art(sticker.key), art.width > 0, art.height > 0 else {
                    report.failed.append("\(sticker.key) (unread)")
                    continue
                }
                if pack.tintable, shelf.art(sticker.key, tint: 0xFFC2_382E) == nil {
                    report.failed.append("\(sticker.key) (unread in a tint)")
                    continue
                }
                if marks(art) > 20 {
                    report.drawn += 1
                } else {
                    report.failed.append("\(sticker.key) (draws nothing)")
                }
            }
        }
        report.seconds = Date().timeIntervalSince(start)
        print("STICKER CHECK: \(report.summary)")
        return report
    }

    /// How many pixels a drawing touches when drawn alone into 64 by 64.
    private static func marks(_ art: StickerArt) -> Int {
        let side = 64
        var pixels = [UInt8](repeating: 0, count: side * side * 4)
        let touched = pixels.withUnsafeMutableBytes { buffer -> Int in
            guard let context = CGContext(
                data: buffer.baseAddress, width: side, height: side, bitsPerComponent: 8, bytesPerRow: side * 4,
                space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
            ) else { return 0 }
            context.translateBy(x: 0, y: CGFloat(side))
            context.scaleBy(x: 1, y: -1)
            art.draw(in: context, rect: CGRect(x: 0, y: 0, width: side, height: side))
            return stride(from: 3, to: buffer.count, by: 4).reduce(0) { $0 + (buffer[$1] > 0 ? 1 : 0) }
        }
        return touched
    }
}
#endif
