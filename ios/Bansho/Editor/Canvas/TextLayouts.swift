import BanshoModel
import UIKit

/// Words laid out in a box: the text system's own pieces, kept together, so
/// the same layout measures the words and draws them.
@MainActor
final class TextLayout {
    let storage: NSTextStorage
    let manager: NSLayoutManager
    let container: NSTextContainer

    init(_ text: NSAttributedString, width: CGFloat, maxLines: Int = 0) {
        storage = NSTextStorage(attributedString: text)
        manager = NSLayoutManager()
        container = NSTextContainer(size: CGSize(width: max(width, 1), height: .greatestFiniteMagnitude))
        container.lineFragmentPadding = 0
        container.maximumNumberOfLines = maxLines
        container.lineBreakMode = maxLines > 0 ? .byTruncatingTail : .byWordWrapping
        manager.usesFontLeading = false
        manager.addTextContainer(container)
        storage.addLayoutManager(manager)
        manager.ensureLayout(for: container)
    }

    /// How tall the words stand.
    var height: CGFloat { manager.usedRect(for: container).height }

    /// How many lines the words take.
    var lineCount: Int {
        var count = 0
        manager.enumerateLineFragments(forGlyphRange: manager.glyphRange(for: container)) { _, _, _, _, _ in count += 1 }
        return count
    }

    /// Draws the words with the box's top left corner at `origin`, in the context in force.
    func draw(at origin: CGPoint) {
        let glyphs = manager.glyphRange(for: container)
        manager.drawBackground(forGlyphRange: glyphs, at: origin)
        manager.drawGlyphs(forGlyphRange: glyphs, at: origin)
    }

    /// Draws the words into `context`, which maps one unit to one page point, y down.
    func draw(in context: CGContext, at origin: CGPoint = .zero) {
        UIGraphicsPushContext(context)
        draw(at: origin)
        UIGraphicsPopContext()
    }
}

/// How typed words are set, Android's `TextLayouts`: in the box's font (the
/// system's plain sans unless another was chosen), in lines as wide as the
/// box, 1.25 times the letter size apart, with no extra room above the first
/// line. The box being typed in is set the same way, by the same text
/// system, so the words do not move when typing ends.
@MainActor
enum TextLayouts {
    /// Line height as a share of the letter size.
    static let lineSpacing: CGFloat = 1.25

    /// The face of the font `id` in the weight and slant of `look`, and
    /// whether the bold and the slant must be drawn by hand because the font
    /// is carried in one weight.
    static func face(_ id: String, size: CGFloat, look: TextLook) -> (font: UIFont, fakeBold: Bool, fakeItalic: Bool) {
        let font = FontFaces.font(id, size: size, bold: look.bold, italic: look.italic)
        let traits = font.fontDescriptor.symbolicTraits
        return (font, look.bold && !traits.contains(.traitBold), look.italic && !traits.contains(.traitItalic))
    }

    /// How the words of a box are set, as attributes of the text system.
    static func attributes(fontSize: CGFloat, color: UInt32, font id: String = TextFonts.defaultId, look: TextLook = .plain, align: NSTextAlignment? = nil, bold: Bool = false) -> [NSAttributedString.Key: Any] {
        var styled = look
        if bold { styled.bold = true }
        let (font, fakeBold, fakeItalic) = face(id, size: fontSize, look: styled)
        let paragraph = NSMutableParagraphStyle()
        let line = fontSize * lineSpacing
        paragraph.minimumLineHeight = line
        paragraph.maximumLineHeight = line
        paragraph.lineBreakMode = .byWordWrapping
        paragraph.alignment = align ?? alignment(look)
        // The text system puts a tall line's extra room above the words; Android puts it below. Lifting the
        // words by it keeps the first line's letters at the top of the box, where Android sets them.
        let natural = font.ascender - font.descender
        var attributes: [NSAttributedString.Key: Any] = [
            .font: font,
            .foregroundColor: inkColor(color),
            .paragraphStyle: paragraph,
            .baselineOffset: max(0, line - natural),
        ]
        if look.underline { attributes[.underlineStyle] = NSUnderlineStyle.single.rawValue }
        if look.strike { attributes[.strikethroughStyle] = NSUnderlineStyle.single.rawValue }
        // Android draws the bold of a font carried in one weight heavier, and its italic slanted.
        if fakeBold { attributes[.strokeWidth] = -3.0 }
        if fakeItalic { attributes[.obliqueness] = 0.25 }
        return attributes
    }

