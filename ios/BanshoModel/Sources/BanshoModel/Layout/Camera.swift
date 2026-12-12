/// The view onto the document: `view = document * scale + offset`. The same
/// as Android's `Camera`.
///
/// `scale` is screen points per page point. All pan and zoom maths lives here,
/// free of any UI toolkit, so it is unit tested and shared with the other platforms.
public struct Camera: Equatable, Hashable, Sendable {
    public var scale: Float
    public var offsetX: Float
    public var offsetY: Float

    public init(scale: Float, offsetX: Float, offsetY: Float) {
        self.scale = scale
        self.offsetX = offsetX
        self.offsetY = offsetY
    }

    public func toViewX(_ docX: Float) -> Float { docX * scale + offsetX }

    public func toViewY(_ docY: Float) -> Float { docY * scale + offsetY }

    public func toDocX(_ viewX: Float) -> Float { (viewX - offsetX) / scale }

    public func toDocY(_ viewY: Float) -> Float { (viewY - offsetY) / scale }

    /// Moves the view by a distance measured in screen points.
    public func panned(_ dx: Float, _ dy: Float) -> Camera { Camera(scale: scale, offsetX: offsetX + dx, offsetY: offsetY + dy) }

    /// Changes the zoom to `newScale` while keeping the document point under
    /// the screen position (`focusX`, `focusY`) exactly where it is. This is
    /// what makes a pinch feel anchored to the fingers.
    public func zoomedTo(_ newScale: Float, focusX: Float, focusY: Float) -> Camera {
        let docX = toDocX(focusX)
        let docY = toDocY(focusY)
        return Camera(scale: newScale, offsetX: focusX - docX * newScale, offsetY: focusY - docY * newScale)
    }

    /// Keeps the document on screen.
    ///
    /// On an axis where the content is smaller than the view it is centred
    /// (horizontally) or pinned to the top inset (vertically). Where it is
    /// larger, panning stops when an edge of the content reaches the matching
    /// edge of the view, less the insets.
    public func clamped(
        _ content: Bounds,
        viewWidth: Float,
        viewHeight: Float,
        insetTop: Float = 0,
        insetBottom: Float = 0,
        insetSide: Float = 0
    ) -> Camera {
        if content.isEmpty { return self }
        let contentWidth = content.width * scale
        let contentHeight = content.height * scale
        let availableWidth = viewWidth - insetSide * 2
        let availableHeight = viewHeight - insetTop - insetBottom

        let x: Float
        if contentWidth <= availableWidth {
            x = viewWidth / 2 - content.centerX * scale
        } else {
            let high = insetSide - content.left * scale
            let low = viewWidth - insetSide - content.right * scale
            x = offsetX.kCoerceIn(low, high)
        }
        let y: Float
        if contentHeight <= availableHeight {
            y = insetTop - content.top * scale
        } else {
            let high = insetTop - content.top * scale
            let low = viewHeight - insetBottom - content.bottom * scale
            y = offsetY.kCoerceIn(low, high)
        }
        return Camera(scale: scale, offsetX: x, offsetY: y)
    }

    /// The zoom at which `contentWidth` exactly fills the view between the side insets.
    public static func fitWidthScale(_ contentWidth: Float, viewWidth: Float, insetSide: Float = 0) -> Float {
        let available = viewWidth - insetSide * 2
        if contentWidth <= 0 || available <= 0 { return 1 }
        return available / contentWidth
    }
}
