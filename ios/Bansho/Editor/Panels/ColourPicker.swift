import SwiftUI

// Any colour at all, as Android's tray/ColourPicker.kt offers it: the dot
// ringed in every hue that ends every palette, and the picker it opens.

/// The hues round the wheel, red to red, for the ring and the hue bar.
private let hues: [Color] = [0, 60, 120, 180, 240, 300, 360].map { hsvColour($0, 1, 1) }

private let fieldHeight: CGFloat = 128
private let hueHeight: CGFloat = 26

/// The way to any colour, at the end of a row of colours: a dot ringed in
/// every hue. When the colour in use is not one of the row's, it is that
/// colour, ringed in blue, and it counts as the one picked.
struct AnyColourDot: View {
    let current: UInt32
    let offered: Bool
    let open: Bool
    var dot: CGFloat = 24
    let action: () -> Void

    var body: some View {
        let custom = !offered
        Canvas { context, size in
            let center = CGPoint(x: size.width / 2, y: size.height / 2)
            let radius = dot / 2
            let band = max(radius * 0.3, 2)
            let ringRadius = radius - band / 2
            let ring = Path(ellipseIn: CGRect(x: center.x - ringRadius, y: center.y - ringRadius, width: ringRadius * 2, height: ringRadius * 2))
            context.stroke(ring, with: .conicGradient(Gradient(colors: hues), center: center, angle: .zero), lineWidth: band)
            let inner = radius - band - 1
            context.fill(
                Path(ellipseIn: CGRect(x: center.x - inner, y: center.y - inner, width: inner * 2, height: inner * 2)),
                with: .color(custom ? Color(argb: current | 0xFF00_0000) : TrayColors.panel)
            )
            if custom {
                let width: CGFloat = 1.5
                let reach = radius + 5.5 - width / 2
                context.stroke(
                    Path(ellipseIn: CGRect(x: center.x - reach, y: center.y - reach, width: reach * 2, height: reach * 2)),
                    with: .color(TrayColors.primary), lineWidth: width
                )
            }
        }
        // The ring of a colour in use lies outside the square, so the drawing is given room round it.
        .frame(width: dot + 4 + 20, height: dot + 4 + 20)
        .padding(-10)
        .contentShape(Rectangle().inset(by: -6))
        .onTapGesture(perform: action)
        .accessibilityLabel(open ? S.colourAnyClose : S.colourAny)
        .accessibilityAddTraits(custom ? [.isButton, .isSelected] : .isButton)
    }
}

/// The way to any colour, under a palette: the hue-ringed dot and its name,
/// and, once it is opened, the picker, whose colour goes where the palette's would.
struct AnyColour: View {
    let current: UInt32
    let offered: Bool
    var dot: CGFloat = 24
    let onPick: (UInt32) -> Void
    @State private var open = Snapshot.scene("editor-panel-any-colour")

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 10) {
                AnyColourDot(current: current, offered: offered, open: open, dot: dot) { open.toggle() }
                Text(S.colourAny).cardText(.value).foregroundStyle(Tone.body)
            }
            if open { ColourPicker(initial: current, onPick: onPick) }
        }
    }
}

/// Any colour at all, for when a palette has not got it: a field of the
/// shades of one hue, light to the left, dark below, the hues beneath it, and
/// the colour so far beside its code. The colour is given to `onPick` when
/// the pen or finger lifts, so a drag across the field is one change, not dozens.
struct ColourPicker: View {
    let initial: UInt32
    let onPick: (UInt32) -> Void
    @State private var hue: Double = 0
    @State private var saturation: Double = 0
    @State private var value: Double = 0
    @State private var fieldSize: CGSize = .zero
    @State private var hueWidth: CGFloat = 0

    private var chosen: UInt32 { hsvArgb(hue, saturation, value) }

