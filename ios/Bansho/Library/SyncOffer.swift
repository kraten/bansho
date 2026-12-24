import Foundation
import Observation
import SwiftUI
import UIKit

// The offer to sync, as Android's ui/library/SyncOffer.kt draws it: a card
// that rises at the foot of the library, in the create button's place until it
// is put away. Three notebooks stand fanned in the middle of an orbit, the same
// ring that marks sync at the top of the library, with a light that keeps
// travelling round them. Under them, what sync does, Google's own button to
// start, and a quiet way to put it away.

/// The two moments the library offers to sync, each said in its own words.
enum SyncOfferKind: Equatable, Sendable {
    /// An empty library, for someone who already uses Bansho on another device.
    case bringOver
    /// A few notebooks written, kept nowhere but this device.
    case keepEverywhere
}

/// How many notebooks someone has before the library suggests keeping them on every device.
let suggestSyncAfter = 3

extension LibraryShelf {
    /// True when an empty library offers to bring notebooks over from Google
    /// Drive, for someone who already uses Bansho on another device.
    func offersDrive(connected: Bool, dismissed: Bool) -> Bool {
        libraryEmpty && canCreate && path.isEmpty && !connected && !dismissed
    }

    /// True when the top of the library suggests syncing, once: a few
    /// notebooks written, nothing connected, and not put away.
    func suggestsSync(connected: Bool, dismissed: Bool) -> Bool {
        !connected && !dismissed && liveNotebooks >= suggestSyncAfter && canCreate && path.isEmpty
    }

    /// Which offer to sync the library shows at its foot, if any.
    @MainActor
    func syncOffer(connected: Bool, choices: SyncOfferChoices) -> SyncOfferKind? {
        if offersDrive(connected: connected, dismissed: choices.driveOfferDismissed) { return .bringOver }
        if suggestsSync(connected: connected, dismissed: choices.syncSuggestionDismissed) { return .keepEverywhere }
        return nil
    }
}

/// Whether each offer to sync has been put away. Each is put away for good,
/// on this device only, and never synced: kept in the app's own defaults
/// under the names Android keeps them by.
@MainActor
@Observable
final class SyncOfferChoices {
    private(set) var driveOfferDismissed: Bool
    private(set) var syncSuggestionDismissed: Bool
    @ObservationIgnored private let defaults: UserDefaults?

    private enum Keys {
        static let driveOffer = "drive_offer_dismissed"
        static let syncSuggestion = "sync_suggestion_dismissed"
    }

    /// The choices kept on this device.
    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        driveOfferDismissed = defaults.bool(forKey: Keys.driveOffer)
        syncSuggestionDismissed = defaults.bool(forKey: Keys.syncSuggestion)
    }

    /// Choices kept only while this lives, for scenes and checks.
    init(driveOfferDismissed: Bool, syncSuggestionDismissed: Bool) {
        defaults = nil
        self.driveOfferDismissed = driveOfferDismissed
        self.syncSuggestionDismissed = syncSuggestionDismissed
    }

    /// The choices the library starts with: a scene's own, or this device's.
    static func forApp() -> SyncOfferChoices {
        LibraryScenes.offerChoices ?? SyncOfferChoices()
    }

    /// Puts an offer to sync away for good, on this device.
    func dismiss(_ kind: SyncOfferKind) {
        switch kind {
        case .bringOver:
            driveOfferDismissed = true
            defaults?.set(true, forKey: Keys.driveOffer)
        case .keepEverywhere:
            syncSuggestionDismissed = true
            defaults?.set(true, forKey: Keys.syncSuggestion)
        }
    }
}

/// What to say about connecting, under what the offer or the dialog says:
/// that sync is not set up in this copy, before anything is tapped, or why
/// the last try did not connect.
func connectNote(setUp: Bool, failure: CloudSync.ConnectFailure?) -> String? {
    if !setUp { return S.syncNotSetUp }
    return failure.map(failureText)
}

func failureText(_ failure: CloudSync.ConnectFailure) -> String {
    switch failure {
    case .notSetUp: S.syncNotSetUp
    case .notRegistered: S.syncFailureNotRegistered
    case .offline: S.syncFailureOffline
    case .refused: S.syncFailureRefused
    }
}

private let offerCorner: CGFloat = 24

/// How far below its place the card starts as it rises in.
private let riseBy: CGFloat = 32

