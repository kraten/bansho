/// A 2D affine transform from an element's own space to the page:
/// `x' = a x + c y + e`, `y' = b x + d y + f`. The same as Android's `Affine`.
public struct Affine: Equatable, Sendable {
    public var a: Float
    public var b: Float
    public var c: Float
    public var d: Float
    public var e: Float
    public var f: Float

    public init(a: Float = 1, b: Float = 0, c: Float = 0, d: Float = 1, e: Float = 0, f: Float = 0) {
        self.a = a
        self.b = b
        self.c = c
        self.d = d
        self.e = e
        self.f = f
    }

    public static let identity = Affine()

    /// The six numbers in the order the linked-folder format writes them.
    public var values: [Float] { [a, b, c, d, e, f] }

    public init?(values: [Float]) {
        guard values.count == 6, values.allSatisfy(\.isFinite) else { return nil }
        self.init(a: values[0], b: values[1], c: values[2], d: values[3], e: values[4], f: values[5])
    }
}
