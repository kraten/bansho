import BanshoModel
import CoreText
import UIKit

/// Sizes and draws web cards, as Android's `WebCards`: a link as linked
/// words, a card with the page's picture and words, a video with its frame
/// and a play button. Every function draws in the card's own space, its box
/// from (0, 0), in a context where one unit is one page point, y down.
@MainActor
enum WebCards {
    private static let linkSize: CGFloat = 14
    static let linkLight: UInt32 = 0xFF1F_5FD0
    static let linkDark: UInt32 = 0xFF8A_B4FF
    private static let cardLight: UInt32 = 0xFFFF_FFFF
    private static let cardDark: UInt32 = 0xFF26_302C
    /// The screen of a video whose picture was never fetched.
    private static let noPicture: UInt32 = 0xFF2E_2B28
    /// The mark drawn at the top right of anything that leads somewhere, in page points.
    static let badgeSize: Float = 16

    /// The box a new card starts in, in page points.
    static func defaultSize(_ kind: WebKind, title: String) -> (Float, Float) {
        switch kind {
        case .link:
            let words = Float(CanvasText.width(title.isEmpty ? " " : title, font: UIFont.systemFont(ofSize: linkSize)))
            return (min(words + Float(linkSize) * 1.6 + 4, 420), Float(linkSize) * 1.6)
        case .card: return (320, 96)
        case .video: return (320, 180 + 48)
        }
    }

    /// A card moved, turned or enlarged: enlargement goes into its box, so its
    /// words stay sharp and the same size; turning and moving stay in the transform.
    static func resized(_ card: WebElement, _ transform: Affine) -> WebElement {
        let (sx, sy) = Placement.stretch(transform)
        var out = card
        out.width = (card.width * sx).clamped(WebElement.minSide, WebElement.maxSide)
        out.height = (card.height * sy).clamped(WebElement.minSide, WebElement.maxSide)
        out.transform = Placement.upright(transform)
        return out
    }

    /// Draws the card in its own space. `picture` is its preview's picture, when it has one in hand.
    static func draw(_ card: WebElement, picture: CGImage?, darkPaper: Bool, in context: CGContext) {
        switch card.kind {
        case .link: drawLink(card, darkPaper: darkPaper, in: context)
        case .card: drawCard(card, picture: picture, darkPaper: darkPaper, in: context)
        case .video: drawVideo(card, picture: picture, darkPaper: darkPaper, in: context)
        }
    }

    /// The address as linked words: a chain, then the title or the address, underlined.
    private static func drawLink(_ card: WebElement, darkPaper: Bool, in context: CGContext) {
        let colour = UIColor(argb: darkPaper ? linkDark : linkLight)
        let height = CGFloat(card.height)
        let size = min(linkSize, height / 1.6)
        let font = UIFont.systemFont(ofSize: size)
        let glyph = size * 1.1
        drawChain(context, cx: glyph / 2 + 1, cy: height / 2, size: glyph, colour: darkPaper ? linkDark : linkLight, halo: false, darkPaper: darkPaper)
        let words = card.title.isEmpty ? card.url : card.title
        let room = max(0, CGFloat(card.width) - glyph - 6)
        let line = CanvasText.line(words, font: font, colour: colour, width: room)
        let baseline = height / 2 + (font.ascender + font.descender) / 2
        CanvasText.draw(line, at: CGPoint(x: glyph + 6, y: baseline), in: context)
        let underline = baseline + size * 0.18
        context.saveGState()
        context.setStrokeColor(colour.cgColor)
        context.setLineWidth(max(0.6, size / 16))
        context.move(to: CGPoint(x: glyph + 6, y: underline))
        context.addLine(to: CGPoint(x: glyph + 6 + CanvasText.width(of: line), y: underline))
        context.strokePath()
        context.restoreGState()
    }

