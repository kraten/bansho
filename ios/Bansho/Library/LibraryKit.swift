import SwiftUI
import UIKit

// Small pieces the library's views share: Compose's motion curves in
// SwiftUI's terms, Android's line heights, Kotlin's string hash, and the way
// a Material drop-down menu finds its place.

/// The coordinate space of the library screen: cards, folders and the finger
/// carrying a card are all measured in it.
let librarySpace = "bansho.library"

/// Compose's `spring(dampingRatio, stiffness)`, which has a mass of one.
func composeSpring(_ dampingRatio: Double, _ stiffness: Double) -> Animation {
    .interpolatingSpring(mass: 1, stiffness: stiffness, damping: 2 * dampingRatio * stiffness.squareRoot())
}

/// Compose's `tween(millis, FastOutSlowInEasing)`.
func fastOutSlowIn(_ millis: Double) -> Animation {
    .timingCurve(0.4, 0, 0.2, 1, duration: millis / 1000)
}

/// Kotlin's `String.hashCode()`, which is Java's: the UTF-16 units folded with 31, wrapping at 32 bits.
func javaHash(_ text: String) -> Int32 {
    var hash: Int32 = 0
    for unit in text.utf16 { hash = hash &* 31 &+ Int32(unit) }
    return hash
}

/// Kotlin's `Int.mod`: the remainder that is never negative.
func floorMod(_ value: Int, _ divisor: Int) -> Int {
    ((value % divisor) + divisor) % divisor
}

extension View {
    /// Sets text on one of Android's line heights as Compose does: the lines
    /// `height` apart, baseline to baseline, and the room the face does not
    /// fill trimmed from above the first line and below the last, so a single
    /// line is as tall as the face itself.
    func lineBox(_ height: CGFloat, size: CGFloat, weight: UIFont.Weight = .regular) -> some View {
        lineSpacing(max(0, height - UIFont.systemFont(ofSize: size, weight: weight).lineHeight))
    }
}

/// Where Compose's Material drop-down menu goes, which is where Android's
/// `BanshoMenu` puts itself: lined up with the start of its anchor, or its
/// end, or the window's end, whichever fits; 6 below the anchor, or ending 6
/// below its top when there is no room under it; kept 48 clear of the
/// window's top and foot. (Material's `DropdownMenuPositionProvider`.)
@MainActor
func materialMenuPlacement(_ anchor: CGRect, _ window: CGSize, _ size: CGSize) -> CGPoint {
    let offset: CGFloat = 6
    let margin: CGFloat = 48
    let xs = [anchor.minX, anchor.maxX - size.width, window.width - size.width]
    let x = xs.first { $0 >= 0 && $0 + size.width <= window.width } ?? (anchor.maxX - size.width)
    let ys = [
        max(anchor.maxY + offset, margin),
        anchor.minY - size.height + offset,
        anchor.minY - size.height / 2 + offset,
        window.height - size.height - margin,
    ]
    let y = ys.first { $0 >= margin && $0 + size.height <= window.height - margin } ?? (anchor.minY - size.height + offset)
    return CGPoint(x: x, y: y)
}

extension View {
    /// Hangs a menu from this view as Android's `BanshoMenu` hangs from its
    /// anchor: Material's placement and its narrowest width of 112.
    func libraryMenu<Content: View>(isPresented: Binding<Bool>, @ViewBuilder content: @escaping () -> Content) -> some View {
        banshoPopup(isPresented: isPresented, place: materialMenuPlacement) {
            MenuCard(minWidth: 112, content: content)
        }
    }
}

/// An icon button as Android lays one out: a 44 round button in a 48 square,
/// the touch area Material keeps round every control.
struct LibraryIconAction: View {
    let icon: BanshoIcon
    let label: String
    var tint: Color = Tone.ink
    let action: () -> Void

    init(_ icon: BanshoIcon, label: String, tint: Color = Tone.ink, action: @escaping () -> Void) {
        self.icon = icon
        self.label = label
        self.tint = tint
        self.action = action
    }

    var body: some View {
        IconAction(icon, label: label, tint: tint, action: action)
            .frame(width: 48, height: 48)
    }
}

/// A rounded rectangle drawn in dashes: the place a card will stand, or stood.
struct DashedPlace: View {
    var color: Color = Tone.dashes
    var width: CGFloat = 1.5

    var body: some View {
        RoundedRectangle(cornerRadius: Corners.card)
            .inset(by: width / 2)
            .stroke(color, style: StrokeStyle(lineWidth: width, lineCap: .round, dash: [7, 7]))
    }
}
