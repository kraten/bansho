import SwiftUI

// What the app's drawn art shares: the frame it is drawn in, the soft shadow
// it casts, and the two colour sums Compose does for it (a colour's luminance,
// and a mix of two colours).

extension GraphicsContext {
    /// Draws in an artwork's own units, `width` by `height`, stretched over
    /// `size` and cut off at its edge, the way an inline SVG is.
    func artFrame(_ width: CGFloat, _ height: CGFloat, in size: CGSize, _ draw: (inout GraphicsContext) -> Void) {
        var art = self
        art.clip(to: Path(CGRect(origin: .zero, size: size)))
        art.scaleBy(x: size.width / width, y: size.height / height)
        draw(&art)
    }

    /// A soft shadow under `path`, as an SVG drop shadow of this standard
    /// deviation draws it. Only the shadow is drawn, not the path.
    ///
    /// Android blurs with a mask filter whose radius it turns into a deviation
    /// (`0.57735 r + 0.5`); the art asks for the radius that gives `deviation`.
    /// A SwiftUI blur's radius is very nearly that deviation already, and like
    /// Android's it is measured in the units in force, so it scales with them.
    func castShadow(_ path: Path, color: Color, deviation: CGFloat, dy: CGFloat = 0) {
        var shadow = self
        if deviation > 0 { shadow.addFilter(.blur(radius: deviation)) }
        shadow.translateBy(x: 0, y: dy)
        shadow.fill(path, with: .color(color))
    }
}

/// A colour's components, gamma-encoded sRGB, for sums Compose does on colours.
struct ArtColor: Equatable, Sendable {
    var red: Double
    var green: Double
    var blue: Double
    var alpha: Double

    init(red: Double, green: Double, blue: Double, alpha: Double = 1) {
        self.red = red
        self.green = green
        self.blue = blue
        self.alpha = alpha
    }

    /// The colour as it is in force here: a dynamic colour is read for `environment`.
    init(_ color: Color, in environment: EnvironmentValues) {
        let resolved = color.resolve(in: environment)
        self.init(red: Double(resolved.red), green: Double(resolved.green), blue: Double(resolved.blue), alpha: Double(resolved.opacity))
    }

    var color: Color { Color(.sRGB, red: red, green: green, blue: blue, opacity: alpha) }

    /// Compose's `Color.luminance()`: the relative luminance of the linear colour, 0 to 1.
    var luminance: Double {
        let value = 0.2126 * ArtColor.linear(red) + 0.7152 * ArtColor.linear(green) + 0.0722 * ArtColor.linear(blue)
        return min(max(value, 0), 1)
    }

    /// Compose's `lerp(start, stop, fraction)`, which mixes two colours in the
    /// Oklab colour space, so a colour taken towards black darkens evenly.
    static func lerp(_ start: ArtColor, _ stop: ArtColor, _ fraction: Double) -> ArtColor {
        let a = start.oklab
        let b = stop.oklab
        func mix(_ x: Double, _ y: Double) -> Double { x + (y - x) * fraction }
        var mixed = ArtColor(oklab: (mix(a.0, b.0), mix(a.1, b.1), mix(a.2, b.2)))
        mixed.alpha = min(max(mix(start.alpha, stop.alpha), 0), 1)
        return mixed
    }

    // ---- sRGB and Oklab ----------------------------------------------------------------

    static func linear(_ value: Double) -> Double {
        value <= 0.04045 ? value / 12.92 : pow((value + 0.055) / 1.055, 2.4)
    }

    static func encoded(_ value: Double) -> Double {
        let clamped = min(max(value, 0), 1)
        return clamped <= 0.0031308 ? clamped * 12.92 : 1.055 * pow(clamped, 1 / 2.4) - 0.055
    }

    /// Björn Ottosson's Oklab, from linear sRGB.
    var oklab: (Double, Double, Double) {
        let r = ArtColor.linear(red)
        let g = ArtColor.linear(green)
        let b = ArtColor.linear(blue)
        let l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
        let m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
        let s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
        return (
            0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
            1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
            0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s
        )
    }

    init(oklab: (Double, Double, Double)) {
        let (lightness, a, b) = oklab
        let l = pow(lightness + 0.3963377774 * a + 0.2158037573 * b, 3)
        let m = pow(lightness - 0.1055613458 * a - 0.0638541728 * b, 3)
        let s = pow(lightness - 0.0894841775 * a - 1.2914855480 * b, 3)
        self.init(
            red: ArtColor.encoded(4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s),
            green: ArtColor.encoded(-1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s),
            blue: ArtColor.encoded(-0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s)
        )
    }
}
