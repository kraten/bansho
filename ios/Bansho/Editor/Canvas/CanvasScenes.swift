#if DEBUG
import BanshoModel
import UIKit

/// The demo notebook's contents and the states the canvas is put in for
/// each snapshot scene (`BANSHO_SCENE`), so its screens can be checked
/// against Android's renders without a pen. Interactions are driven through
/// the same functions a touch calls.
@MainActor
enum CanvasScenes {
    static let page = "p2"
    private static var z: Int64 = 1 << 40

    private static func nextZ() -> Int64 {
        z += 1 << 16
        return z
    }

    /// A line of handwriting: a wavy pen stroke along a ruled line, as Android's demo canvas draws one.
    static func wave(_ id: String, x: Float, y: Float, length: Float, seed: Int, colour: UInt32 = Defaults.inkBlack, size: Float = 1.4, kind: BrushKind = .pen) -> PageElement {
        var xs: [Float] = []
        var ys: [Float] = []
        var ts: [Int32] = []
        var pressure: [Float] = []
        var state = UInt64(seed) &* 6_364_136_223_846_793_005 &+ 1_442_695_040_888_963_407
        func random() -> Float {
            state = state &* 6_364_136_223_846_793_005 &+ 1_442_695_040_888_963_407
            return Float(state >> 33) / Float(1 << 31)
        }
        var at: Float = 0
        var i = 0
        while at <= length {
            xs.append(x + at)
            ys.append(y + sin(at / 9 + Float(seed)) * 3.2 + (random() - 0.5) * 1.6)
            ts.append(Int32(i * 12))
            pressure.append(0.55 + random() * 0.3)
            at += 4
            i += 1
        }
        let points = StrokePoints(x: xs, y: ys, t: ts, pressure: kind == .pen ? pressure : nil, tool: .stylus)
        return .stroke(StrokeElement(id: id, pageId: page, z: nextZ(), brush: BrushSpec(kind: kind, colorArgb: colour, size: size), points: points))
    }

    /// The handwriting on the demo page: eight lines on its rules, as on Android's demo canvas.
    static func handwriting() -> [PageElement] {
        let lengths: [Float] = [290, 340, 386, 300, 220, 220, 245, 235]
        return lengths.enumerated().map { index, length in
            wave("w\(index)", x: 69, y: 92 + Float(index) * 48, length: length, seed: index + 3)
        }
    }

    static func words(_ id: String, _ text: String, x: Float, y: Float, size: Float = 18, look: TextLook = .plain, font: String = TextFonts.defaultId, width: Float? = nil) -> PageElement {
        let box = TextElement(
            id: id, pageId: page, z: nextZ(), text: text, width: width ?? 400, height: size, fontSize: size, color: Defaults.inkBlack,
            transform: Affine.translation(x, y), font: font, look: look, autoWidth: width == nil
        )
        return .text(TextLayouts.fitted(box, maxWidth: 595 - 24 - x))
    }

    static func shape(_ id: String, _ kind: VectorKind, x: Float, y: Float, w: Float, h: Float, style: VectorStyle) -> PageElement {
        .vector(VectorElement(id: id, pageId: page, z: nextZ(), kind: kind, style: style, seed: 42, width: w, height: h, transform: Affine.translation(x, y)))
    }

    static func line(_ id: String, points: [Float], type: LineType, end: LineHead, x: Float, y: Float, colour: UInt32 = Defaults.inkBlack) -> PageElement {
        .vector(VectorElement(
            id: id, pageId: page, z: nextZ(), kind: .line, style: VectorStyle(strokeColor: colour, strokeWidth: 2), seed: 9,
            points: points, lineType: type, endHead: end, transform: Affine.translation(x, y)
        ))
    }

