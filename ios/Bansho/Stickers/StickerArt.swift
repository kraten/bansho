import Accelerate
import CoreGraphics
import SwiftUI

/// A sticker's drawing: its own size, in the units the art was drawn in, and
/// the steps that draw it into a box of that size. The steps are lines and
/// curves, so a sticker stays sharp however far a page is zoomed, on screen
/// and in an exported PDF alike. Android records the same steps into a
/// `Picture`; here they are replayed into a SwiftUI `GraphicsContext` (the
/// tray and its cards) or a Core Graphics context (the page, and PDFs).
///
/// A drawing never changes once read, so it may be shared between threads;
/// the shadow masks it keeps for Core Graphics are kept under a lock.
final class StickerArt: @unchecked Sendable {
    /// The drawing's size, in the art's own units.
    let width: CGFloat
    let height: CGFloat
    /// The corner of the art's view box, which the drawing starts from.
    let origin: CGPoint
    let steps: [Step]

    init(width: CGFloat, height: CGFloat, origin: CGPoint, steps: [Step]) {
        self.width = width
        self.height = height
        self.origin = origin
        self.steps = steps
    }

    enum Step {
        /// A drop shadow: the outline of everything a group draws, blurred, moved and tinted.
        case shadow(Shadow)
        /// A shape, filled and then stroked, inside the clips of its mask.
        case shape(Shape)
    }

    struct Shadow {
        let outline: CGPath
        let color: CGColor
        /// The blur's standard deviation, in the art's units; 0 is a sharp shadow.
        let deviation: CGFloat
        let dx: CGFloat
        let dy: CGFloat
    }

    struct Shape {
        let path: CGPath
        let evenOdd: Bool
        /// Applied in turn: each keeps only what lies inside its path, or only what lies outside it.
        let clips: [Clip]
        let fill: Paint?
        let stroke: Stroke?
    }

    struct Clip {
        let path: CGPath
        let evenOdd: Bool
        /// True to keep the inside of the path, false to cut it away.
        let keep: Bool
    }

    enum Paint {
        case color(CGColor)
        case linear(LinearGradient)
    }

    struct LinearGradient {
        let start: CGPoint
        let end: CGPoint
        let colors: [CGColor]
        let locations: [CGFloat]
        let gradient: CGGradient
    }

    struct Stroke {
        let color: CGColor
        let width: CGFloat
        let cap: CGLineCap
        let join: CGLineJoin
        let miter: CGFloat
    }

    /// The box the drawing fills when fitted whole into `rect` and centred in it.
    func fitted(in rect: CGRect) -> CGRect {
        let scale = min(rect.width / width, rect.height / height)
        let drawn = CGSize(width: width * scale, height: height * scale)
        return CGRect(
            x: rect.minX + (rect.width - drawn.width) / 2,
            y: rect.minY + (rect.height - drawn.height) / 2,
            width: drawn.width,
            height: drawn.height
        )
    }

    /// How the art's units are stretched over `rect`. Android records a
    /// drawing on a canvas of whole units and stretches that canvas over the
    /// box, so a drawing of a fractional size is stretched by its rounded-up size.
    private func scale(for rect: CGRect) -> CGSize {
        CGSize(width: rect.width / max(ceil(width), 1), height: rect.height / max(ceil(height), 1))
    }

    // ---- Drawing with SwiftUI -----------------------------------------------------------

    /// Draws the sticker to fill `rect`.
    func draw(in context: GraphicsContext, rect: CGRect) {
        var art = context
        let scale = scale(for: rect)
        art.translateBy(x: rect.minX, y: rect.minY)
        art.scaleBy(x: scale.width, y: scale.height)
        art.translateBy(x: -origin.x, y: -origin.y)
        for step in steps {
            switch step {
            case .shadow(let shadow):
                var layer = art
                if shadow.deviation > 0 { layer.addFilter(.blur(radius: shadow.deviation)) }
                layer.translateBy(x: shadow.dx, y: shadow.dy)
                layer.fill(Path(shadow.outline), with: .color(Color(cgColor: shadow.color)))
            case .shape(let shape):
                var layer = art
                for clip in shape.clips {
                    layer.clip(to: Path(clip.path), style: FillStyle(eoFill: clip.evenOdd), options: clip.keep ? [] : .inverse)
                }
                let path = Path(shape.path)
                if let fill = shape.fill {
                    layer.fill(path, with: shading(fill), style: FillStyle(eoFill: shape.evenOdd))
                }
                if let stroke = shape.stroke {
                    layer.stroke(
                        path,
                        with: .color(Color(cgColor: stroke.color)),
                        style: StrokeStyle(lineWidth: stroke.width, lineCap: stroke.cap, lineJoin: stroke.join, miterLimit: stroke.miter)
                    )
                }
            }
        }
    }

