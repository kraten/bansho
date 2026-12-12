import BanshoModel
import Foundation

// What each kind of thing on a page does when it is moved, sized, turned,
// recoloured or copied: Android's `PageItem` and its kinds (`InkElement`,
// `StickerItem`, `TextItem`, `ImageItem`, `VectorItem`, `WebItem`,
// `TableItem`), as functions on the model's `PageElement`.

extension PageElement {
    /// The same thing moved, turned or enlarged. A shape, a line, a card or
    /// a table takes an enlargement into its box (or its points, or its
    /// columns), so its outline, its words and its arrowheads keep their size;
    /// ink, stickers, words and pictures carry it in their transform.
    @MainActor
    func placed(by transform: Affine) -> PageElement {
        switch self {
        case let .vector(e): .vector(VectorShapes.reshaped(e, transform))
        case let .web(e): .web(WebCards.resized(e, transform))
        case let .table(e): .table(Tables.resized(e, transform))
        default: withTransform(transform)
        }
    }

    /// A copy under a new identity, placed by `transform`, which is taken in as `placed(by:)` takes it.
    @MainActor
    func copied(id: String, pageId: String, z: Int64, transform: Affine) -> PageElement {
        duplicated(id: id, pageId: pageId, z: z, transform: self.transform).placed(by: transform)
    }

    /// The same thing in another colour, or nil when it takes no colour or
    /// already has it: ink, words, the outline of a shape or line, a table's
    /// words, and line art among the stickers (the arrows). A picture, a card
    /// and a sticker that is a picture stay as they are.
    @MainActor
    func recoloured(_ argb: UInt32) -> PageElement? {
        switch self {
        case var .stroke(e):
            e.brush = BrushSpec(kind: e.brush.kind, colorArgb: argb, size: e.brush.size)
            return e.brush.colorArgb == stroke?.brush.colorArgb ? nil : .stroke(e)
        case var .sticker(e):
            guard StickerShelf.shared.isTintable(e.sticker), e.tint != argb else { return nil }
            e.tint = argb
            return .sticker(e)
        case var .text(e):
            guard e.color != argb else { return nil }
            e.color = argb
            return .text(e)
        case var .vector(e):
            guard e.style.strokeColor != argb else { return nil }
            e.style.strokeColor = argb
            return .vector(e)
        case var .table(e):
            guard e.color != argb else { return nil }
            e.color = argb
            return .table(e)
        case .image, .web:
            return nil
        }
    }

    /// True when this thing takes a colour from the selection's Colour.
    @MainActor
    var takesColour: Bool {
        switch self {
        case .stroke, .text, .vector: true
        case let .sticker(e): StickerShelf.shared.isTintable(e.sticker)
        case .table: false
        case .image, .web: false
        }
    }
}

