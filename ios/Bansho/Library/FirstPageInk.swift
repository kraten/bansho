import BanshoModel
import SwiftUI

/// The ink on the first page of a notebook in the device's library, laid out
/// at the page's size in points, for the top of its card. What is read is kept
/// until the shelf is loaded again.
@MainActor
enum FirstPageInk {
    private static var kept: [String: [StrokeElement]] = [:]

    /// Forgets what was read, after a notebook was written in.
    static func forget() { kept = [:] }

    static func view(_ library: DeviceLibrary) -> (String) -> AnyView? {
        { notebookId in
            guard let notebook = library.notebook(notebookId), let page = library.pages(notebookId).first else { return nil }
            let strokes: [StrokeElement]
            if let known = kept[page.id] {
                strokes = known
            } else {
                strokes = library.elements(page.id, in: notebookId).compactMap { if case let .stroke(s) = $0 { s } else { nil } }
                kept[page.id] = strokes
            }
            if strokes.isEmpty { return nil }
            let dark = page.paper.tone.dark
            return AnyView(
                Canvas { context, _ in
                    context.withCGContext { cg in InkPainter.draw(strokes, in: cg, darkPaper: dark) }
                }
                .frame(width: CGFloat(page.size.width), height: CGFloat(page.size.height))
                .id(notebook.updatedAt)
            )
        }
    }
}
