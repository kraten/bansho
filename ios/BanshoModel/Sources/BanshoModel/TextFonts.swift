/// The kinds the fonts for typed words come in, in the order they are offered.
public enum FontGroup: Sendable, CaseIterable {
    case sans
    case serif
    case mono
    case handwriting
    case display
}

/// A font typed words can be set in. `id` is what a text box keeps; it never
/// changes once a font is offered, so a note keeps its look. `name` is the
/// font's own name, as its makers give it. The same as Android's `TextFont`.
public struct TextFont: Equatable, Hashable, Sendable {
    public var id: String
    public var name: String
    public var group: FontGroup

    public init(id: String, name: String, group: FontGroup) {
        self.id = id
        self.name = name
        self.group = group
    }
}

/// The fonts the app carries for typed words, grouped as sans serif, serif,
/// monospace, handwriting and display. Every one is under the SIL Open Font
/// Licence. The empty id is the platform's own plain sans, which words were
/// set in before there was a choice. The same as Android's `TextFonts`.
public enum TextFonts {
    /// The platform's plain sans: Kotlin's `TextFonts.DEFAULT`.
    public static let defaultId = ""

    /// The longest font id stored; anything longer is not one of these, and is read as the default.
    public static let maxId = 40

    public static let all: [TextFont] = [
        TextFont(id: defaultId, name: "System sans", group: .sans),
        TextFont(id: "open-sans", name: "Open Sans", group: .sans),
        TextFont(id: "lato", name: "Lato", group: .sans),
        TextFont(id: "montserrat", name: "Montserrat", group: .sans),
        TextFont(id: "nunito", name: "Nunito", group: .sans),
        TextFont(id: "poppins", name: "Poppins", group: .sans),
        TextFont(id: "work-sans", name: "Work Sans", group: .sans),
        TextFont(id: "source-sans-3", name: "Source Sans 3", group: .sans),
        TextFont(id: "merriweather", name: "Merriweather", group: .serif),
        TextFont(id: "lora", name: "Lora", group: .serif),
        TextFont(id: "playfair-display", name: "Playfair Display", group: .serif),
        TextFont(id: "eb-garamond", name: "EB Garamond", group: .serif),
        TextFont(id: "libre-baskerville", name: "Libre Baskerville", group: .serif),
        TextFont(id: "crimson-pro", name: "Crimson Pro", group: .serif),
        TextFont(id: "roboto-mono", name: "Roboto Mono", group: .mono),
        TextFont(id: "source-code-pro", name: "Source Code Pro", group: .mono),
        TextFont(id: "ibm-plex-mono", name: "IBM Plex Mono", group: .mono),
        TextFont(id: "courier-prime", name: "Courier Prime", group: .mono),
        TextFont(id: "space-mono", name: "Space Mono", group: .mono),
        TextFont(id: "caveat", name: "Caveat", group: .handwriting),
        TextFont(id: "patrick-hand", name: "Patrick Hand", group: .handwriting),
        TextFont(id: "indie-flower", name: "Indie Flower", group: .handwriting),
        TextFont(id: "shadows-into-light", name: "Shadows Into Light", group: .handwriting),
        TextFont(id: "kalam", name: "Kalam", group: .handwriting),
        TextFont(id: "dancing-script", name: "Dancing Script", group: .handwriting),
        TextFont(id: "gloria-hallelujah", name: "Gloria Hallelujah", group: .handwriting),
        TextFont(id: "architects-daughter", name: "Architects Daughter", group: .handwriting),
        TextFont(id: "lobster", name: "Lobster", group: .display),
        TextFont(id: "bebas-neue", name: "Bebas Neue", group: .display),
        TextFont(id: "pacifico", name: "Pacifico", group: .display),
        TextFont(id: "abril-fatface", name: "Abril Fatface", group: .display),
        TextFont(id: "righteous", name: "Righteous", group: .display),
        TextFont(id: "fredoka", name: "Fredoka", group: .display),
    ]

    /// The font with `id`, or nil when no font offered has it.
    public static func find(_ id: String) -> TextFont? { all.first { $0.id.kEquals(id) } }

    /// `id` when it names a font offered, else the default: a box from a newer app keeps its words.
    public static func known(_ id: String) -> String { find(id) != nil ? id : defaultId }

    /// The font whose name or id matches `name`, ignoring case and spaces, or nil. Used by the connector.
    public static func named(_ name: String) -> TextFont? {
        let wanted = lettersAndDigits(name.lowercased())
        return all.first { font in
            lettersAndDigits(font.name.lowercased()).kEquals(wanted) || lettersAndDigits(font.id).kEquals(wanted)
        }
    }

    /// Kotlin's `filter { it.isLetterOrDigit() }`, one UTF-16 unit at a time.
    private static func lettersAndDigits(_ text: String) -> String {
        let kept = text.utf16.filter { unit in
            guard let scalar = Unicode.Scalar(UInt32(unit)) else { return false }
            switch scalar.properties.generalCategory {
            case .uppercaseLetter, .lowercaseLetter, .titlecaseLetter, .modifierLetter, .otherLetter, .decimalNumber: return true
            default: return false
            }
        }
        return String(decoding: kept, as: UTF16.self)
    }
}
