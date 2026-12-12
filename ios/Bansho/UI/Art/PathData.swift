import CoreGraphics
import Foundation
import SwiftUI

/// SVG path data, the `d` of a `<path>`, read into a path: what Android reads
/// with Compose's `PathParser`.
///
/// Every command is understood, in both cases (upper case absolute, lower case
/// relative to the current point): M L H V C S Q T A Z. A command's letter may
/// be left out when it repeats, and pairs after a move are lines. Numbers are
/// read the way SVG writes them, so `1.5.5` is two numbers and `-.5e-3` one,
/// and an arc's two flags may be packed against what follows them. Arcs become
/// cubic Béziers, each at most a quarter turn, with radii too small to reach
/// their end point scaled up as SVG says.
enum PathData {
    /// What was wrong with path data, and where.
    struct Unreadable: Error, CustomStringConvertible {
        let description: String
    }

    /// The path `d` describes, for SwiftUI. Meant for the app's own drawings,
    /// whose data is known to be good: data that goes wrong ends the path there.
    static func path(_ d: String) -> Path {
        Path(cgPath(d))
    }

    /// The path `d` describes, for Core Graphics. As forgiving as `path(_:)`.
    static func cgPath(_ d: String) -> CGPath {
        let path = CGMutablePath()
        do {
            try read(d, into: path)
        } catch {
            assertionFailure("path data cannot be read: \(error)")
        }
        return path
    }

    /// Reads `d`, refusing anything that is not well formed.
    static func parse(_ d: String) throws -> CGMutablePath {
        let path = CGMutablePath()
        try read(d, into: path)
        return path
    }

    // ---- Reading ---------------------------------------------------------------------

    private static func read(_ d: String, into path: CGMutablePath) throws {
        var scanner = Scanner(Array(d.utf8))
        var command: UInt8 = 0
        var current = CGPoint.zero
        var start = CGPoint.zero
        // The second control point of the last cubic, and the control point of the last quadratic,
        // which S and T reflect. Nil when the command before was of another kind.
        var lastCubic: CGPoint?
        var lastQuad: CGPoint?
        // A path that closed starts its next piece where it started, unless a move says otherwise.
        var needsMove = true

        func begin() {
            if needsMove {
                path.move(to: current)
                needsMove = false
            }
        }

        while true {
            scanner.skipSeparators()
            guard let next = scanner.peek() else { break }
            if Scanner.isCommand(next) {
                command = next
                scanner.advance()
            } else if Scanner.startsNumber(next) {
                switch command {
                case 0: throw Unreadable(description: "a number before any command, at \(scanner.index)")
                case UInt8(ascii: "Z"), UInt8(ascii: "z"):
                    throw Unreadable(description: "a number after a close, at \(scanner.index)")
                // Pairs after a move are lines.
                case UInt8(ascii: "M"): command = UInt8(ascii: "L")
                case UInt8(ascii: "m"): command = UInt8(ascii: "l")
                default: break
                }
            } else {
                throw Unreadable(description: "an unknown command '\(Character(UnicodeScalar(next)))' at \(scanner.index)")
            }

            let relative = command >= UInt8(ascii: "a")
            let base = relative ? current : .zero
            var cubic: CGPoint?
            var quad: CGPoint?

            switch command | 0x20 {
            case UInt8(ascii: "m"):
                let to = try scanner.point(base)
                path.move(to: to)
                current = to
                start = to
                needsMove = false
            case UInt8(ascii: "l"):
                let to = try scanner.point(base)
                begin()
                path.addLine(to: to)
                current = to
            case UInt8(ascii: "h"):
                let x = try scanner.number() + base.x
                begin()
                current = CGPoint(x: x, y: current.y)
                path.addLine(to: current)
            case UInt8(ascii: "v"):
                let y = try scanner.number() + base.y
                begin()
                current = CGPoint(x: current.x, y: y)
                path.addLine(to: current)
            case UInt8(ascii: "c"):
                let c1 = try scanner.point(base)
                let c2 = try scanner.point(base)
                let to = try scanner.point(base)
                begin()
                path.addCurve(to: to, control1: c1, control2: c2)
                cubic = c2
                current = to
            case UInt8(ascii: "s"):
                let c2 = try scanner.point(base)
                let to = try scanner.point(base)
                let c1 = lastCubic.map { CGPoint(x: 2 * current.x - $0.x, y: 2 * current.y - $0.y) } ?? current
                begin()
                path.addCurve(to: to, control1: c1, control2: c2)
                cubic = c2
                current = to
            case UInt8(ascii: "q"):
                let control = try scanner.point(base)
                let to = try scanner.point(base)
                begin()
                path.addQuadCurve(to: to, control: control)
                quad = control
                current = to
            case UInt8(ascii: "t"):
                let to = try scanner.point(base)
                let control = lastQuad.map { CGPoint(x: 2 * current.x - $0.x, y: 2 * current.y - $0.y) } ?? current
                begin()
                path.addQuadCurve(to: to, control: control)
                quad = control
                current = to
            case UInt8(ascii: "a"):
                let rx = try scanner.number()
                let ry = try scanner.number()
                let rotation = try scanner.number()
                let large = try scanner.flag()
                let sweep = try scanner.flag()
                let to = try scanner.point(base)
                begin()
                arc(path, from: current, to: to, rx: rx, ry: ry, degrees: rotation, large: large, sweep: sweep)
                current = to
            case UInt8(ascii: "z"):
                if !needsMove { path.closeSubpath() }
                current = start
                needsMove = true
            default:
                throw Unreadable(description: "an unknown command at \(scanner.index)")
            }
            lastCubic = cubic
            lastQuad = quad
        }
    }