    private func shading(_ paint: Paint) -> GraphicsContext.Shading {
        switch paint {
        case .color(let color):
            .color(Color(cgColor: color))
        case .linear(let linear):
            .linearGradient(
                Gradient(stops: zip(linear.colors, linear.locations).map { Gradient.Stop(color: Color(cgColor: $0), location: $1) }),
                startPoint: linear.start,
                endPoint: linear.end
            )
        }
    }

    // ---- Drawing with Core Graphics -----------------------------------------------------

    /// Draws the sticker to fill `rect`, in a context whose user space has y
    /// running down, as UIKit's drawing contexts and PDF renderers have it.
    func draw(in context: CGContext, rect: CGRect) {
        context.saveGState()
        defer { context.restoreGState() }
        let scale = scale(for: rect)
        context.translateBy(x: rect.minX, y: rect.minY)
        context.scaleBy(x: scale.width, y: scale.height)
        context.translateBy(x: -origin.x, y: -origin.y)
        for (index, step) in steps.enumerated() {
            switch step {
            case .shadow(let shadow):
                castShadow(shadow, index: index, in: context)
            case .shape(let shape):
                context.saveGState()
                for clip in shape.clips { apply(clip, to: context) }
                if let fill = shape.fill {
                    switch fill {
                    case .color(let color):
                        context.addPath(shape.path)
                        context.setFillColor(color)
                        context.fillPath(using: shape.evenOdd ? .evenOdd : .winding)
                    case .linear(let linear):
                        context.saveGState()
                        context.addPath(shape.path)
                        context.clip(using: shape.evenOdd ? .evenOdd : .winding)
                        context.drawLinearGradient(
                            linear.gradient,
                            start: linear.start,
                            end: linear.end,
                            options: [.drawsBeforeStartLocation, .drawsAfterEndLocation]
                        )
                        context.restoreGState()
                    }
                }
                if let stroke = shape.stroke {
                    context.addPath(shape.path)
                    context.setStrokeColor(stroke.color)
                    context.setLineWidth(stroke.width)
                    context.setLineCap(stroke.cap)
                    context.setLineJoin(stroke.join)
                    context.setMiterLimit(stroke.miter)
                    context.strokePath()
                }
                context.restoreGState()
            }
        }
    }

    private func apply(_ clip: Clip, to context: CGContext) {
        if clip.keep {
            context.addPath(clip.path)
            context.clip(using: clip.evenOdd ? .evenOdd : .winding)
            return
        }
        // Core Graphics cannot clip to the outside of a path, so the outside is
        // made a shape of its own: a box round everything, with the path (made
        // to need no fill rule of its own) as a hole in it.
        let hole = clip.evenOdd ? clip.path : clip.path.normalized(using: .winding)
        var box = context.boundingBoxOfClipPath
        if box.isNull || box.isInfinite || box.width > 1e6 || box.height > 1e6 {
            box = hole.boundingBox.insetBy(dx: -1e4, dy: -1e4)
        }
        let outside = CGMutablePath()
        outside.addRect(box.union(hole.boundingBox).insetBy(dx: -1, dy: -1))
        outside.addPath(hole)
        context.addPath(outside)
        context.clip(using: .evenOdd)
    }

    /// A shadow for Core Graphics. Its own shadows are measured in the
    /// context's base space, which UIKit sets to its points and which no
    /// public call reveals, so the shadow is made here instead: the outline is
    /// drawn into a grey mask in the drawing's own units, at about the
    /// resolution it lands at, blurred, and the shadow's colour is painted
    /// through it. Like everything else it then goes through the context's
    /// transform, so it sits right in any context: a view, an image, a PDF.
    private func castShadow(_ shadow: Shadow, index: Int, in context: CGContext) {
        let toDevice = context.ctm
        let deviceScale = sqrt(abs(toDevice.a * toDevice.d - toDevice.b * toDevice.c))
        guard deviceScale.isFinite, deviceScale > 0 else { return }
        guard let mask = shadowMask(shadow, index: index, deviceScale: deviceScale) else { return }
        context.saveGState()
        defer { context.restoreGState() }
        context.clip(to: mask.rect, mask: mask.image)
        context.setFillColor(shadow.color)
        context.fill(mask.rect)
    }

