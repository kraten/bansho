/// A stroke on a page: its samples, the brush that draws them, where it sits
/// in the stacking order and how its own space maps to the page.
public struct StrokeElement: Equatable, Sendable {
    public var id: String
    /// Stacking order: larger draws on top.
    public var z: Int64
    public var brush: BrushSpec
    public var points: StrokePoints
    public var transform: Affine

    public init(id: String, z: Int64, brush: BrushSpec, points: StrokePoints, transform: Affine = .identity) {
        self.id = id
        self.z = z
        self.brush = brush
        self.points = points
        self.transform = transform
    }
}
