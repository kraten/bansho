import SwiftUI
import UIKit

// Bansho's look is clean paper, exactly as Android draws it
// (android/app/src/main/kotlin/app/bansho/ui/theme/Theme.kt): every surface is
// white, the wall behind a page is one quiet grey, what is written is
// near-black ink, and a single blue marks what is chosen.
//
// Every interface colour here follows the appearance in force: each is a
// dynamic colour holding the light and the dark value, so a view reads the
// right one without knowing which is in force. Colours on pens, papers,
// notebook marks and folders are the user's content, not the interface.

extension UIColor {
    /// A colour from `0xAARRGGBB`, the way Android writes colours.
    convenience init(argb: UInt32) {
        self.init(
            red: CGFloat((argb >> 16) & 0xFF) / 255,
            green: CGFloat((argb >> 8) & 0xFF) / 255,
            blue: CGFloat(argb & 0xFF) / 255,
            alpha: CGFloat((argb >> 24) & 0xFF) / 255
        )
    }

    /// The light value by day, the dark one by night.
    static func tone(_ light: UInt32, _ dark: UInt32) -> UIColor {
        UIColor { trait in UIColor(argb: trait.userInterfaceStyle == .dark ? dark : light) }
    }
}

extension Color {
    /// A colour from `0xAARRGGBB`, the way Android writes colours.
    init(argb: UInt32) {
        self.init(uiColor: UIColor(argb: argb))
    }

    /// A colour from a signed Android colour int, as the model stores them.
    init(argbInt: Int32) {
        self.init(argb: UInt32(bitPattern: argbInt))
    }

    /// The light value by day, the dark one by night.
    static func tone(_ light: UInt32, _ dark: UInt32) -> Color {
        Color(uiColor: .tone(light, dark))
    }
}

/// The interface's own colours, in the light and the dark palette. Android's
/// `LightTones` and `DarkTones`, value for value.
enum Tone {
    /// The library, and every card, bar, sheet and menu.
    static let surface = Color.tone(0xFFFF_FFFF, 0xFF1E_1D1B)
    /// Behind the pages in the editor.
    static let canvas = Color.tone(0xFFF1_F1F3, 0xFF14_1413)
    /// The resting fill of a field, a value, a quiet tile.
    static let field = Color.tone(0xFFF2_F3F7, 0xFF2A_2926)
    /// A control under a finger, or one step stronger than a field.
    static let pressed = Color.tone(0xFFE3_E5EC, 0xFF38_3733)
    /// Hairlines: the edge of a card, a divider.
    static let line = Color.tone(0xFFE3_E4E9, 0xFF39_3835)
    /// Text and icons.
    static let ink = Color.tone(0xFF1B_1C20, 0xFFF1_EFEA)
    /// Running text, one step quieter than ink.
    static let body = Color.tone(0xFF3F_424A, 0xFFD2_CEC7)
    /// Dates, counts and hints.
    static let quiet = Color.tone(0xFF66_6A75, 0xFFA2_9E97)
    /// The one accent: what is chosen, and the action a screen is for.
    static let accent = Color.tone(0xFF2F_6FED, 0xFF7A_A5FF)
    static let accentPressed = Color.tone(0xFF24_59C9, 0xFF63_90F0)
    /// The tint that sits behind something chosen.
    static let accentSoft = Color.tone(0xFFDD_E8FF, 0xFF26_3552)
    /// Text and icons set on the accent or on the danger colour.
    static let onAccent = Color.tone(0xFFFF_FFFF, 0xFF0D_1830)
    /// Destructive actions and warnings.
    static let danger = Color.tone(0xFFD0_3A2F, 0xFFFF_8F80)
    static let dangerPressed = Color.tone(0xFFAE_2E25, 0xFFEC_7A6B)
    /// The veil drawn over a screen behind a dialog or a notice.
    static let scrim = Color.tone(0x6610_1114, 0x9900_0000)
    /// A dashed outline: a step stronger than a hairline.
    static let dashes = Color.tone(0xFFC3_C7D1, 0xFF57_554F)
    /// A hair of edge round a colour swatch, so pale colours do not vanish.
    static let swatchEdge = Color.tone(0x1F00_0000, 0x40FF_FFFF)
    /// The one shadow floating things cast.
    static let shadow = Color.tone(0x2610_1828, 0x7300_0000)

    /// `Tone.quiet` with Android's disabled alphas.
    static let disabled = quiet.opacity(0.45)
}

/// Colours a notebook can be marked with. Stored by index, so only ever append.
let coverColors: [Color] = [
    Color(argb: 0xFFB4_533C), // brick
    Color(argb: 0xFFC8_9B3C), // mustard
    Color(argb: 0xFF6E_8F6B), // moss
    Color(argb: 0xFF4E_7A8C), // slate blue
    Color(argb: 0xFF8A_4B57), // rosewood
    Color(argb: 0xFF39_444C), // graphite
]

/// Android's `BanshoType`. The few large titles are set in the system's serif
/// at a semibold weight; everything else is the system face.
enum BanshoType {
    /// The greeting at the head of the library: 34 over 42.
    static let display = Font.system(size: 34, weight: .semibold, design: .serif)
    /// Dialog and sheet titles, empty-state lines: 22 over 28.
    static let title = Font.system(size: 22, weight: .semibold, design: .serif)
    /// The name of a notebook on its card, and the heading of a panel: 16 over 21.
    static let name = Font.system(size: 16, weight: .semibold)
    /// The line under a large title: 16 over 22.
    static let lead = Font.system(size: 16)
    static let body = Font.system(size: 15)
    /// Buttons and menu rows.
    static let action = Font.system(size: 15, weight: .medium)
    /// Counts, dates and other small facts: 13 over 17.
    static let note = Font.system(size: 13)
}

/// The few corner roundings the interface uses. Everything is a rounded
/// rectangle; the larger the surface, the rounder its corners.
enum Corners {
    /// Small marks inside a control.
    static let small: CGFloat = 8
    /// Buttons, fields and segmented choices.
    static let control: CGFloat = 12
    /// Notebook cards and menus.
    static let card: CGFloat = 16
    /// Dialogs, sheets and tool panels.
    static let sheet: CGFloat = 28
}

extension View {
    /// The shadow a floating thing casts: straight down, soft, and faint
    /// (Android's `floatShadow`: 4 down, a 14 blur, `Tone.shadow`).
    ///
    /// Android blurs with a mask filter of radius r, a Gaussian of sigma
    /// 0.57735 r + 0.5 pixels; a SwiftUI shadow's radius is that sigma.
    func floatShadow(drop: CGFloat = 4, blur: CGFloat = 14, color: Color = Tone.shadow) -> some View {
        shadow(color: color, radius: androidBlur(blur), x: 0, y: drop)
    }
}

/// The SwiftUI shadow radius that matches an Android `BlurMaskFilter` radius in dp.
func androidBlur(_ radius: CGFloat) -> CGFloat { radius * 0.57735 + 0.25 }