    /// Adds the arc from `from` to `to` as SVG's `A` describes it: endpoint to
    /// centre parameterisation (SVG 1.1, appendix F.6.5 and F.6.6), then one
    /// cubic for each quarter turn or less.
    private static func arc(
        _ path: CGMutablePath, from: CGPoint, to: CGPoint,
        rx: CGFloat, ry: CGFloat, degrees: CGFloat, large: Bool, sweep: Bool
    ) {
        if from == to { return }
        var rx = abs(rx)
        var ry = abs(ry)
        if rx == 0 || ry == 0 {
            path.addLine(to: to)
            return
        }
        let phi = degrees * .pi / 180
        let cosPhi = cos(phi)
        let sinPhi = sin(phi)
        let halfX = (from.x - to.x) / 2
        let halfY = (from.y - to.y) / 2
        let x1 = cosPhi * halfX + sinPhi * halfY
        let y1 = -sinPhi * halfX + cosPhi * halfY
        // Radii too small to span the two points grow until they just do.
        let lambda = (x1 * x1) / (rx * rx) + (y1 * y1) / (ry * ry)
        if lambda > 1 {
            let grow = lambda.squareRoot()
            rx *= grow
            ry *= grow
        }
        let rx2 = rx * rx
        let ry2 = ry * ry
        let numerator = rx2 * ry2 - rx2 * y1 * y1 - ry2 * x1 * x1
        let denominator = rx2 * y1 * y1 + ry2 * x1 * x1
        var coefficient = denominator == 0 ? 0 : max(0, numerator / denominator).squareRoot()
        if large == sweep { coefficient = -coefficient }
        let cx1 = coefficient * rx * y1 / ry
        let cy1 = -coefficient * ry * x1 / rx
        let cx = cosPhi * cx1 - sinPhi * cy1 + (from.x + to.x) / 2
        let cy = sinPhi * cx1 + cosPhi * cy1 + (from.y + to.y) / 2

        let ux = (x1 - cx1) / rx
        let uy = (y1 - cy1) / ry
        let vx = (-x1 - cx1) / rx
        let vy = (-y1 - cy1) / ry
        let startAngle = atan2(uy, ux)
        var sweepAngle = atan2(ux * vy - uy * vx, ux * vx + uy * vy)
        if !sweep && sweepAngle > 0 {
            sweepAngle -= 2 * .pi
        } else if sweep && sweepAngle < 0 {
            sweepAngle += 2 * .pi
        }

        // A point on the unit circle, carried onto the ellipse.
        func place(_ x: CGFloat, _ y: CGFloat) -> CGPoint {
            CGPoint(x: cx + rx * x * cosPhi - ry * y * sinPhi, y: cy + rx * x * sinPhi + ry * y * cosPhi)
        }

        let pieces = max(1, Int((abs(sweepAngle) / (.pi / 2) - 1e-9).rounded(.up)))
        let step = sweepAngle / CGFloat(pieces)
        let handle = 4 / 3 * tan(step / 4)
        var angle = startAngle
        for piece in 0..<pieces {
            let next = angle + step
            let c1 = place(cos(angle) - handle * sin(angle), sin(angle) + handle * cos(angle))
            let c2 = place(cos(next) + handle * sin(next), sin(next) - handle * cos(next))
            let end = piece == pieces - 1 ? to : place(cos(next), sin(next))
            path.addCurve(to: end, control1: c1, control2: c2)
            angle = next
        }
    }

