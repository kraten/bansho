import CoreText
import UIKit

/// The faces of the fonts typed words can be set in, read from the files the
/// app carries: the same 32 files as Android's (`android/app/src/main/res/font`,
/// bundled as the folder `font`). Each is registered once, the first time it
/// is asked for. For the default id, or a font the app does not carry, words
/// are set in the platform's plain sans, as on Android.
@MainActor
enum FontFaces {
    /// The file of each font, by its id in `TextFonts`: Android's names.
    static func fileName(_ id: String) -> String { "font_" + id.replacingOccurrences(of: "-", with: "_") }

    private static var names: [String: String] = [:]
    private static var missing: Set<String> = []

    /// The PostScript name of the font `id`, registering its file the first time; nil for the plain sans.
    static func postScriptName(_ id: String) -> String? {
        if id.isEmpty || missing.contains(id) { return nil }
        if let known = names[id] { return known }
        guard let url = Bundle.main.url(forResource: fileName(id), withExtension: "ttf", subdirectory: "font")
            ?? Bundle.main.url(forResource: fileName(id), withExtension: "ttf"),
            let descriptors = CTFontManagerCreateFontDescriptorsFromURL(url as CFURL) as? [CTFontDescriptor],
            let first = descriptors.first,
            let name = CTFontDescriptorCopyAttribute(first, kCTFontNameAttribute) as? String
        else {
            missing.insert(id)
            return nil
        }
        CTFontManagerRegisterFontsForURL(url as CFURL, .process, nil)
        names[id] = name
        return name
    }

    /// The face for the font `id` at a size, bold and italic as asked. A face
    /// with no bold or italic of its own keeps its regular look, and the
    /// caller draws the bold heavier, as Android's renderer does.
    static func font(_ id: String, size: CGFloat, bold: Bool = false, italic: Bool = false) -> UIFont {
        var base: UIFont
        if let name = postScriptName(id), let face = UIFont(name: name, size: size) {
            base = face
        } else {
            base = UIFont.systemFont(ofSize: size)
        }
        var traits = base.fontDescriptor.symbolicTraits
        if bold { traits.insert(.traitBold) }
        if italic { traits.insert(.traitItalic) }
        if let styled = base.fontDescriptor.withSymbolicTraits(traits) {
            base = UIFont(descriptor: styled, size: size)
        }
        return base
    }

    /// True when the face has a bold of its own; false means the bold has to be drawn heavier by hand.
    static func hasBold(_ id: String, size: CGFloat) -> Bool {
        font(id, size: size, bold: true).fontDescriptor.symbolicTraits.contains(.traitBold)
    }

    /// Registers every face ahead of need, so the font list shows each in its own face at once.
    static func preload(_ ids: [String]) {
        for id in ids { _ = postScriptName(id) }
    }
}