    private static func drawCard(_ card: WebElement, picture: CGImage?, darkPaper: Bool, in context: CGContext) {
        let width = CGFloat(card.width)
        let height = CGFloat(card.height)
        let radius = min(10, min(width, height) / 6)
        let box = CGRect(x: 0, y: 0, width: width, height: height)
        context.setFillColor(UIColor(argb: darkPaper ? cardDark : cardLight).cgColor)
        context.addPath(CGPath(roundedRect: box, cornerWidth: radius, cornerHeight: radius, transform: nil))
        context.fillPath()
        let pad = min(10, height / 8)
        var textLeft = pad
        if let picture {
            let side = height - pad * 2
            let frame = CGRect(x: pad, y: pad, width: side, height: side)
            context.saveGState()
            context.addPath(CGPath(roundedRect: frame, cornerWidth: radius * 0.6, cornerHeight: radius * 0.6, transform: nil))
            context.clip()
            drawCover(picture, into: frame, in: context)
            context.restoreGState()
            textLeft = pad * 2 + side
        }
        let ink: UInt32 = darkPaper ? 0xFFF1_EFEA : 0xFF1B_1C20
        let quiet: UInt32 = darkPaper ? 0xFFA2_9E97 : 0xFF66_6A75
        let room = max(10, width - textLeft - pad)
        let titleSize = min(13, height / 6.5)
        let titleWords = !card.title.isEmpty ? card.title : (!card.site.isEmpty ? card.site : card.url)
        let title = CanvasText.block(titleWords, width: room, size: titleSize, colour: ink, bold: true, lines: 2)
        let about = CanvasText.block(card.description, width: room, size: titleSize * 0.85, colour: quiet, bold: false, lines: 2)
        var y = pad
        title.draw(in: context, at: CGPoint(x: textLeft, y: y))
        y += title.height + 3
        if !card.description.isEmpty, y + about.height < height - titleSize * 1.4 {
            about.draw(in: context, at: CGPoint(x: textLeft, y: y))
        }
        // Where it leads, at the foot: a small chain and the site.
        let siteSize = titleSize * 0.8
        let siteY = height - pad - siteSize * 0.5
        drawChain(context, cx: textLeft + siteSize * 0.55, cy: siteY, size: siteSize, colour: quiet, halo: false, darkPaper: darkPaper)
        let siteFont = UIFont.systemFont(ofSize: siteSize)
        let site = CanvasText.line(card.site.isEmpty ? card.url : card.site, font: siteFont, colour: UIColor(argb: quiet), width: max(0, room - siteSize * 1.4))
        CanvasText.draw(site, at: CGPoint(x: textLeft + siteSize * 1.4, y: siteY + (siteFont.ascender + siteFont.descender) / 2), in: context)
        strokeEdge(width: width, height: height, radius: radius, darkPaper: darkPaper, in: context)
    }