    private struct ShadowMask {
        let level: Int
        let rect: CGRect
        let image: CGImage
    }

    /// The blurred masks made so far, one for each shadow, at the last resolution asked for.
    private var shadowMasks: [Int: ShadowMask] = [:]
    private let shadowLock = NSLock()

    /// The mask for a shadow, at a power of two pixels to the unit, at least
    /// as fine as the device's: a mask serves every zoom up to twice its own.
    private func shadowMask(_ shadow: Shadow, index: Int, deviceScale: CGFloat) -> ShadowMask? {
        let reach = shadow.deviation * 3 + 1
        let rect = shadow.outline.boundingBox
            .offsetBy(dx: shadow.dx, dy: shadow.dy)
            .insetBy(dx: -reach, dy: -reach)
        guard !rect.isNull, rect.width > 0, rect.height > 0 else { return nil }
        var level = Int(ceil(log2(deviceScale)))
        // A mask is never more than 2048 pixels on its longer side.
        while level > -12, max(rect.width, rect.height) * pow(2, CGFloat(level)) > 2048 { level -= 1 }
        shadowLock.lock()
        let kept = shadowMasks[index]
        shadowLock.unlock()
        if let kept, kept.level == level { return kept }

        let perUnit = pow(2, CGFloat(level))
        let width = max(Int(ceil(rect.width * perUnit)), 1)
        let height = max(Int(ceil(rect.height * perUnit)), 1)
        guard let drawing = CGContext(
            data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: 0,
            space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue
        ) else { return nil }
        // The mask's rows run up the drawing's own y, as an image drawn into `rect` is read back.
        drawing.scaleBy(x: CGFloat(width) / rect.width, y: CGFloat(height) / rect.height)
        drawing.translateBy(x: -rect.minX + shadow.dx, y: -rect.minY + shadow.dy)
        drawing.addPath(shadow.outline)
        drawing.setFillColor(gray: 1, alpha: 1)
        drawing.fillPath()
        if shadow.deviation > 0 { blur(drawing, deviation: shadow.deviation * perUnit) }
        guard let image = drawing.makeImage() else { return nil }
        let mask = ShadowMask(level: level, rect: rect, image: image)
        shadowLock.lock()
        shadowMasks[index] = mask
        shadowLock.unlock()
        return mask
    }

    /// A Gaussian blur of the given deviation, in pixels, as three box blurs
    /// whose widths add up to the same spread.
    private func blur(_ drawing: CGContext, deviation: CGFloat) {
        guard let data = drawing.data else { return }
        var source = vImage_Buffer(data: data, height: vImagePixelCount(drawing.height), width: vImagePixelCount(drawing.width), rowBytes: drawing.bytesPerRow)
        guard let spare = malloc(drawing.bytesPerRow * drawing.height) else { return }
        defer { free(spare) }
        var target = vImage_Buffer(data: spare, height: source.height, width: source.width, rowBytes: source.rowBytes)
        for width in StickerArt.boxes(for: deviation) where width > 1 {
            let side = UInt32(width)
            vImageBoxConvolve_Planar8(&source, &target, nil, 0, 0, side, side, 0, vImage_Flags(kvImageEdgeExtend))
            swap(&source.data, &target.data)
        }
        if source.data != data { memcpy(data, source.data, drawing.bytesPerRow * drawing.height) }
    }

    /// The widths, all odd, of three box blurs that together spread as a
    /// Gaussian of this deviation (Kovesi's construction).
    static func boxes(for deviation: CGFloat) -> [Int] {
        let passes = 3.0
        let sigma = Double(deviation)
        let ideal = (12 * sigma * sigma / passes + 1).squareRoot()
        var lower = Int(ideal.rounded(.down))
        if lower % 2 == 0 { lower -= 1 }
        lower = max(lower, 1)
        let upper = lower + 2
        let l = Double(lower)
        let lowerCount = Int(((12 * sigma * sigma - passes * l * l - 4 * passes * l - 3 * passes) / (-4 * l - 4)).rounded())
        return (0..<3).map { $0 < lowerCount ? lower : upper }
    }
}