/// The offer to sync: three notebooks in their orbit, what sync does, Google's
/// button to start, and "Not now".
struct SyncOfferCard: View {
    let kind: SyncOfferKind
    let connecting: Bool
    let failure: CloudSync.ConnectFailure?
    /// False when this copy of Bansho has no Google client id: the button says so before it is tapped.
    let setUp: Bool
    let onConnect: () -> Void
    let onDismiss: () -> Void
    /// It rises into place when it first appears: drawn from the start, only its place moves.
    @State private var rise: CGFloat = 1
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let title = kind == .bringOver ? S.syncOfferBringTitle : S.syncOfferKeepTitle
        let text = kind == .bringOver ? S.syncOfferBringBody : S.syncOfferKeepBody
        VStack(spacing: 0) {
            NotebooksInOrbit()
                .frame(width: artWidth, height: artHeight)
            Color.clear.frame(height: 12)
            Text(title)
                .font(.system(size: 20, weight: .semibold, design: .serif))
                .foregroundStyle(Tone.ink)
                .multilineTextAlignment(.center)
                .lineBox(26, size: 20, weight: .semibold)
            Color.clear.frame(height: 6)
            Text(text)
                .font(BanshoType.body)
                .foregroundStyle(Tone.body)
                .multilineTextAlignment(.center)
                .lineBox(21, size: 15)
            if let note = connectNote(setUp: setUp, failure: failure) {
                Color.clear.frame(height: 10)
                Text(note)
                    .font(BanshoType.note)
                    .foregroundStyle(setUp ? Tone.danger : Tone.body)
                    .multilineTextAlignment(.center)
                    .lineBox(17, size: 13)
            }
            Color.clear.frame(height: 18)
            ContinueWithGoogle(connecting: connecting, enabled: setUp, action: onConnect)
            Color.clear.frame(height: 4)
            TextAction(S.actionNotNow, color: Tone.quiet, action: onDismiss)
        }
        .frame(maxWidth: .infinity)
        .padding(.leading, 20)
        .padding(.trailing, 20)
        .padding(.top, 18)
        .padding(.bottom, 10)
        .background(Tone.surface, in: RoundedRectangle(cornerRadius: offerCorner))
        .overlay(RoundedRectangle(cornerRadius: offerCorner).strokeBorder(Tone.line, lineWidth: 1))
        .background(RoundedRectangle(cornerRadius: offerCorner).fill(Tone.surface).floatShadow())
        .offset(y: reduceMotion ? 0 : rise * riseBy)
        .task(id: kind) {
            rise = 1
            withAnimation(fastOutSlowIn(420)) { rise = 0 }
        }
    }
}

// Google's button colours, from its sign-in branding guidelines.
private let googleDarkFill = Color(argb: 0xFF13_1314)
private let googleDarkPressed = Color(argb: 0xFF2B_2B2D)
private let googleDarkEdge = Color(argb: 0xFF8E_918F)
private let googleDarkText = Color(argb: 0xFFE3_E3E3)
private let googleLightFill = Color(argb: 0xFFFF_FFFF)
private let googleLightPressed = Color(argb: 0xFFF1_F3F4)
private let googleLightEdge = Color(argb: 0xFF74_7775)
private let googleLightText = Color(argb: 0xFF1F_1F1F)

/// Google's own button, in the shape and colours its branding asks for: dark
/// on a light card and light on a dark one, with Google's four-colour G at 18
/// and no box behind it. Where sync is not set up it stands disabled, in the
/// app's own quiet fill, its G faded as Google's guidelines fade it.
private struct ContinueWithGoogle: View {
    let connecting: Bool
    let enabled: Bool
    let action: () -> Void
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        let onDark = scheme != .dark
        Button(action: action) { EmptyView() }
            .buttonStyle(PressStyle { pressed in
                let fill: Color = !enabled ? Tone.field
                    : onDark ? (pressed ? googleDarkPressed : googleDarkFill)
                    : (pressed ? googleLightPressed : googleLightFill)
                let edge: Color = !enabled ? Tone.line : (onDark ? googleDarkEdge : googleLightEdge)
                let ink: Color = !enabled ? Tone.quiet : (onDark ? googleDarkText : googleLightText)
                return AnyView(
                    HStack(spacing: 12) {
                        GoogleG()
                            .frame(width: 18, height: 18)
                            .opacity(enabled ? 1 : 0.38)
                        Text(connecting ? S.syncConnecting : S.syncContinueWithGoogle)
                            .font(.system(size: 15, weight: .medium))
                            .foregroundStyle(ink)
                            .lineLimit(1)
                    }
                    .padding(.horizontal, 20)
                    .frame(maxWidth: .infinity, minHeight: 48, maxHeight: 48)
                    .background(fill, in: Capsule())
                    .overlay(Capsule().strokeBorder(edge, lineWidth: 1))
                    .contentShape(Capsule())
                )
            })
            .disabled(connecting || !enabled)
    }
}

