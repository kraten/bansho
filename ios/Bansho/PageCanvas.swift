import BanshoModel
import BanshoPencil
import PencilKit
import SwiftUI
import UIKit
import UIKit.UIGestureRecognizerSubclass

/// One page to write on with PencilKit, saved stroke by stroke as Bansho
/// strokes.
///
/// Each stroke the pen finishes is turned into Bansho samples and drawn again
/// from them at once, so what stays on screen is exactly what is saved. The
/// tools are Apple's own picker, cut down to what Bansho can save: its pen,
/// ballpoint and highlighter, the stroke eraser, the lasso and the ruler.
struct PageCanvas: UIViewRepresentable {
    let page: PageFile
    let onChange: (PageFile) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(page: page, onChange: onChange)
    }

    func makeUIView(context: Context) -> PageCanvasView {
        let canvas = PageCanvasView()
        context.coordinator.attach(canvas)
        return canvas
    }

    func updateUIView(_ canvas: PageCanvasView, context: Context) {}

    static func dismantleUIView(_ canvas: PageCanvasView, coordinator: Coordinator) {
        coordinator.detach(canvas)
    }

    @MainActor
    final class Coordinator: NSObject, PKCanvasViewDelegate, UIGestureRecognizerDelegate {
        private var page: PageFile
        private let onChange: (PageFile) -> Void
        /// The saved stroke behind each stroke on screen, by the seed PencilKit carries through moves and copies.
        private var bySeed: [UInt32: StrokeElement] = [:]
        /// Set while the app itself changes the drawing, so that change is not taken for the pen's.
        private var applying = false
        private var lastInput: InputTool = .unknown
        private let picker = PKToolPicker(toolItems: [
            PKToolPickerInkingItem(type: .pen, color: Ink.pen, width: 1.4),
            PKToolPickerInkingItem(type: .monoline, color: Ink.ballpoint, width: 1.0),
            PKToolPickerInkingItem(type: .marker, color: Ink.highlighter, width: 16),
            // Whole strokes only: what a pixel eraser leaves cannot be saved as samples yet.
            PKToolPickerEraserItem(type: .vector),
            PKToolPickerLassoItem(),
            PKToolPickerRulerItem(),
        ])

        init(page: PageFile, onChange: @escaping (PageFile) -> Void) {
            self.page = page
            self.onChange = onChange
        }

        func attach(_ canvas: PageCanvasView) {
            canvas.pageSize = CGSize(width: CGFloat(page.width), height: CGFloat(page.height))
            // A finger writes on an iPhone, which has no Apple Pencil; an iPad follows its own setting.
            canvas.drawingPolicy = UIDevice.current.userInterfaceIdiom == .phone ? .anyInput : .default
            canvas.backgroundColor = .white
            canvas.isOpaque = true
            // The page is paper: inks keep their colours whatever the system's appearance.
            canvas.overrideUserInterfaceStyle = .light
            canvas.alwaysBounceVertical = true
            canvas.delegate = self

            var strokes: [PKStroke] = []
            for element in page.strokes.sorted(by: { $0.z < $1.z }) {
                let seed = freshSeed()
                bySeed[seed] = element
                strokes.append(PencilStrokes.stroke(from: element, randomSeed: seed))
            }
            applying = true
            canvas.drawing = PKDrawing(strokes: strokes)
            applying = false

            let recognizer = InputKindRecognizer { [weak self] input in self?.lastInput = input }
            recognizer.delegate = self
            canvas.addGestureRecognizer(recognizer)

            picker.addObserver(canvas)
            canvas.onWindow = { [weak self] canvas in
                guard let self else { return }
                self.picker.setVisible(true, forFirstResponder: canvas)
                canvas.becomeFirstResponder()
            }
        }

        func detach(_ canvas: PageCanvasView) {
            picker.setVisible(false, forFirstResponder: canvas)
            picker.removeObserver(canvas)
        }

        func canvasViewDrawingDidChange(_ canvasView: PKCanvasView) {
            guard !applying else { return }
            var strokes = canvasView.drawing.strokes
            var elements: [StrokeElement] = []
            var next: [UInt32: StrokeElement] = [:]
            var used = Set<String>()
            var changed = false
            for i in strokes.indices {
                let stroke = strokes[i]
                let z = Int64(i)
                if var known = bySeed[stroke.randomSeed] {
                    known.transform = Affine(stroke.transform)
                    known.z = z
                    if used.contains(known.id) {
                        // A copy of a stroke already on the page: the same samples under a new id.
                        known.id = Ids.next()
                        let seed = freshSeed(avoiding: next)
                        strokes[i] = PKStroke(ink: stroke.ink, path: stroke.path, transform: stroke.transform, mask: stroke.mask, randomSeed: seed)
                        next[seed] = known
                        changed = true
                    } else {
                        next[stroke.randomSeed] = known
                    }
                    used.insert(known.id)
                    elements.append(known)
                } else {
                    // A stroke the pen just finished: saved, and drawn again from what was saved.
                    // Its size comes from the widths PencilKit drew it at, not the picker's width:
                    // that is a width at an ordinary press, and Bansho keeps the width at full
                    // pressure, so this keeps the redrawn line as thick as the one just written.
                    guard let element = try? PencilStrokes.element(from: stroke, tool: lastInput, size: nil, id: Ids.next(), z: z) else {
                        continue
                    }
                    let seed = freshSeed(avoiding: next)
                    strokes[i] = PencilStrokes.stroke(from: element, randomSeed: seed)
                    next[seed] = element
                    used.insert(element.id)
                    elements.append(element)
                    changed = true
                }
            }
            bySeed = next
            if changed {
                applying = true
                canvasView.drawing = PKDrawing(strokes: strokes)
                applying = false
            }
            page.strokes = elements
            onChange(page)
        }

        func scrollViewDidZoom(_ scrollView: UIScrollView) {
            (scrollView as? PageCanvasView)?.fitContent()
        }

        func gestureRecognizer(
            _ gestureRecognizer: UIGestureRecognizer,
            shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer
        ) -> Bool {
            true
        }

        private func freshSeed(avoiding taken: [UInt32: StrokeElement] = [:]) -> UInt32 {
            while true {
                let seed = UInt32.random(in: 0...UInt32.max)
                if bySeed[seed] == nil, taken[seed] == nil { return seed }
            }
        }
    }
}

