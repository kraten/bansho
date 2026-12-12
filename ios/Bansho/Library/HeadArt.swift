import SwiftUI
import UIKit

// The head of the library, washed in the colours of what is on the shelf, as
// Android's ui/library/HeadArt.kt draws it: a soft field of each, hung from
// above the top edge, laid round the colour wheel so neighbours blend
// cleanly, with a fine grain so the falloff never bands. It is the library's
// own, so no two look alike, and it changes as the shelf does. It belongs to
// the page, so it slides away with the shelf, at half the shelf's pace, and
// is gone well before the second row.

/// How far down the screen the colour reaches, from the very top.
private let headWashHeight: CGFloat = 300

/// At most this many colours, so each keeps a field of its own.
private let mostColours = 4

/// One full drift of the wash: long, so it is felt more than watched.
private let driftSeconds: Double = 32

/// A colour of the wash, by its red, green and blue, 0 to 1.
struct WashColour: Hashable {
    var red: Double
    var green: Double
    var blue: Double

    init(_ color: Color) {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        UIColor(color).resolvedColor(with: UITraitCollection(userInterfaceStyle: .light)).getRed(&r, green: &g, blue: &b, alpha: &a)
        // Rounded to the byte, so two colours made from the same value are the same colour.
        red = (Double(r) * 255).rounded() / 255
        green = (Double(g) * 255).rounded() / 255
        blue = (Double(b) * 255).rounded() / 255
    }

    init(red: Double, green: Double, blue: Double) {
        self.red = red
        self.green = green
        self.blue = blue
    }

    /// Where the colour sits round the wheel, 0 to 360, red first.
    var hue: Double {
        let high = max(red, green, blue)
        let low = min(red, green, blue)
        let span = high - low
        if span == 0 { return 0 }
        let sector: Double
        if high == red {
            let raw = (green - blue) / span
            sector = raw - 6 * (raw / 6).rounded(.down)
        } else if high == green {
            sector = (blue - red) / span + 2
        } else {
            sector = (red - green) / span + 4
        }
        return sector * 60
    }

    /// By night a colour is lifted toward the ink, so it glows rather than muddies the dark.
    var liftedForNight: WashColour {
        WashColour(red: red + (1 - red) * 0.35, green: green + (1 - green) * 0.35, blue: blue + (1 - blue) * 0.35)
    }

    func color(opacity: Double) -> Color {
        Color(.sRGB, red: red, green: green, blue: blue, opacity: opacity)
    }
}

/// The colours the head is washed with: those of the notebooks and folders
/// first on the shelf, taken in turn from each so neither takes every place,
/// each once, at most four, in order round the colour wheel. An empty shelf
/// has two of the cover colours, so a new library is not bare.
func headColours(notebookCovers: [Int], folderTints: [FolderTint]) -> [WashColour] {
    var picked: [WashColour] = []
    func add(_ colour: WashColour) { if !picked.contains(colour) { picked.append(colour) } }
    let notebooks = notebookCovers.map { WashColour(coverColors[floorMod($0, coverColors.count)]) }
    let folders = folderTints.map { WashColour($0.back) }
    for index in 0..<max(notebooks.count, folders.count) {
        if index < notebooks.count { add(notebooks[index]) }
        if index < folders.count { add(folders[index]) }
        if picked.count >= mostColours { break }
    }
    if picked.isEmpty {
        add(WashColour(coverColors[2]))
        add(WashColour(coverColors[3]))
    }
    return Array(picked.prefix(mostColours)).sorted { $0.hue < $1.hue }
}

/// The wash itself, laid from the very top of the screen. `scrolled` is how
/// far the shelf has gone up; `held` holds the drift at a point of its loop,
/// 0 to 1, for a picture of the screen.
struct HeadWash: View {
    let colours: [WashColour]
    let scrolled: CGFloat
    var held: Double? = nil
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let gone = min(max(scrolled / headWashHeight, 0), 1)
        Group {
            // The fields drift, slowly enough to be felt more than watched, unless animations are off.
            if let still = held ?? (reduceMotion ? 0 : nil) {
                WashFields(colours: colours, turn: still * 2 * .pi)
            } else {
                TimelineView(.animation(minimumInterval: 1.0 / 30)) { timeline in
                    let seconds = timeline.date.timeIntervalSinceReferenceDate
                    let at = seconds.truncatingRemainder(dividingBy: driftSeconds) / driftSeconds
                    WashFields(colours: colours, turn: at * 2 * .pi)
                }
            }
        }
        .frame(height: headWashHeight)
        .frame(maxWidth: .infinity)
        // The colour fades out long before the foot of the wash, in many fine steps so it never bands.
        .mask {
            LinearGradient(
                stops: [
                    .init(color: .black, location: 0),
                    .init(color: .black, location: 0.30),
                    .init(color: .black.opacity(0.86), location: 0.45),
                    .init(color: .black.opacity(0.64), location: 0.57),
                    .init(color: .black.opacity(0.40), location: 0.68),
                    .init(color: .black.opacity(0.20), location: 0.78),
                    .init(color: .black.opacity(0.07), location: 0.87),
                    .init(color: .black.opacity(0.015), location: 0.94),
                    .init(color: .clear, location: 1),
                ],
                startPoint: .top,
                endPoint: .bottom
            )
        }
        .compositingGroup()
        .offset(y: -gone * headWashHeight * 0.5)
        .opacity(1 - gone)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

/// Where the fields hang across the width, for one to four colours.
private let spreads: [[CGFloat]] = [
    [0.64],
    [0.46, 0.82],
    [0.34, 0.62, 0.88],
    [0.20, 0.44, 0.68, 0.90],
]

/// The fields and the grain over them, drawn where the drift has carried them at `turn`.
private struct WashFields: View {
    let colours: [WashColour]
    let turn: Double
    @Environment(\.colorScheme) private var scheme
    @Environment(\.displayScale) private var displayScale