    private static func drawVideo(_ card: WebElement, picture: CGImage?, darkPaper: Bool, in context: CGContext) {
        let width = CGFloat(card.width)
        let height = CGFloat(card.height)
        let radius = min(10, min(width, height) / 8)
        context.setFillColor(UIColor(argb: darkPaper ? cardDark : cardLight).cgColor)
        context.addPath(CGPath(roundedRect: CGRect(x: 0, y: 0, width: width, height: height), cornerWidth: radius, cornerHeight: radius, transform: nil))
        context.fillPath()
        let foot = min(48, height * 0.3)
        let screen = CGRect(x: 0, y: 0, width: width, height: height - foot)
        context.saveGState()
        context.addPath(topRounded(screen, radius: radius))
        context.clip()
        if let picture {
            drawCover(picture, into: screen, in: context)
        } else {
            context.setFillColor(UIColor(argb: noPicture).cgColor)
            context.fill(screen)
        }
        context.restoreGState()
        // The play button, its weight a little right of centre, as such a triangle sits: a dark disc with a
        // white triangle over a picture, and the other way round on the plain screen of a video with none.
        let r = min(screen.width, screen.height) * 0.14
        let cx = screen.midX
        let cy = screen.midY
        context.setFillColor(UIColor(argb: picture != nil ? 0xCC00_0000 : 0xF2FF_FFFF).cgColor)
        context.fillEllipse(in: CGRect(x: cx - r, y: cy - r, width: r * 2, height: r * 2))
        context.setFillColor(UIColor(argb: picture != nil ? 0xFFFF_FFFF : noPicture).cgColor)
        context.move(to: CGPoint(x: cx - r * 0.32, y: cy - r * 0.45))
        context.addLine(to: CGPoint(x: cx + r * 0.5, y: cy))
        context.addLine(to: CGPoint(x: cx - r * 0.32, y: cy + r * 0.45))
        context.closePath()
        context.fillPath()

        let ink: UInt32 = darkPaper ? 0xFFF1_EFEA : 0xFF1B_1C20
        let quiet: UInt32 = darkPaper ? 0xFFA2_9E97 : 0xFF66_6A75
        let pad: CGFloat = 8
        let titleSize = min(12, foot / 3.4)
        let title = CanvasText.block(card.title.isEmpty ? "Video" : card.title, width: width - pad * 2, size: titleSize, colour: ink, bold: true, lines: 1)
        title.draw(in: context, at: CGPoint(x: pad, y: screen.maxY + pad * 0.8))
        let siteFont = UIFont.systemFont(ofSize: titleSize * 0.85)
        let site = CanvasText.line(card.site.isEmpty ? "youtube.com" : card.site, font: siteFont, colour: UIColor(argb: quiet), width: .greatestFiniteMagnitude)
        CanvasText.draw(site, at: CGPoint(x: pad, y: height - pad), in: context)
        strokeEdge(width: width, height: height, radius: radius, darkPaper: darkPaper, in: context)
    }

    private static func strokeEdge(width: CGFloat, height: CGFloat, radius: CGFloat, darkPaper: Bool, in context: CGContext) {
        context.setStrokeColor(UIColor(argb: darkPaper ? 0xFF3B_3A37 : 0xFFD9_DCE3).cgColor)
        context.setLineWidth(1)
        let edge = CGRect(x: 0.5, y: 0.5, width: width - 1, height: height - 1)
        context.addPath(CGPath(roundedRect: edge, cornerWidth: radius, cornerHeight: radius, transform: nil))
        context.strokePath()
    }

    private static func topRounded(_ rect: CGRect, radius: CGFloat) -> CGPath {
        let path = CGMutablePath()
        path.move(to: CGPoint(x: rect.minX, y: rect.maxY))
        path.addLine(to: CGPoint(x: rect.minX, y: rect.minY + radius))
        path.addArc(tangent1End: CGPoint(x: rect.minX, y: rect.minY), tangent2End: CGPoint(x: rect.minX + radius, y: rect.minY), radius: radius)
        path.addLine(to: CGPoint(x: rect.maxX - radius, y: rect.minY))
        path.addArc(tangent1End: CGPoint(x: rect.maxX, y: rect.minY), tangent2End: CGPoint(x: rect.maxX, y: rect.minY + radius), radius: radius)
        path.addLine(to: CGPoint(x: rect.maxX, y: rect.maxY))
        path.closeSubpath()
        return path
    }

    /// The picture filling `into`, cut to fit rather than squeezed.
    static func drawCover(_ picture: CGImage, into: CGRect, in context: CGContext) {
        let pw = CGFloat(picture.width)
        let ph = CGFloat(picture.height)
        guard pw > 0, ph > 0 else { return }
        let scale = max(into.width / pw, into.height / ph)
        let w = into.width / scale
        let h = into.height / scale
        let crop = CGRect(x: ((pw - w) / 2).rounded(.down), y: ((ph - h) / 2).rounded(.down), width: w.rounded(.down), height: h.rounded(.down))
        guard let part = picture.cropping(to: crop) else { return }
        CanvasPictures.draw(part, in: into, context: context)
    }