/// The starting inks, the same as Android's: black pen, blue ballpoint, yellow highlighter.
private enum Ink {
    static let pen = UIColor(red: 0x1C / 255, green: 0x21 / 255, blue: 0x20 / 255, alpha: 1)
    static let ballpoint = UIColor(red: 0x27 / 255, green: 0x47 / 255, blue: 0x9B / 255, alpha: 1)
    static let highlighter = UIColor(red: 0xFF / 255, green: 0xDF / 255, blue: 0x3D / 255, alpha: 1)
}

/// The canvas, its page fitted to the width of the screen and zoomable to four times that.
final class PageCanvasView: PKCanvasView {
    var pageSize: CGSize = .zero
    var onWindow: ((PageCanvasView) -> Void)?
    private var fittedWidth: CGFloat = 0

    override func didMoveToWindow() {
        super.didMoveToWindow()
        if window != nil { onWindow?(self) }
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        guard pageSize.width > 0, bounds.width > 0, bounds.width != fittedWidth else { return }
        fittedWidth = bounds.width
        let fit = bounds.width / pageSize.width
        minimumZoomScale = fit
        maximumZoomScale = fit * 4
        zoomScale = fit
        fitContent()
    }

    /// The scrollable area is the page at the current zoom.
    func fitContent() {
        contentSize = CGSize(width: pageSize.width * zoomScale, height: pageSize.height * zoomScale)
    }
}

/// Notes whether a pencil, a finger or a pointer is touching the page, so a
/// stroke is saved with the tool that drew it. It never takes the touch.
final class InputKindRecognizer: UIGestureRecognizer {
    private let report: (InputTool) -> Void

    init(report: @escaping (InputTool) -> Void) {
        self.report = report
        super.init(target: nil, action: nil)
        cancelsTouchesInView = false
        delaysTouchesBegan = false
        delaysTouchesEnded = false
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) {
        if let touch = touches.first {
            report(Self.tool(for: touch.type))
        }
        state = .failed
    }

    static func tool(for type: UITouch.TouchType) -> InputTool {
        switch type {
        case .pencil: .stylus
        case .direct: .touch
        case .indirectPointer, .indirect: .mouse
        @unknown default: .unknown
        }
    }
}