/// Google's "G", in its four colours, from the standard 48-unit mark in
/// Google's sign-in branding guidelines, path for path. A Google trademark,
/// used as those guidelines allow on a button that signs in with Google.
struct GoogleG: View {
    var body: some View {
        Canvas { context, size in
            context.scaleBy(x: size.width / 48, y: size.height / 48)
            for (colour, path) in GoogleG.parts {
                context.fill(path, with: .color(colour))
            }
        }
        .accessibilityHidden(true)
    }

    private static let parts: [(Color, Path)] = [
        (Color(argb: 0xFFEA_4335), svgPath("M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z")),
        (Color(argb: 0xFF42_85F4), svgPath("M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z")),
        (Color(argb: 0xFFFB_BC05), svgPath("M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z")),
        (Color(argb: 0xFF34_A853), svgPath("M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z")),
    ]
}

/// A path from SVG path data: moves, lines (and their level and upright
/// forms), cubic curves (and their smooth form) and closes, absolute or
/// relative, with numbers run together as SVG allows ("-.15-3.09", "3.88.92").
func svgPath(_ data: String) -> Path {
    let chars = Array(data)
    var index = 0
    func skip() {
        while index < chars.count, chars[index] == " " || chars[index] == "," || chars[index] == "\n" { index += 1 }
    }
    func number() -> CGFloat? {
        skip()
        guard index < chars.count else { return nil }
        let begin = index
        if chars[index] == "-" || chars[index] == "+" { index += 1 }
        var dot = false
        while index < chars.count {
            let c = chars[index]
            if c.isNumber {
                index += 1
            } else if c == ".", !dot {
                dot = true
                index += 1
            } else {
                break
            }
        }
        guard index > begin, let value = Double(String(chars[begin..<index])) else {
            index = begin
            return nil
        }
        return CGFloat(value)
    }
    var path = Path()
    var current = CGPoint.zero
    var start = CGPoint.zero
    var lastControl: CGPoint?
    var command: Character = "M"
    while true {
        skip()
        guard index < chars.count else { break }
        if chars[index].isLetter {
            command = chars[index]
            index += 1
        }
        let relative = command.isLowercase
        func point(_ x: CGFloat, _ y: CGFloat) -> CGPoint {
            relative ? CGPoint(x: current.x + x, y: current.y + y) : CGPoint(x: x, y: y)
        }
        switch command.uppercased() {
        case "Z":
            path.closeSubpath()
            current = start
            lastControl = nil
            continue
        case "M":
            guard let x = number(), let y = number() else { return path }
            current = point(x, y)
            start = current
            path.move(to: current)
            // Pairs after a move are lines.
            command = relative ? "l" : "L"
            lastControl = nil
        case "L":
            guard let x = number(), let y = number() else { return path }
            current = point(x, y)
            path.addLine(to: current)
            lastControl = nil
        case "H":
            guard let x = number() else { return path }
            current = CGPoint(x: relative ? current.x + x : x, y: current.y)
            path.addLine(to: current)
            lastControl = nil
        case "V":
            guard let y = number() else { return path }
            current = CGPoint(x: current.x, y: relative ? current.y + y : y)
            path.addLine(to: current)
            lastControl = nil
        case "C":
            guard let x1 = number(), let y1 = number(), let x2 = number(), let y2 = number(), let x = number(), let y = number() else { return path }
            let c1 = point(x1, y1)
            let c2 = point(x2, y2)
            let end = point(x, y)
            path.addCurve(to: end, control1: c1, control2: c2)
            lastControl = c2
            current = end
        case "S":
            guard let x2 = number(), let y2 = number(), let x = number(), let y = number() else { return path }
            // The first control mirrors the last curve's second, through the current point.
            let c1 = lastControl.map { CGPoint(x: 2 * current.x - $0.x, y: 2 * current.y - $0.y) } ?? current
            let c2 = point(x2, y2)
            let end = point(x, y)
            path.addCurve(to: end, control1: c1, control2: c2)
            lastControl = c2
            current = end
        default:
            return path
        }
    }
    return path
}