    /// A small chain of two links, centred on (`cx`, `cy`) and `size` across:
    /// the mark of a link. With `halo`, a white edge keeps it clear of ink it lies over.
    static func drawChain(_ context: CGContext, cx: CGFloat, cy: CGFloat, size: CGFloat, colour: UInt32, halo: Bool, darkPaper: Bool) {
        let u = size / 16
        let link = CGRect(x: -5 * u, y: -2.6 * u, width: 10 * u, height: 5.2 * u)
        let passes: [(UInt32, CGFloat)] = (halo ? [(darkPaper ? 0xFF1B_2421 : 0xFFFF_FFFF, 4.2 * u)] : []) + [(colour, 1.7 * u)]
        for (ink, width) in passes {
            for sign: CGFloat in [-1, 1] {
                context.saveGState()
                context.translateBy(x: cx + sign * 2.6 * u, y: cy - sign * 2.6 * u)
                context.rotate(by: -.pi / 4)
                context.setStrokeColor(UIColor(argb: ink).cgColor)
                context.setLineWidth(width)
                context.addPath(CGPath(roundedRect: link, cornerWidth: 2.6 * u, cornerHeight: 2.6 * u, transform: nil))
                context.strokePath()
                context.restoreGState()
            }
        }
    }

    /// The mark drawn at the top right of anything that leads somewhere, in page points: its box.
    static func badge(_ bounds: Bounds) -> Bounds {
        let size = badgeSize
        return Bounds(bounds.right - size * 0.35, bounds.top - size * 0.65, bounds.right + size * 0.65, bounds.top + size * 0.35)
    }
}

/// Sizes and draws tables, as Android's `Tables`.
@MainActor
enum Tables {
    /// A cell's words, wrapped within its column less the room round them.
    static func layout(_ text: String, columnWidth: Float, fontSize: Float, color: UInt32, bold: Bool) -> TextLayout {
        let room = max(1, columnWidth - TableElement.padding * 2)
        return TextLayouts.layout(text, width: room, fontSize: fontSize, color: color, bold: bold)
    }

    /// The table with every row as tall as its tallest cell needs, never shorter than one line.
    static func fitted(_ table: TableElement) -> TableElement {
        var heights: [Float] = []
        for row in 0..<table.rows {
            var tallest = TableElement.minRowHeight(table.fontSize)
            for column in 0..<table.columns {
                let words = table.cell(row, column)
                if words.isEmpty { continue }
                let laid = layout(words, columnWidth: table.columnWidths[column], fontSize: table.fontSize, color: table.color, bold: table.header && row == 0)
                tallest = max(tallest, Float(laid.height) + TableElement.padding * 2)
            }
            heights.append(tallest)
        }
        if heights == table.rowHeights { return table }
        var out = table
        out.rowHeights = heights
        return out
    }

    /// A table enlarged: its columns widen, its words stay their size and its rows fit them again.
    static func resized(_ table: TableElement, _ transform: Affine) -> TableElement {
        let sx = hypotf(transform.a, transform.b)
        var out = table
        out.transform = Placement.upright(transform)
        if abs(sx - 1) < 1e-4 { return out }
        out.columnWidths = table.columnWidths.map { ($0 * sx).clamped(TableElement.minColumn, TableElement.maxColumn) }
        return fitted(out)
    }

