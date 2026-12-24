import BanshoModel
import CoreGraphics
import Foundation
import PencilKit
#if canImport(UIKit)
import UIKit
typealias PlatformColor = UIColor
#else
import AppKit
typealias PlatformColor = NSColor
#endif

/// Turns Bansho strokes into PencilKit strokes to be drawn, and PencilKit
/// strokes into Bansho strokes to be saved.
///
/// The page file always holds Bansho's own samples (`docs/spec/stroke-format.md`),
/// never PencilKit's drawing, so a note moves freely between the iPhone and iPad
/// app and Android. Each platform shapes the line itself, so the same stroke may
/// look a little different on each: that is accepted.
///
/// A PencilKit stroke's samples are its path's points. Pen angles are carried
/// over in Android's terms: tilt is 0 upright and pi/2 flat (PencilKit's
/// altitude the other way round), and orientation is 0 for a pen whose back
/// end points left, growing clockwise (PencilKit's azimuth is 0 for the back
/// end pointing right).
public enum PencilStrokes {
    /// The force Apple Pencil reports when pressed as hard as it measures, stored as pressure 1.
    public static let fullForce: CGFloat = 4.166_666_7

    /// The PencilKit ink each Bansho brush is drawn with.
    public static func inkType(for kind: BrushKind) -> PKInk.InkType {
        switch kind {
        case .pen: .pen
        case .ballpoint: .monoline
        case .highlighter: .marker
        }
    }

    /// How strongly a highlighter covers what is beneath it: Android's `InkBrushes.HIGHLIGHT_ALPHA`.
    public static let highlightAlpha: CGFloat = 0.38

    /// The ink a brush is drawn with, by the pen in hand and for what is
    /// saved. PencilKit's marker keeps ink beneath it dark, but it covers
    /// everything else on the page (words, pictures) as strongly as its colour
    /// is opaque, so a highlighter's colour is see-through here. The saved
    /// colour stays opaque.
    public static func ink(for brush: BrushSpec) -> PKInk {
        let colour = color(brush.colorArgb)
        return PKInk(inkType(for: brush.kind), color: brush.kind == .highlighter ? colour.withAlphaComponent(highlightAlpha) : colour)
    }

    /// The Bansho brush a PencilKit ink is saved as. Inks Bansho has no brush for are saved as the pen.
    public static func brushKind(for type: PKInk.InkType) -> BrushKind {
        switch type {
        case .marker: .highlighter
        case .monoline: .ballpoint
        default: .pen
        }
    }

    /// How wide one point of a stroke is drawn. A brush's size is its width at
    /// full pressure; the pen narrows as it is pressed more lightly, and a pen
    /// with no pressure (a finger) is drawn as a medium press. The ballpoint and
    /// the highlighter keep one width.
    public static func pointWidth(kind: BrushKind, size: Float, pressure: Float?) -> CGFloat {
        CGFloat(size * widthFactor(kind: kind, pressure: pressure))
    }

    private static func widthFactor(kind: BrushKind, pressure: Float?) -> Float {
        switch kind {
        case .pen: 0.25 + 0.75 * min(max(pressure ?? 0.5, 0), 1).squareRoot()
        case .ballpoint, .highlighter: 1
        }
    }

    /// The size to give a PencilKit point so that it is drawn `width` wide.
    ///
    /// A point's size is not the width of its line, and Apple does not say
    /// so. Measured (PencilKit of macOS 27), the pen and the monoline are
    /// drawn 2 x (size - 2) wide: a point of size 2 or less is not drawn at
    /// all, which is every ordinary line of handwriting if its width is given
    /// as its size. `PencilDrawingTests` measures this again on each run.
    static func pointSize(kind: BrushKind, width: CGFloat) -> CGFloat {
        switch kind {
        case .pen, .ballpoint: width / 2 + 2
        case .highlighter: width
        }
    }

    /// How wide a PencilKit point of this size is drawn: `pointSize` the other way round.
    static func drawnWidth(kind: BrushKind, pointSize: CGFloat) -> CGFloat {
        switch kind {
        case .pen, .ballpoint: max(pointSize - 2, 0) * 2
        case .highlighter: pointSize
        }
    }

    /// The angle the marker's flat tip is held at when the stroke does not
    /// say (a finger, a mouse, a stroke from the web). Half way between flat
    /// and upright, a line across the page and one down it are both as wide as
    /// the brush; at 0 a line across was half as wide.
    static let markerAzimuth: CGFloat = .pi / 4