    /// Reads the numbers and flags of path data, one byte at a time.
    private struct Scanner {
        let bytes: [UInt8]
        var index = 0

        init(_ bytes: [UInt8]) {
            self.bytes = bytes
        }

        func peek() -> UInt8? { index < bytes.count ? bytes[index] : nil }

        mutating func advance() { index += 1 }

        static func isSpace(_ byte: UInt8) -> Bool {
            byte == 0x20 || byte == 0x09 || byte == 0x0A || byte == 0x0D || byte == 0x0C
        }

        static func isDigit(_ byte: UInt8) -> Bool { byte >= 0x30 && byte <= 0x39 }

        static func isCommand(_ byte: UInt8) -> Bool {
            switch byte | 0x20 {
            case UInt8(ascii: "m"), UInt8(ascii: "l"), UInt8(ascii: "h"), UInt8(ascii: "v"),
                 UInt8(ascii: "c"), UInt8(ascii: "s"), UInt8(ascii: "q"), UInt8(ascii: "t"),
                 UInt8(ascii: "a"), UInt8(ascii: "z"):
                // `| 0x20` folds case only for letters.
                return (byte >= 0x41 && byte <= 0x5A) || (byte >= 0x61 && byte <= 0x7A)
            default:
                return false
            }
        }

        static func startsNumber(_ byte: UInt8) -> Bool {
            isDigit(byte) || byte == UInt8(ascii: "-") || byte == UInt8(ascii: "+") || byte == UInt8(ascii: ".")
        }

        mutating func skipSeparators() {
            while let byte = peek(), Scanner.isSpace(byte) || byte == UInt8(ascii: ",") { index += 1 }
        }

        mutating func number() throws -> CGFloat {
            skipSeparators()
            let begin = index
            if let sign = peek(), sign == UInt8(ascii: "-") || sign == UInt8(ascii: "+") { index += 1 }
            var digits = 0
            while let byte = peek(), Scanner.isDigit(byte) {
                index += 1
                digits += 1
            }
            if peek() == UInt8(ascii: ".") {
                index += 1
                while let byte = peek(), Scanner.isDigit(byte) {
                    index += 1
                    digits += 1
                }
            }
            guard digits > 0 else {
                throw Unreadable(description: "a number expected at \(begin)")
            }
            // An exponent only when digits follow it.
            if let e = peek(), e == UInt8(ascii: "e") || e == UInt8(ascii: "E") {
                var look = index + 1
                if look < bytes.count, bytes[look] == UInt8(ascii: "-") || bytes[look] == UInt8(ascii: "+") { look += 1 }
                if look < bytes.count, Scanner.isDigit(bytes[look]) {
                    index = look
                    while let byte = peek(), Scanner.isDigit(byte) { index += 1 }
                }
            }
            let text = String(decoding: bytes[begin..<index], as: UTF8.self)
            guard let value = Double(text), value.isFinite else {
                throw Unreadable(description: "the number '\(text)' at \(begin)")
            }
            return CGFloat(value)
        }

        mutating func point(_ base: CGPoint) throws -> CGPoint {
            let x = try number()
            let y = try number()
            return CGPoint(x: base.x + x, y: base.y + y)
        }

        /// An arc's flag: one `0` or `1`, which may touch what follows it.
        mutating func flag() throws -> Bool {
            skipSeparators()
            switch peek() {
            case UInt8(ascii: "0"):
                index += 1
                return false
            case UInt8(ascii: "1"):
                index += 1
                return true
            default:
                throw Unreadable(description: "an arc flag expected at \(index)")
            }
        }
    }
}