private let artWidth: CGFloat = 240
private let artHeight: CGFloat = 112
private let coverWidth: CGFloat = 46
private let coverHeight: CGFloat = 60
private let orbitRX: CGFloat = 104
private let orbitRY: CGFloat = 21
private let orbitTilt: CGFloat = -7
private let orbitSeconds: Double = 5.6
private let trail = 5
private let orbitCentre = CGPoint(x: 120, y: 62)

/// Three notebooks fanned in the middle of a tilted orbit. The ring's far half
/// passes behind them and its near half in front, and a small light runs round
/// it with a short trail, slipping behind the notebooks and out again. The
/// notebooks are always drawn; only the light moves, and the front notebook
/// breathes up and down by a hair.
private struct NotebooksInOrbit: View {
    @Environment(\.colorScheme) private var scheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        // With Reduce Motion on, the light waits where it starts.
        let held = LibraryScenes.motionHeld || reduceMotion
        TimelineView(.animation(paused: held)) { timeline in
            let turn = held ? 0 : timeline.date.timeIntervalSinceReferenceDate.truncatingRemainder(dividingBy: orbitSeconds) / orbitSeconds
            Canvas { context, size in
                context.scaleBy(x: size.width / artWidth, y: size.height / artHeight)
                draw(&context, angle: CGFloat(turn) * 2 * .pi)
            }
        }
        .accessibilityHidden(true)
    }

    private func draw(_ context: inout GraphicsContext, angle: CGFloat) {
        let dark = scheme == .dark
        let ring = Tone.quiet
        let light = Tone.accent
        let paper = Color(argb: dark ? 0xFFE9_E6DF : 0xFFFB_FAF6)
        let shadow = Color.black.opacity(dark ? 0.45 : 0.16)
        // The far half of the ring, and the light if it is behind.
        orbitHalf(&context, far: true, ring.opacity(0.28))
        lightTrail(&context, angle: angle, colour: light, farSide: true)
        cover(&context, tint: folderTints[0], paper: paper, shadow: shadow, centre: CGPoint(x: 98, y: 60), degrees: -13)
        cover(&context, tint: folderTints[5], paper: paper, shadow: shadow, centre: CGPoint(x: 142, y: 60), degrees: 13)
        cover(&context, tint: folderTints[1], paper: paper, shadow: shadow, centre: CGPoint(x: 120, y: 55 + sin(angle * 2) * 1.2), degrees: 0, label: true)
        // The near half of the ring, then the light if it is in front.
        orbitHalf(&context, far: false, ring.opacity(0.55))
        lightTrail(&context, angle: angle, colour: light, farSide: false)
    }

    /// A point on the orbit at `angle`: an ellipse tilted by `orbitTilt` around the art's centre.
    private func orbitPoint(_ angle: CGFloat) -> CGPoint {
        let x = orbitRX * cos(angle)
        let y = orbitRY * sin(angle)
        let tilt = orbitTilt * .pi / 180
        return CGPoint(x: orbitCentre.x + x * cos(tilt) - y * sin(tilt), y: orbitCentre.y + x * sin(tilt) + y * cos(tilt))
    }

    /// Half the orbit: the far half runs above the centre (behind the notebooks), the near half below.
    private func orbitHalf(_ context: inout GraphicsContext, far: Bool, _ colour: Color) {
        var path = Path()
        let start: CGFloat = far ? .pi : 0
        let steps = 48
        for i in 0...steps {
            let p = orbitPoint(start + .pi * CGFloat(i) / CGFloat(steps))
            if i == 0 { path.move(to: p) } else { path.addLine(to: p) }
        }
        context.stroke(path, with: .color(colour), style: StrokeStyle(lineWidth: 1.4, lineCap: .round))
    }

    /// The light and its trail, only the parts on one side of the ring: the far
    /// side is drawn before the notebooks, the near side after, so it passes
    /// behind them. Nearer means a little larger, as if seen in depth.
    private func lightTrail(_ context: inout GraphicsContext, angle: CGFloat, colour: Color, farSide: Bool) {
        for k in stride(from: trail, through: 0, by: -1) {
            let a = angle - CGFloat(k) * 0.11
            // A negative sine is the far half (above the centre on screen).
            let isFar = sin(a) < 0
            if isFar != farSide { continue }
            let depth = (sin(a) + 1) / 2
            let radius = (3.2 + 1.4 * depth) * (1 - CGFloat(k) * 0.13)
            let p = orbitPoint(a)
            let strength = k == 0 ? 1 : 0.5 * (1 - CGFloat(k) / CGFloat(trail + 1))
            context.fill(dot(p, radius), with: .color(colour.opacity(Double(strength * (0.55 + 0.45 * depth)))))
            if k == 0 {
                context.fill(dot(CGPoint(x: p.x - radius * 0.3, y: p.y - radius * 0.3), radius * 0.32), with: .color(.white.opacity(0.75)))
            }
        }
    }

    private func dot(_ centre: CGPoint, _ radius: CGFloat) -> Path {
        Path(ellipseIn: CGRect(x: centre.x - radius, y: centre.y - radius, width: radius * 2, height: radius * 2))
    }

    /// One notebook cover, standing at `centre` turned by `degrees`: pages
    /// peeking out on the open side, a darker spine, a soft light along the top
    /// and a tight shadow cast down and to the right, as from one light above.
    private func cover(_ context: inout GraphicsContext, tint: FolderTint, paper: Color, shadow: Color, centre: CGPoint, degrees: CGFloat, label: Bool = false) {
        var c = context
        c.translateBy(x: centre.x, y: centre.y)
        c.rotate(by: .degrees(Double(degrees)))
        let w = coverWidth
        let h = coverHeight
        let body = CGRect(x: -w / 2, y: -h / 2, width: w, height: h)
        // The shadow: blurred, small, offset down and right.
        c.drawLayer { layer in
            layer.addFilter(.blur(radius: androidBlur(4.5)))
            layer.fill(Path(roundedRect: body.offsetBy(dx: 1.5, dy: 3.5), cornerRadius: 5), with: .color(shadow))
        }
        // The pages, peeking out past the cover on the open side.
        c.fill(Path(roundedRect: CGRect(x: body.minX + 3, y: body.minY + 2, width: w, height: h - 4), cornerRadius: 4), with: .color(paper))
        c.fill(
            Path(roundedRect: CGRect(x: body.maxX - 1, y: body.minY + 2.5, width: 2.4, height: h - 5), cornerRadius: 1),
            with: .color(mixed(paper, .black, 0.08))
        )
        // The cover, lit a touch from above, with the spine darker down its bound side.
        c.fill(
            Path(roundedRect: body, cornerRadius: 5),
            with: .linearGradient(
                Gradient(colors: [mixed(tint.card, .white, 0.14), tint.card]),
                startPoint: CGPoint(x: 0, y: body.minY),
                endPoint: CGPoint(x: 0, y: body.maxY)
            )
        )
        let spine = UnevenRoundedRectangle(topLeadingRadius: 5, bottomLeadingRadius: 5, bottomTrailingRadius: 0, topTrailingRadius: 0)
            .path(in: CGRect(x: body.minX, y: body.minY, width: 8, height: h))
        c.fill(spine, with: .color(tint.back))
        var glint = Path()
        glint.move(to: CGPoint(x: body.minX + 9, y: body.minY + 1))
        glint.addLine(to: CGPoint(x: body.maxX - 4, y: body.minY + 1))
        c.stroke(glint, with: .color(.white.opacity(0.4)), style: StrokeStyle(lineWidth: 1, lineCap: .round))
        if label {
            c.fill(Path(roundedRect: CGRect(x: body.minX + 15, y: body.minY + 12, width: 22, height: 11), cornerRadius: 2.5), with: .color(.white.opacity(0.92)))
            var line = Path()
            line.move(to: CGPoint(x: body.minX + 19, y: body.minY + 17.5))
            line.addLine(to: CGPoint(x: body.minX + 32, y: body.minY + 17.5))
            c.stroke(line, with: .color(tint.ink.opacity(0.55)), style: StrokeStyle(lineWidth: 1.4, lineCap: .round))
        }
    }
}

/// Compose's `lerp` of two colours: `fraction` of the way from `start` to `stop`.
private func mixed(_ start: Color, _ stop: Color, _ fraction: CGFloat) -> Color {
    var a: (CGFloat, CGFloat, CGFloat, CGFloat) = (0, 0, 0, 0)
    var b: (CGFloat, CGFloat, CGFloat, CGFloat) = (0, 0, 0, 0)
    UIColor(start).getRed(&a.0, green: &a.1, blue: &a.2, alpha: &a.3)
    UIColor(stop).getRed(&b.0, green: &b.1, blue: &b.2, alpha: &b.3)
    func mix(_ x: CGFloat, _ y: CGFloat) -> CGFloat { x + (y - x) * fraction }
    return Color(red: mix(a.0, b.0), green: mix(a.1, b.1), blue: mix(a.2, b.2), opacity: mix(a.3, b.3))
}
