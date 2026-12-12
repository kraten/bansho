import BanshoModel
import Foundation

/// The box round a selection, Android's `SelectionFrame`: its centre, half
/// its width and height, and how far it has turned, in radians, in page
/// points or in view points. It turns with what it holds, so after a turn
/// the handles stay on its corners instead of on a wider upright box round it.
struct SelectionFrame: Equatable {
    var cx: Float
    var cy: Float
    var halfW: Float
    var halfH: Float
    var angle: Float

    /// A box's corners, in drawing order, as signs along its two axes.
    static let corners: [(Float, Float)] = [(-1, -1), (1, -1), (1, 1), (-1, 1)]

    /// A turn settles on every eighth of a circle, upright and square among them, when it comes this close (4 degrees).
    static let snap: Float = 0.07
    static let step: Float = .pi / 4

    /// The frame carried by `delta`: a move, a turn about a point, or an even enlargement.
    func after(_ delta: Affine) -> SelectionFrame {
        if delta.isIdentity { return self }
        // The frame's own axes, carried: their new lengths stretch it, the first one's new direction turns it.
        let ax = delta.a * cos(angle) + delta.c * sin(angle)
        let ay = delta.b * cos(angle) + delta.d * sin(angle)
        let bx = -delta.a * sin(angle) + delta.c * cos(angle)
        let by = -delta.b * sin(angle) + delta.d * cos(angle)
        return SelectionFrame(
            cx: delta.mapX(cx, cy),
            cy: delta.mapY(cx, cy),
            halfW: halfW * hypotf(ax, ay),
            halfH: halfH * hypotf(bx, by),
            angle: atan2(ay, ax)
        )
    }

    /// Stretches the frame to put its bottom-right corner at (`x`, `y`), its
    /// top-left corner staying put, along its own axes. Never smaller than
    /// `least` either way.
    func stretchTo(_ x: Float, _ y: Float, least: Float) -> Affine {
        let anchorX = pointX(-halfW, -halfH)
        let anchorY = pointY(-halfW, -halfH)
        let dx = x - anchorX
        let dy = y - anchorY
        let along = dx * cos(angle) + dy * sin(angle)
        let across = -dx * sin(angle) + dy * cos(angle)
        let width = max(2 * halfW, 1e-3)
        let height = max(2 * halfH, 1e-3)
        let sx = max(along / width, least / width)
        let sy = max(across / height, least / height)
        return Affine.translation(-anchorX, -anchorY)
            .then(Affine.rotation(-angle))
            .then(Affine.scale(sx, sy))
            .then(Affine.rotation(angle))
            .then(Affine.translation(anchorX, anchorY))
    }

    /// Where the point (`lx`, `ly`) along the frame's own axes from its centre stands.
    func pointX(_ lx: Float, _ ly: Float) -> Float { cx + lx * cos(angle) - ly * sin(angle) }
    func pointY(_ lx: Float, _ ly: Float) -> Float { cy + lx * sin(angle) + ly * cos(angle) }

    func contains(_ x: Float, _ y: Float) -> Bool {
        let dx = x - cx
        let dy = y - cy
        let along = dx * cos(angle) + dy * sin(angle)
        let across = -dx * sin(angle) + dy * cos(angle)
        return abs(along) <= halfW && abs(across) <= halfH
    }

    /// The turn in whole degrees, from -179 to 180.
    var degrees: Int {
        var d = Int((Double(angle) * 180 / .pi).rounded()) % 360
        if d > 180 { d -= 360 }
        if d <= -180 { d += 360 }
        return d
    }

    /// The frame that hugs a box of `width` by `height` placed by `transform`, turned with it.
    static func hugging(_ width: Float, _ height: Float, _ transform: Affine) -> SelectionFrame {
        SelectionFrame(
            cx: transform.mapX(width / 2, height / 2),
            cy: transform.mapY(width / 2, height / 2),
            halfW: width / 2 * hypotf(transform.a, transform.b),
            halfH: height / 2 * hypotf(transform.c, transform.d),
            angle: atan2(transform.b, transform.a)
        )
    }

    static func around(_ bounds: Bounds) -> SelectionFrame {
        SelectionFrame(cx: bounds.centerX, cy: bounds.centerY, halfW: bounds.width / 2, halfH: bounds.height / 2, angle: 0)
    }

    /// `angle`, settled on the nearest eighth of a turn when it is within `snap` of one.
    static func snapped(_ angle: Float) -> Float {
        let nearest = (angle / step).rounded() * step
        return abs(angle - nearest) <= snap ? nearest : angle
    }
}