    var body: some View {
        let night = scheme == .dark
        Canvas { context, size in
            let shown = Array(colours.prefix(spreads.count))
            if !shown.isEmpty {
                let spread = spreads[shown.count - 1]
                let strength = night ? 0.30 : 0.42
                for (index, wash) in shown.enumerated() {
                    let colour = night ? wash.liftedForNight : wash
                    let centre = CGPoint(x: size.width * spread[index], y: -36)
                    // Narrower when there are more, so each meets only its neighbours.
                    let radiusX = size.width * (shown.count > 2 ? 0.28 : 0.34)
                    let radiusY: CGFloat = 236
                    // Each field sways across and bobs on a beat of its own, out of step with its
                    // neighbours, and breathes a little stronger and weaker; every motion is a whole
                    // number of waves per drift, so the loop has no seam.
                    let step = Double(index) * 1.9
                    let across = sin(turn + step) * size.width * 0.035
                    let down = cos(turn * 2 + step) * 10
                    let breath = 0.9 + 0.1 * sin(turn + step + 1.2)
                    var field = context
                    field.translateBy(x: across, y: down)
                    field.translateBy(x: centre.x, y: centre.y)
                    field.scaleBy(x: 1, y: radiusY / radiusX)
                    field.opacity = breath
                    let gradient = Gradient(stops: [
                        .init(color: colour.color(opacity: strength), location: 0),
                        .init(color: colour.color(opacity: strength * 0.86), location: 0.25),
                        .init(color: colour.color(opacity: strength * 0.60), location: 0.45),
                        .init(color: colour.color(opacity: strength * 0.34), location: 0.62),
                        .init(color: colour.color(opacity: strength * 0.13), location: 0.78),
                        .init(color: colour.color(opacity: strength * 0.035), location: 0.90),
                        .init(color: colour.color(opacity: 0), location: 1),
                    ])
                    let circle = Path(ellipseIn: CGRect(x: -radiusX, y: -radiusX, width: radiusX * 2, height: radiusX * 2))
                    field.fill(circle, with: .radialGradient(gradient, center: .zero, startRadius: 0, endRadius: radiusX))
                }
            }
            // A tile of fine grain, light and dark specks, over the colour so its falloff never bands.
            var grain = context
            grain.opacity = night ? 0.035 : 0.045
            let tile = Image(decorative: GrainTile.image, scale: displayScale)
            grain.fill(
                Path(CGRect(origin: .zero, size: size)),
                with: .tiledImage(tile, origin: .zero, sourceRect: CGRect(x: 0, y: 0, width: 1, height: 1), scale: 1)
            )
        }
    }
}

/// A square of grain, 128 pixels a side: each pixel white or black, at a random strength.
private enum GrainTile {
    static let image: CGImage = {
        let side = 128
        var generator = SeededRandom(seed: 7)
        var pixels = [UInt8](repeating: 0, count: side * side * 4)
        for index in 0..<(side * side) {
            let white = generator.next() & 1 == 1
            let alpha = UInt8(truncatingIfNeeded: generator.next() >> 24)
            // Stored premultiplied: a white speck's channels carry its strength.
            let channel = white ? alpha : 0
            pixels[index * 4] = channel
            pixels[index * 4 + 1] = channel
            pixels[index * 4 + 2] = channel
            pixels[index * 4 + 3] = alpha
        }
        let provider = CGDataProvider(data: Data(pixels) as CFData)!
        return CGImage(
            width: side,
            height: side,
            bitsPerComponent: 8,
            bitsPerPixel: 32,
            bytesPerRow: side * 4,
            space: CGColorSpace(name: CGColorSpace.sRGB)!,
            bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.premultipliedLast.rawValue),
            provider: provider,
            decode: nil,
            shouldInterpolate: false,
            intent: .defaultIntent
        )!
    }()
}

/// A small random sequence that is the same on every run, so the grain never shifts between launches.
struct SeededRandom {
    private var state: UInt64

    init(seed: UInt64) { state = seed &+ 0x9E37_79B9_7F4A_7C15 }

    /// SplitMix64.
    mutating func next() -> UInt64 {
        state = state &+ 0x9E37_79B9_7F4A_7C15
        var z = state
        z = (z ^ (z >> 30)) &* 0xBF58_476D_1CE4_E5B9
        z = (z ^ (z >> 27)) &* 0x94D0_49BB_1331_11EB
        return z ^ (z >> 31)
    }
}
