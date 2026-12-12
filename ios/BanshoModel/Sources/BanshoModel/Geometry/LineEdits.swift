/// Changes to a line by its handles: its start, its middle and its end. The
/// same as Android's `LineEdits`.
public enum LineEdits {
    public static let start = 0
    public static let middle = 1
    public static let end = 2

    /// The line with one of its handles moved to (`x`, `y`), in the line's own
    /// space. An end goes where it is put. The middle bends the line: a
    /// straight line of two points becomes a curve through the point it is
    /// pulled to, as a bent arrow is drawn by hand; a curve or an elbow moves
    /// its middle; a line already drawn through more points moves its middle point.
    public static func moveHandle(_ line: VectorElement, handle: Int, _ x: Float, _ y: Float) -> VectorElement {
        let p = line.points
        let n = line.pointCount
        if n < 2 { return line }
        var out = line
        switch handle {
        case start:
            out.points[0] = x
            out.points[1] = y
        case end:
            out.points[2 * n - 2] = x
            out.points[2 * n - 1] = y
        default:
            if n == 2 {
                out.points = [p[0], p[1], x, y, p[2], p[3]]
                out.lineType = line.lineType == .straight ? .curved : line.lineType
            } else {
                out.points[2 * (n / 2)] = x
                out.points[2 * (n / 2) + 1] = y
            }
        }
        return out
    }
}