    /// The colour of words: a stored colour with no opacity at all is read as black, so words are never invisible.
    static func inkColor(_ argb: UInt32) -> UIColor {
        UIColor(argb: argb >> 24 == 0 ? 0xFF00_0000 | argb : argb)
    }

    static func alignment(_ look: TextLook) -> NSTextAlignment {
        switch look.align {
        case .start: .left
        case .center: .center
        case .end: .right
        }
    }

    // A few hundred layouts are kept, so a page of words is not set again each time it is drawn.
    private struct Key: Hashable {
        var text: String
        var width: Float
        var fontSize: Float
        var color: UInt32
        var font: String
        var look: TextLook
        var bold: Bool
        var maxLines: Int
    }

    private static var kept: [Key: TextLayout] = [:]

    static func layout(_ text: String, width: Float, fontSize: Float, color: UInt32, font: String = TextFonts.defaultId, look: TextLook = .plain, bold: Bool = false, maxLines: Int = 0) -> TextLayout {
        let key = Key(text: text, width: width, fontSize: fontSize, color: color, font: font, look: look, bold: bold, maxLines: maxLines)
        if let known = kept[key] { return known }
        let attributed = NSAttributedString(string: text, attributes: attributes(fontSize: CGFloat(fontSize), color: color, font: font, look: look, bold: bold))
        let made = TextLayout(attributed, width: CGFloat(width), maxLines: maxLines)
        if kept.count > 400 { kept.removeAll(keepingCapacity: true) }
        kept[key] = made
        return made
    }

    /// The words of a box laid out in it.
    static func layout(_ element: TextElement) -> TextLayout {
        layout(element.text, width: element.width, fontSize: element.fontSize, color: element.color, font: element.font, look: element.look)
    }

    /// How tall the words stand in a box of `width`, never less than one line.
    static func height(_ text: String, width: Float, fontSize: Float, font: String = TextFonts.defaultId, look: TextLook = .plain) -> Float {
        let laid = layout(text.isEmpty ? " " : text, width: width, fontSize: fontSize, color: 0xFF00_0000, font: font, look: look)
        return max(Float(laid.height), fontSize * Float(lineSpacing))
    }

    /// How wide the words stand unwrapped: their longest line, with a hair to spare, and never less than one letter.
    static func naturalWidth(_ text: String, fontSize: Float, font: String = TextFonts.defaultId, look: TextLook = .plain) -> Float {
        let attributes = attributes(fontSize: CGFloat(fontSize), color: 0xFF00_0000, font: font, look: look)
        let widest = text.split(separator: "\n", omittingEmptySubsequences: false).map { line in
            Float(NSAttributedString(string: String(line), attributes: attributes).size().width)
        }.max() ?? 0
        return max(widest + fontSize * 0.08 + 1, fontSize * 0.6)
    }

    /// `element` fitted to its words: a box whose width follows them is made
    /// as wide as its longest line, up to `maxWidth`; every box is made as
    /// tall as its words stand.
    static func fitted(_ element: TextElement, maxWidth: Float = TextElement.maxSide) -> TextElement {
        var out = element
        if element.autoWidth {
            out.width = naturalWidth(element.text, fontSize: element.fontSize, font: element.font, look: element.look)
                .clamped(TextElement.minSide, max(TextElement.minSide, maxWidth))
        }
        out.height = height(element.text, width: out.width, fontSize: element.fontSize, font: element.font, look: element.look)
            .clamped(TextElement.minSide, TextElement.maxSide)
        return out
    }

    /// Draws a box of words in its own space, its box from (0, 0).
    static func draw(_ element: TextElement, in context: CGContext) {
        layout(element).draw(in: context)
    }
}

