#if DEBUG
import BanshoModel
import SwiftUI
import UIKit

/// The canvas's drawings on their own, at the sizes Android's tests draw
/// them (`VectorItemTest`, `WebItemsTest`, `SelectionChromeTest`), for
/// checking against Android's renders: `BANSHO_SCENE=canvas-<name>`. With
/// `BANSHO_GALLERY=<png>` the drawing is also written there at Android's
/// exact pixel size.
struct CanvasGallery: View {
    let name: String

    var body: some View {
        let picture = CanvasGallery.render(name)
        VStack {
            if let picture {
                Image(uiImage: picture).resizable().frame(width: picture.size.width, height: picture.size.height)
            }
            Spacer()
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(Color.white)
        .onAppear {
            if let path = Snapshot.environment["BANSHO_GALLERY"], let picture {
                try? picture.pngData()?.write(to: URL(fileURLWithPath: path))
            }
        }
    }

    /// The drawing: its size in points and how many pixels a point, as Android's test bitmap is.
    @MainActor
    static func render(_ name: String) -> UIImage? {
        switch name {
        case "vector-items": return draw(CGSize(width: 560, height: 200), scale: 1, vectorItems)
        case "web-cards": return draw(CGSize(width: 760, height: 560), scale: 2, webCards)
        case "selection-upright": return draw(CGSize(width: 300, height: 280), scale: 2) { selection($0, degrees: 0, turning: false) }
        case "selection-turning-30": return draw(CGSize(width: 300, height: 280), scale: 2) { selection($0, degrees: 30, turning: true) }
        case "selection-turned-dark": return draw(CGSize(width: 300, height: 280), scale: 2) { selection($0, degrees: -45, turning: false, dark: true) }
        case "selection-line-handles":
            return draw(CGSize(width: 300, height: 280), scale: 2) { context in
                selection(context, degrees: 0, turning: false)
                SelectionChrome.drawPoints(context, points: [CGPoint(x: 75, y: 185), CGPoint(x: 150, y: 120), CGPoint(x: 225, y: 185)], color: EditorCanvasView.overlayOnLight, darkPaper: false)
            }
        default: return nil
        }
    }

    @MainActor
    private static func draw(_ size: CGSize, scale: CGFloat, _ body: (CGContext) -> Void) -> UIImage {
        let format = UIGraphicsImageRendererFormat()
        format.scale = scale
        format.opaque = true
        return UIGraphicsImageRenderer(size: size, format: format).image { context in
            UIColor.white.setFill()
            context.fill(CGRect(origin: .zero, size: size))
            body(context.cgContext)
        }
    }

    /// Android's `shapesDrawOnAnAndroidCanvas`.
    @MainActor
    private static func vectorItems(_ context: CGContext) {
        let ink = Defaults.inkBlack
        func box(_ kind: VectorKind, _ style: VectorStyle, x: Float) -> VectorElement {
            VectorElement(id: "v", pageId: "p", z: 0, kind: kind, style: style, seed: 42, width: 100, height: 60, transform: Affine.translation(x, 30))
        }
        let items = [
            box(.rectangle, VectorStyle(strokeColor: ink, roundEdges: true), x: 20),
            box(.diamond, VectorStyle(strokeColor: 0xFF19_71C2, fillColor: 0xFFA5_D8FF, fillStyle: .hachure), x: 140),
            box(.ellipse, VectorStyle(strokeColor: ink, strokeStyle: .dashed, roughness: 2), x: 260),
            VectorElement(
                id: "l", pageId: "p", z: 0, kind: .line, style: VectorStyle(strokeColor: ink, strokeWidth: 2), seed: 9,
                points: [0, 60, 60, 0, 120, 60], lineType: .curved, endHead: .arrow, transform: Affine.translation(400, 40)
            ),
        ]
        for item in items {
            context.saveGState()
            context.concatenate(CGAffineTransform(item.transform))
            VectorPainter.draw(item, in: context)
            context.restoreGState()
        }
    }

    /// Android's `cardsAndATableAsTheyStandOnAPage`.
    @MainActor
    private static func webCards(_ context: CGContext) {
        let picture = CanvasPictures.decode(CanvasScenes.landscape())
        func web(_ kind: WebKind, _ title: String, _ description: String = "", picture withPicture: Bool = true, site: String = "en.wikipedia.org") -> WebElement {
            let (w, h) = WebCards.defaultSize(kind, title: title)
            return WebElement(id: "w", pageId: "p", z: 0, kind: kind, url: "https://en.wikipedia.org/wiki/Mitochondrion", title: title, description: description, site: site, image: nil, width: w, height: h)
        }
        func at(_ x: CGFloat, _ y: CGFloat, _ body: () -> Void) {
            context.saveGState()
            context.translateBy(x: x, y: y)
            body()
            context.restoreGState()
        }
        at(20, 20) { WebCards.draw(web(.link, "Mitochondrion \u{2013} Wikipedia"), picture: nil, darkPaper: false, in: context) }
        at(20, 60) {
            WebCards.draw(web(.card, "Mitochondrion \u{2013} Wikipedia", "A mitochondrion is an organelle found in the cells of most eukaryotes, such as animals, plants and fungi."), picture: picture, darkPaper: false, in: context)
        }
        at(20, 180) { WebCards.draw(web(.card, "A page without a picture", "Its words take the whole card."), picture: nil, darkPaper: false, in: context) }
        at(400, 20) { WebCards.draw(web(.video, "The cell: a tour of the organelles", site: "youtube.com"), picture: picture, darkPaper: false, in: context) }
        let table = Tables.fitted(
            TableElement.blank(id: "t", pageId: "p", z: 0, rows: 3, columns: 3, fontSize: 13, color: Defaults.inkBlack, transform: .identity)
                .withCell(0, 0, "Organelle").withCell(0, 1, "Job").withCell(0, 2, "Found in")
                .withCell(1, 0, "Mitochondrion").withCell(1, 1, "Makes energy from food, as ATP").withCell(1, 2, "Animals and plants")
                .withCell(2, 0, "Chloroplast").withCell(2, 1, "Photosynthesis").withCell(2, 2, "Plants")
        )
        at(20, 300) { Tables.draw(table, darkPaper: false, in: context) }
        // The mark on something that leads elsewhere.
        WebCards.drawChain(context, cx: 600, cy: 320, size: CGFloat(WebCards.badgeSize * 0.9), colour: WebCards.linkLight, halo: true, darkPaper: false)
    }

    /// Android's `SelectionChromeTest.picture`, in points where it has pixels at a density of 2.
    @MainActor
    private static func selection(_ context: CGContext, degrees: Float, turning: Bool, dark: Bool = false) {
        if dark {
            context.setFillColor(UIColor(argb: 0xFF1B_2421).cgColor)
            context.fill(CGRect(x: 0, y: 0, width: 300, height: 280))
        }
        var frame = SelectionFrame.around(Bounds(70, 110, 230, 190))
        frame = frame.after(Affine.rotation(degrees * .pi / 180, pivotX: frame.cx, pivotY: frame.cy))
        SelectionChrome.draw(context, frame: frame, color: dark ? EditorCanvasView.overlayOnDark : EditorCanvasView.overlayOnLight, darkPaper: dark, turning: turning)
    }
}
#endif
