import BanshoModel
import UIKit

/// Writes a notebook out as a PDF, as Android's `PdfExporter` does: one PDF
/// page for each page, the size of the page in points, its paper, ruling and
/// everything on it written as vectors so they stay sharp at any zoom and the
/// file stays small. A page that stands on the page of an imported PDF keeps
/// that page as it is, its words still words, where Android can only write a
/// picture of it. The file is named after the notebook and kept in the app's
/// caches, one export at a time, to be handed to the share sheet.
@MainActor
enum PdfExporter {
    enum Result {
        case done(URL, pages: Int)
        case failed
    }

    private static let maxNameLength = 80
    /// How long pages are written before the screen gets a turn.
    private static let turn: Duration = .milliseconds(40)

    /// Writes a page for each of `sizes`, drawn by `draw` into a context of one unit per page point, y down.
    static func export(
        title: String,
        sizes: [PageSize],
        draw: (CGContext, Int) -> Void,
        progress: (Int, Int) -> Void = { _, _ in }
    ) async -> Result {
        guard !sizes.isEmpty else { return .failed }
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent("exports", isDirectory: true)
        // One export at a time is kept; older ones have been handed off already.
        try? FileManager.default.removeItem(at: directory)
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let url = directory.appendingPathComponent(fileName(title))
        var first = CGRect(x: 0, y: 0, width: CGFloat(sizes[0].width), height: CGFloat(sizes[0].height))
        let info = [kCGPDFContextTitle as String: title, kCGPDFContextCreator as String: "Bansho"]
        guard let context = CGContext(url as CFURL, mediaBox: &first, info as CFDictionary) else { return .failed }
        var began = ContinuousClock.now
        for (index, size) in sizes.enumerated() {
            var bounds = CGRect(x: 0, y: 0, width: CGFloat(size.width), height: CGFloat(size.height))
            autoreleasepool {
                context.beginPDFPage([kCGPDFContextMediaBox as String: Data(bytes: &bounds, count: MemoryLayout<CGRect>.size)] as CFDictionary)
                context.saveGState()
                context.translateBy(x: 0, y: bounds.height)
                context.scaleBy(x: 1, y: -1)
                UIGraphicsPushContext(context)
                draw(context, index)
                UIGraphicsPopContext()
                context.restoreGState()
                context.endPDFPage()
            }
            progress(index + 1, sizes.count)
            if ContinuousClock.now - began > turn {
                try? await Task.sleep(for: .milliseconds(1))
                began = .now
            }
        }
        context.closePDF()
        // Writing says nothing when the storage runs out, so what was written is looked at.
        guard CGPDFDocument(url as CFURL)?.numberOfPages == sizes.count else { return .failed }
        return .done(url, pages: sizes.count)
    }

    /// Android's file name: the title with what file systems refuse taken out, at most 80 long.
    static func fileName(_ title: String) -> String {
        let refused = CharacterSet(charactersIn: "\\/:*?\"<>|").union(.controlCharacters)
        let cleaned = String(String.UnicodeScalarView(title.unicodeScalars.map { refused.contains($0) ? " " : $0 }))
            .trimmingCharacters(in: .whitespaces)
        let short = String(cleaned.prefix(maxNameLength)).trimmingCharacters(in: CharacterSet(charactersIn: ". "))
        return (short.isEmpty ? "Notebook" : short) + ".pdf"
    }
}