    /// A stand-in for a photograph: a soft landscape of colour, as Android's tests use.
    static func landscape() -> Data {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        return UIGraphicsImageRenderer(size: CGSize(width: 480, height: 320), format: format).pngData { context in
            let cg = context.cgContext
            let colours = [UIColor(argb: 0xFF3D_7A6A).cgColor, UIColor(argb: 0xFFE9_C46A).cgColor] as CFArray
            let gradient = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: colours, locations: [0, 1])!
            cg.drawLinearGradient(gradient, start: .zero, end: CGPoint(x: 480, y: 320), options: [])
            cg.setFillColor(UIColor(argb: 0xFFF7_E7B4).cgColor)
            cg.fillEllipse(in: CGRect(x: 330, y: 50, width: 70, height: 70))
            cg.setFillColor(UIColor(argb: 0xFF2F_5E4E).cgColor)
            cg.move(to: CGPoint(x: 0, y: 320))
            cg.addCurve(to: CGPoint(x: 480, y: 250), control1: CGPoint(x: 140, y: 170), control2: CGPoint(x: 300, y: 300))
            cg.addLine(to: CGPoint(x: 480, y: 320))
            cg.fillPath()
        }
    }

    /// Fills the demo notebook for a scene.
    static func seed(_ notebook: MemoryNotebook, scene: String) {
        var page: [PageElement] = handwriting()
        let picture = landscape()
        let pictureHash = CanvasPictures.hash(picture)
        notebook.files[pictureHash] = picture
        switch scene {
        case "editor-shapes-filled", "editor-shapes":
            page = [
                shape("s1", .rectangle, x: 70, y: 90, w: 150, h: 96, style: VectorStyle(strokeColor: Defaults.inkBlack, fillColor: 0xFFFF_EC99, fillStyle: .hachure, roundEdges: true)),
                shape("s2", .ellipse, x: 260, y: 90, w: 140, h: 96, style: VectorStyle(strokeColor: 0xFF19_71C2, fillColor: 0xFFA5_D8FF, fillStyle: .solid)),
                shape("s3", .diamond, x: 420, y: 80, w: 110, h: 116, style: VectorStyle(strokeColor: 0xFFC2_382E, fillColor: 0xFFFF_C9C9, fillStyle: .crossHatch)),
                shape("s4", .triangle, x: 70, y: 240, w: 140, h: 110, style: VectorStyle(strokeColor: Defaults.inkGreen, fillColor: 0xFFB2_F2BB, fillStyle: .hachure, strokeStyle: .dashed)),
                shape("s5", .rectangle, x: 260, y: 240, w: 150, h: 100, style: VectorStyle(strokeColor: Defaults.inkBlack, strokeStyle: .dotted, roughness: 2)),
                line("l1", points: [0, 80, 60, 0, 120, 80], type: .curved, end: .arrow, x: 420, y: 250),
                line("l2", points: [0, 0, 220, 40], type: .straight, end: .triangle, x: 70, y: 420),
                line("l3", points: [0, 0, 180, 90], type: .elbow, end: .dot, x: 330, y: 400, colour: Defaults.inkBlue),
            ]
        case "editor-selection-words", "editor-words":
            page = Array(page.prefix(3)) + [
                words("t1", "Mitochondria make the cell's energy.", x: 69, y: 236, size: 18, look: TextLook(bold: true)),
                words("t2", "Ribosomes read RNA and build proteins from it, one amino acid at a time.", x: 69, y: 290, size: 16, width: 300),
                words("t3", "Golgi", x: 400, y: 290, size: 26, font: "caveat"),
            ]
        case "editor-table", "editor-typing-cell":
            let table = Tables.fitted(
                TableElement.blank(id: "tb", pageId: CanvasScenes.page, z: nextZ(), rows: 3, columns: 3, fontSize: 13, color: Defaults.inkBlack, transform: Affine.translation(69, 270))
                    .withCell(0, 0, "Organelle").withCell(0, 1, "Job").withCell(0, 2, "Found in")
                    .withCell(1, 0, "Mitochondrion").withCell(1, 1, "Makes energy from food, as ATP").withCell(1, 2, "Animals and plants")
                    .withCell(2, 0, "Chloroplast").withCell(2, 1, "Photosynthesis").withCell(2, 2, "Plants")
            )
            page = Array(page.prefix(3)) + [.table(table)]
        case "editor-selection-picture", "editor-picture":
            page = Array(page.prefix(2)) + [
                .image(ImageElement(id: "im", pageId: CanvasScenes.page, z: nextZ(), blob: pictureHash, width: 300, height: 200, transform: Affine.translation(140, 210))),
            ] + Array(page.suffix(3))
        case "editor-stickers":
            page = Array(page.prefix(3)) + [
                .sticker(StickerElement(id: "k1", pageId: CanvasScenes.page, z: nextZ(), sticker: "cheeky-piggies/love-blows", width: 150, height: 150, transform: Affine.translation(90, 250))),
                .sticker(StickerElement(id: "k2", pageId: CanvasScenes.page, z: nextZ(), sticker: "arrows/arrow-28", width: 110, height: 110, transform: Affine.translation(300, 280), tint: Defaults.inkBlue)),
            ]
        case "editor-web":
            let web = WebElement(
                id: "c1", pageId: CanvasScenes.page, z: nextZ(), kind: .card, url: "https://en.wikipedia.org/wiki/Mitochondrion",
                title: "Mitochondrion \u{2013} Wikipedia", description: "A mitochondrion is an organelle found in the cells of most eukaryotes, such as animals, plants and fungi.",
                site: "en.wikipedia.org", image: pictureHash, width: 320, height: 96, transform: Affine.translation(69, 250)
            )
            let link = WebElement(
                id: "c2", pageId: CanvasScenes.page, z: nextZ(), kind: .link, url: "https://en.wikipedia.org/wiki/Ribosome",
                title: "Ribosome \u{2013} Wikipedia", description: "", site: "en.wikipedia.org", image: nil,
                width: WebCards.defaultSize(.link, title: "Ribosome \u{2013} Wikipedia").0, height: WebCards.defaultSize(.link, title: "").1,
                transform: Affine.translation(69, 370)
            )
            let video = WebElement(
                id: "c3", pageId: CanvasScenes.page, z: nextZ(), kind: .video, url: "https://www.youtube.com/watch?v=URUJD5NEXC8",
                title: "The cell: a tour of the organelles", description: "", site: "youtube.com", image: pictureHash,
                width: 320, height: 228, transform: Affine.translation(69, 420)
            )
            var linked = words("t9", "See the page on cells", x: 330, y: 380, size: 16)
            linked = linked.withLink(Links.toPage("p4"))
            page = Array(page.prefix(3)) + [.web(web), .web(link), .web(video), linked]
        default:
            // Everything the canvas draws, together, over the handwriting: a page like a real one.
            page += [
                shape("s1", .rectangle, x: 380, y: 60, w: 150, h: 90, style: VectorStyle(strokeColor: 0xFF19_71C2, fillColor: 0xFFA5_D8FF, fillStyle: .hachure, roundEdges: true)),
                line("l1", points: [0, 0, 60, -50, 120, 0], type: .curved, end: .arrow, x: 400, y: 260),
                words("t1", "Krebs cycle", x: 400, y: 300, size: 26, font: "caveat"),
                .sticker(StickerElement(id: "k1", pageId: CanvasScenes.page, z: nextZ(), sticker: "cheeky-piggies/love-blows", width: 110, height: 110, transform: Affine.translation(420, 430))),
            ]
        }
        notebook.contents[CanvasScenes.page] = page
    }

    /// Puts the canvas in the state the scene shows, once it has its size.
    static func run(_ canvas: EditorCanvasView, scene: String) {
        // The page about as wide as on Android's renders of the editor, so the whole of it shows;
        // on a phone, as wide as the screen, as the app opens it.
        if scene != "editor-zoomed" {
            canvas.surface.setZoomScale(max(min(560 / 595, canvas.surface.fitScale), canvas.surface.minimumZoomScale), animated: false)
            canvas.surface.fitContent()
        }
        canvas.showPage(1, animated: false)
        canvas.redrawPages()
        let index = 1
        let elements = canvas.session.elements(page)
        func pick(_ ids: [String]) { canvas.select(index, elements.filter { ids.contains($0.id) }) }
        switch scene {
        case "editor-selection":
            pick(["w2", "w3", "w4"])
        case "editor-selection-words":
            pick(["t1"])
        case "editor-table":
            pick(["tb"])
        case "editor-selection-picture":
            pick(["im"])
        case "editor-selection-shape":
            pick(["s2"])
        case "editor-selection-line":
            pick(["l1"])
        case "editor-selection-turning":
            pick(["s1"])
            canvas.mode = .rotateSelection
            if let frame = canvas.selection?.frame {
                canvas.selectionDelta = Affine.rotation(.pi / 6, pivotX: frame.cx, pivotY: frame.cy)
            }
            canvas.lift(true)
        case "editor-stickers":
            pick(["k1"])
        case "editor-shapes-filled":
            // The shape tool in hand with a background chosen, as Android's scene has it; its shapes on the page.
            canvas.editor.tools.shapeLook.fillColor = 0xFFB2_F2BB
            canvas.editor.tools.tool = .shape
        case "editor-locked":
            canvas.editor.setLocked(true)
        case "editor-lasso":
            canvas.editor.tools.tool = .lasso
            canvas.mode = .lasso
            canvas.gesturePage = index
            canvas.lasso = (0...40).map { i in
                let a = Float(i) / 40 * 2 * .pi
                return (230 + cos(a) * 190, 210 + sin(a) * 70)
            }
        case "editor-eraser":
            canvas.editor.tools.eraserMode = .precise
            canvas.session.beginLive()
            var sweeps: [Eraser.Sweep] = []
            var last: (Float, Float) = (180, 60)
            for i in 1...40 {
                let next: (Float, Float) = (180 + Float(i) * 2, 60 + Float(i) * 9)
                sweeps.append(Eraser.Sweep(last.0, last.1, next.0, next.1, 10))
                last = next
            }
            canvas.eraseSweeps(index, sweeps)
            canvas.session.endLive(commit: true)
        case "editor-typing":
            canvas.editor.tools.tool = .text
            canvas.openText(index, 69, 260)
            canvas.typing?.field.insertText("Cells make their energy in the mitochondria")
        case "editor-typing-cell":
            canvas.editor.tools.tool = .text
            canvas.openText(index, 200, 300)
            canvas.typing?.field.insertText(" and plants")
        case "editor-zoomed", "notebook-zoomed":
            canvas.surface.setZoomScale(canvas.surface.fitScale * 2, animated: false)
            canvas.surface.fitContent()
            canvas.redrawPages()
        case "editor-focused":
            canvas.editor.focused = true
        case "editor-nothing-in-hand":
            canvas.editor.tools.tool = .hand
        case "editor-tool-clicks":
            Task { await ToolClicks.run(canvas) }
        case "editor-tray-swipes":
            Task { await TraySwipes.run(canvas) }
        case "notebook-far-in":
            // As far in as it goes, on the small print of the second page.
            canvas.surface.setZoomScale(canvas.surface.maximumZoomScale, animated: false)
            canvas.surface.fitContent()
            let page = canvas.surface.layout.frame(min(1, canvas.session.pages.count - 1))
            canvas.surface.contentOffset = CGPoint(x: (page.minX + 60) * canvas.surface.zoomScale, y: (page.minY + 500) * canvas.surface.zoomScale)
            canvas.redrawPages()
        case "editor-horizontal":
            canvas.editor.setPageFlow(.horizontal)
            canvas.showPage(1, animated: false)
        default:
            break
        }
        canvas.chromeChanged()
    }
}
#endif