    var body: some View {
        let code = String(format: "#%06X", chosen & 0xFF_FFFF)
        VStack(alignment: .leading, spacing: 12) {
            Canvas { context, size in
                let field = Path(roundedRect: CGRect(origin: .zero, size: size), cornerRadius: 10)
                context.drawLayer { layer in
                    layer.clip(to: field)
                    let rect = CGRect(origin: .zero, size: size)
                    layer.fill(Path(rect), with: .color(hsvColour(hue, 1, 1)))
                    layer.fill(Path(rect), with: .linearGradient(
                        Gradient(colors: [.white, .white.opacity(0)]),
                        startPoint: .zero, endPoint: CGPoint(x: size.width, y: 0)
                    ))
                    layer.fill(Path(rect), with: .linearGradient(
                        Gradient(colors: [.black.opacity(0), .black]),
                        startPoint: .zero, endPoint: CGPoint(x: 0, y: size.height)
                    ))
                }
                context.stroke(field, with: .color(TrayColors.dotEdge), lineWidth: 1)
                pickerThumb(&context, CGPoint(x: saturation * size.width, y: (1 - value) * size.height), Color(argb: chosen))
            }
            .frame(maxWidth: .infinity)
            .frame(height: fieldHeight)
            .onGeometryChange(for: CGSize.self, of: { $0.size }) { fieldSize = $0 }
            .contentShape(Rectangle())
            .highPriorityGesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { drag in
                        guard fieldSize.width > 0, fieldSize.height > 0 else { return }
                        saturation = min(max(drag.location.x / fieldSize.width, 0), 1)
                        value = 1 - min(max(drag.location.y / fieldSize.height, 0), 1)
                    }
                    .onEnded { _ in onPick(chosen) }
            )
            .accessibilityElement()
            .accessibilityLabel(S.colourField)
            .accessibilityValue(code)

            Canvas { context, size in
                let bar: CGFloat = 12
                let top = (size.height - bar) / 2
                context.fill(
                    Path(roundedRect: CGRect(x: 0, y: top, width: size.width, height: bar), cornerRadius: bar / 2),
                    with: .linearGradient(Gradient(colors: hues), startPoint: CGPoint(x: 0, y: 0), endPoint: CGPoint(x: size.width, y: 0))
                )
                pickerThumb(&context, CGPoint(x: hue / 360 * size.width, y: size.height / 2), hsvColour(hue, 1, 1))
            }
            .frame(maxWidth: .infinity)
            .frame(height: hueHeight)
            .onGeometryChange(for: CGFloat.self, of: { $0.size.width }) { hueWidth = $0 }
            .contentShape(Rectangle())
            .highPriorityGesture(
                DragGesture(minimumDistance: 0)
                    .onChanged { drag in
                        guard hueWidth > 0 else { return }
                        hue = min(max(drag.location.x / hueWidth, 0), 1) * 359.9
                    }
                    .onEnded { _ in onPick(chosen) }
            )
            .accessibilityElement()
            .accessibilityLabel(S.colourHue)
            .accessibilityValue("\(Int(hue))°")

            HStack(spacing: 10) {
                Canvas { context, size in
                    let circle = Path(ellipseIn: CGRect(origin: .zero, size: size))
                    context.fill(circle, with: .color(Color(argb: chosen)))
                    let edge = size.width / 2 - 0.5
                    context.stroke(
                        Path(ellipseIn: CGRect(x: size.width / 2 - edge, y: size.height / 2 - edge, width: edge * 2, height: edge * 2)),
                        with: .color(TrayColors.dotEdge), lineWidth: 1
                    )
                }
                .frame(width: 22, height: 22)
                Text(code)
                    .lineHeight(size: 14, line: 18)
                    .monospacedDigit()
                    .foregroundStyle(TrayColors.text)
            }
        }
        .padding(.top, 4)
        // Taken from outside only when it differs from what is shown, so a grey keeps the hue it was made from.
        .onChange(of: initial, initial: true) { _, colour in
            if chosen != colour | 0xFF00_0000 {
                let hsv = argbHsv(colour)
                hue = hsv.h
                saturation = hsv.s
                value = hsv.v
            }
        }
    }
}

/// A ring on the field or the bar where the colour is: white, with a thin dark edge so it shows on white.
private func pickerThumb(_ context: inout GraphicsContext, _ at: CGPoint, _ fill: Color) {
    let radius: CGFloat = 9
    let disc = CGRect(x: at.x - radius, y: at.y - radius, width: radius * 2, height: radius * 2)
    context.fill(Path(ellipseIn: disc), with: .color(fill))
    context.stroke(Path(ellipseIn: disc), with: .color(.white), lineWidth: 2.5)
    let outer = radius + 1.75
    context.stroke(
        Path(ellipseIn: CGRect(x: at.x - outer, y: at.y - outer, width: outer * 2, height: outer * 2)),
        with: .color(.black.opacity(0.28)), lineWidth: 1
    )
}

// MARK: - Hue, saturation and value

/// A colour from its hue in degrees and its saturation and value from 0 to 1, as Compose's `Color.hsv`.
func hsvColour(_ hue: Double, _ saturation: Double, _ value: Double) -> Color {
    Color(argb: hsvArgb(hue, saturation, value))
}

/// An opaque `0xAARRGGBB` from hue, saturation and value, rounded as Compose's `toArgb` rounds.
func hsvArgb(_ hue: Double, _ saturation: Double, _ value: Double) -> UInt32 {
    func channel(_ n: Double) -> UInt32 {
        let k = (n + hue / 60).truncatingRemainder(dividingBy: 6)
        let c = value - value * saturation * max(0, min(k, 4 - k, 1))
        return UInt32((min(max(c, 0), 1) * 255 + 0.5).rounded(.down))
    }
    return 0xFF00_0000 | channel(5) << 16 | channel(3) << 8 | channel(1)
}

/// The hue in degrees, and the saturation and value from 0 to 1, of a colour, as Android's `Color.colorToHSV`.
func argbHsv(_ argb: UInt32) -> (h: Double, s: Double, v: Double) {
    let r = Double((argb >> 16) & 0xFF) / 255
    let g = Double((argb >> 8) & 0xFF) / 255
    let b = Double(argb & 0xFF) / 255
    let high = max(r, g, b)
    let low = min(r, g, b)
    let range = high - low
    let s = high == 0 ? 0 : range / high
    var h: Double = 0
    if range > 0 {
        if high == r {
            h = (g - b) / range
        } else if high == g {
            h = 2 + (b - r) / range
        } else {
            h = 4 + (r - g) / range
        }
        h *= 60
        if h < 0 { h += 360 }
    }
    return (h, s, high)
}
