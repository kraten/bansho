/// A stroke on a page: its samples, the brush that draws them, where it sits
/// in the stacking order and how its own space maps to the page. The same as
/// Android's `StrokeElement`.
public struct StrokeElement: Equatable, Hashable, Sendable {
    public var id: String
    /// The page the stroke is on.
    public var pageId: String
    /// Stacking order: larger draws on top.
    public var z: Int64
    public var brush: BrushSpec
    public var points: StrokePoints
    public var transform: Affine
    /// The shape the stroke was drawn as, kept so it can be re-edited; nil for handwriting.
    public var shape: ShapeKind?
    /// Where touching the stroke leads (see ``Links``), or nil.
    public var link: String?

    public init(
        id: String,
        pageId: String,
        z: Int64,
        brush: BrushSpec,
        points: StrokePoints,
        transform: Affine = .identity,
        shape: ShapeKind? = nil,
        link: String? = nil
    ) {
        self.id = id
        self.pageId = pageId
        self.z = z
        self.brush = brush
        self.points = points
        self.transform = transform
        self.shape = shape
        self.link = link
    }

    /// A stroke not yet on a page, as the interim ``PageFile`` keeps them.
    public init(id: String, z: Int64, brush: BrushSpec, points: StrokePoints, transform: Affine = .identity) {
        self.init(id: id, pageId: "", z: z, brush: brush, points: points, transform: transform)
    }

    /// The area the stroke covers on the page: its samples, half the brush
    /// width on every side, through its transform.
    public var bounds: Bounds {
        points.bounds.inflate(brush.size / 2).transformed(transform)
    }
}