    /// Draws the table in its own space. `hiddenCell` is left empty: the cell being typed in.
    static func draw(_ table: TableElement, darkPaper: Bool, in context: CGContext, hiddenCell: (row: Int, column: Int)? = nil) {
        let width = CGFloat(table.width)
        let height = CGFloat(table.height)
        let rgb = table.color & 0x00FF_FFFF
        if table.header, let first = table.rowHeights.first {
            context.setFillColor(UIColor(argb: rgb | (darkPaper ? 0x2600_0000 : 0x1400_0000)).cgColor)
            context.fill(CGRect(x: 0, y: 0, width: width, height: CGFloat(first)))
        }
        for row in 0..<table.rows {
            let top = CGFloat(table.rowTop(row))
            for column in 0..<table.columns {
                if let hidden = hiddenCell, hidden.row == row, hidden.column == column { continue }
                let words = table.cell(row, column)
                if words.isEmpty { continue }
                let left = CGFloat(table.columnLeft(column))
                let laid = layout(words, columnWidth: table.columnWidths[column], fontSize: table.fontSize, color: table.color, bold: table.header && row == 0)
                laid.draw(in: context, at: CGPoint(x: left + CGFloat(TableElement.padding), y: top + CGFloat(TableElement.padding)))
            }
        }
        // Rules: the inside ones light, the frame a little stronger.
        context.setStrokeColor(UIColor(argb: rgb | 0x5900_0000).cgColor)
        context.setLineWidth(0.75)
        var x: CGFloat = 0
        for column in 0..<max(table.columns - 1, 0) {
            x += CGFloat(table.columnWidths[column])
            context.move(to: CGPoint(x: x, y: 0))
            context.addLine(to: CGPoint(x: x, y: height))
        }
        var y: CGFloat = 0
        for row in 0..<max(table.rows - 1, 0) {
            y += CGFloat(table.rowHeights[row])
            context.move(to: CGPoint(x: 0, y: y))
            context.addLine(to: CGPoint(x: width, y: y))
        }
        context.strokePath()
        context.setStrokeColor(UIColor(argb: rgb | 0x9900_0000).cgColor)
        context.setLineWidth(1)
        context.addPath(CGPath(roundedRect: CGRect(x: 0, y: 0, width: width, height: height), cornerWidth: 3, cornerHeight: 3, transform: nil))
        context.strokePath()
    }
}

/// Words on the canvas that are not a box of typed words: the lines of a
/// card, a label beside a handle. Drawn with Core Text in a context that is
/// y down, at a baseline.
@MainActor
enum CanvasText {
    /// One line of words, cut short with an ellipsis to fit `width`.
    static func line(_ text: String, font: UIFont, colour: UIColor, width: CGFloat) -> CTLine {
        let attributed = NSAttributedString(string: text, attributes: [.font: font, .foregroundColor: colour])
        let whole = CTLineCreateWithAttributedString(attributed)
        if CGFloat(CTLineGetTypographicBounds(whole, nil, nil, nil)) <= width { return whole }
        let ellipsis = CTLineCreateWithAttributedString(NSAttributedString(string: "\u{2026}", attributes: [.font: font, .foregroundColor: colour]))
        return CTLineCreateTruncatedLine(whole, Double(max(width, 0)), .end, ellipsis) ?? whole
    }

    static func width(of line: CTLine) -> CGFloat { CGFloat(CTLineGetTypographicBounds(line, nil, nil, nil)) }

    static func width(_ text: String, font: UIFont) -> CGFloat {
        width(of: CTLineCreateWithAttributedString(NSAttributedString(string: text, attributes: [.font: font])))
    }

    /// Draws a line with its baseline's start at `point`.
    static func draw(_ line: CTLine, at point: CGPoint, in context: CGContext) {
        context.saveGState()
        context.textMatrix = CGAffineTransform(scaleX: 1, y: -1)
        context.textPosition = point
        CTLineDraw(line, context)
        context.restoreGState()
    }

    /// Words in a block of at most `lines` lines, with the plain line height, cut short with an ellipsis.
    static func block(_ text: String, width: CGFloat, size: CGFloat, colour: UInt32, bold: Bool, lines: Int) -> TextLayout {
        let font = bold ? UIFont.boldSystemFont(ofSize: size) : UIFont.systemFont(ofSize: size)
        let paragraph = NSMutableParagraphStyle()
        paragraph.lineBreakMode = .byWordWrapping
        let attributed = NSAttributedString(string: text, attributes: [.font: font, .foregroundColor: UIColor(argb: colour), .paragraphStyle: paragraph])
        return TextLayout(attributed, width: width, maxLines: lines)
    }
}