    /// A PencilKit stroke as a Bansho stroke, its samples already passed through
    /// the stored format, so drawing it again gives exactly what is on disk.
    ///
    /// - Parameters:
    ///   - tool: what drew it. Only a stylus stroke keeps pressure and the pen's angles.
    ///   - size: the brush's width at full pressure, when known (the width of the tool that drew
    ///     it). When nil it is worked out from the widths PencilKit drew the stroke at.
    public static func element(from stroke: PKStroke, tool: InputTool, size: Float?, id: String, z: Int64) throws -> StrokeElement {
        let kind = brushKind(for: stroke.ink.inkType)
        let stylus = tool == .stylus
        var x: [Float] = []
        var y: [Float] = []
        var t: [Int32] = []
        var pressure: [Float] = []
        var tilt: [Float] = []
        var orientation: [Float] = []
        var time: Int32 = 0
        for point in stroke.path {
            x.append(Float(point.location.x))
            y.append(Float(point.location.y))
            // Times never go back, as the stroke format requires.
            let offset = point.timeOffset.isFinite ? point.timeOffset : 0
            time = max(time, Int32(clamping: Int((offset * 1000).rounded())))
            t.append(time)
            if stylus {
                pressure.append(Float(min(max(point.force / fullForce, 0), 1)))
                tilt.append(Float(min(max(.pi / 2 - point.altitude, 0), .pi / 2)))
                orientation.append(turn(Float(point.azimuth) + .pi))
            }
        }
        let raw = StrokePoints(
            x: x,
            y: y,
            t: t,
            pressure: stylus ? pressure : nil,
            tilt: stylus ? tilt : nil,
            orientation: stylus ? orientation : nil,
            tool: tool
        )
        let points = try StrokeCodec.decode(StrokeCodec.encode(raw))
        let width = size ?? drawnSize(of: stroke, kind: kind, points: points)
        return StrokeElement(
            id: id,
            z: z,
            brush: BrushSpec(kind: kind, colorArgb: argb(stroke.ink.color), size: min(max(width, BrushSpec.minSize), BrushSpec.maxSize)),
            points: points,
            transform: Affine(stroke.transform)
        )
    }

    /// A Bansho stroke as a PencilKit stroke to be drawn. `randomSeed` keeps a
    /// stroke's identity while it is redrawn; PencilKit carries it through
    /// moves and copies.
    public static func stroke(from element: StrokeElement, randomSeed: UInt32 = .random(in: 0...UInt32.max)) -> PKStroke {
        let points = element.points
        let kind = element.brush.kind
        let azimuth = kind == .highlighter ? markerAzimuth : 0
        var control: [PKStrokePoint] = []
        control.reserveCapacity(points.count)
        for i in 0..<points.count {
            let pressure = points.pressure?[i]
            let size = pointSize(kind: kind, width: pointWidth(kind: kind, size: element.brush.size, pressure: pressure))
            control.append(
                PKStrokePoint(
                    location: CGPoint(x: CGFloat(points.x[i]), y: CGFloat(points.y[i])),
                    timeOffset: TimeInterval(points.t[i]) / 1000,
                    size: CGSize(width: size, height: size),
                    opacity: 1,
                    force: pressure.map { CGFloat($0) * fullForce } ?? 1,
                    azimuth: points.orientation.map { CGFloat($0[i]) - .pi } ?? azimuth,
                    altitude: points.tilt.map { .pi / 2 - CGFloat($0[i]) } ?? .pi / 2
                )
            )
        }
        let path = PKStrokePath(controlPoints: control, creationDate: Date(timeIntervalSince1970: 0))
        return PKStroke(ink: ink(for: element.brush), path: path, transform: CGAffineTransform(element.transform), mask: nil, randomSeed: randomSeed)
    }

    /// The width at full pressure that the stroke's drawn widths come from: the
    /// middle value, so a stray point does not decide it.
    private static func drawnSize(of stroke: PKStroke, kind: BrushKind, points: StrokePoints) -> Float {
        var sizes: [Float] = []
        for (i, point) in stroke.path.enumerated() {
            let factor = widthFactor(kind: kind, pressure: points.pressure?[i])
            sizes.append(Float(drawnWidth(kind: kind, pointSize: point.size.width)) / factor)
        }
        sizes.sort()
        return sizes.isEmpty ? 2 : sizes[sizes.count / 2]
    }

    /// An angle in [0, 2 pi).
    private static func turn(_ angle: Float) -> Float {
        let full = 2 * Float.pi
        var value = angle.truncatingRemainder(dividingBy: full)
        if value < 0 { value += full }
        return value < full ? value : 0
    }

    /// The ink's colour as opaque sRGB `0xAARRGGBB`.
    static func argb(_ color: PlatformColor) -> UInt32 {
        guard let space = CGColorSpace(name: CGColorSpace.sRGB),
              let converted = color.cgColor.converted(to: space, intent: .defaultIntent, options: nil),
              let parts = converted.components, parts.count >= 3
        else { return 0xFF00_0000 }
        func byte(_ value: CGFloat) -> UInt32 { UInt32((min(max(value, 0), 1) * 255).rounded()) }
        return 0xFF00_0000 | byte(parts[0]) << 16 | byte(parts[1]) << 8 | byte(parts[2])
    }

    static func color(_ argb: UInt32) -> PlatformColor {
        let red = CGFloat((argb >> 16) & 0xFF) / 255
        let green = CGFloat((argb >> 8) & 0xFF) / 255
        let blue = CGFloat(argb & 0xFF) / 255
        #if canImport(UIKit)
        return UIColor(red: red, green: green, blue: blue, alpha: 1)
        #else
        return NSColor(srgbRed: red, green: green, blue: blue, alpha: 1)
        #endif
    }
}

extension Affine {
    public init(_ transform: CGAffineTransform) {
        self.init(
            a: Float(transform.a),
            b: Float(transform.b),
            c: Float(transform.c),
            d: Float(transform.d),
            e: Float(transform.tx),
            f: Float(transform.ty)
        )
    }
}

extension CGAffineTransform {
    public init(_ affine: Affine) {
        self.init(
            a: CGFloat(affine.a),
            b: CGFloat(affine.b),
            c: CGFloat(affine.c),
            d: CGFloat(affine.d),
            tx: CGFloat(affine.e),
            ty: CGFloat(affine.f)
        )
    }
}
