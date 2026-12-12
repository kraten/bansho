import Foundation

/// Where an element can take its reader: a web page, or a page of a notebook.
/// The same as Android's `Links`.
///
/// A web link is an `http` or `https` address. A page link is
/// `bansho://page/<page id>`: it names the page itself, so it still leads there
/// after the pages around it are moved, added or deleted.
public enum Links {
    public static let pagePrefix = "bansho://page/"
    public static let maxLength = 2048

    public static func toPage(_ pageId: String) -> String { pagePrefix + pageId }

    /// The page a link leads to, or nil when it leads elsewhere.
    public static func pageOf(_ link: String?) -> String? {
        guard let link, link.kStartsWith(pagePrefix) else { return nil }
        let id = link.kRemovePrefix(pagePrefix)
        return Ids.isValid(id) ? id : nil
    }

    public static func isWeb(_ link: String?) -> Bool {
        guard let link else { return false }
        return link.kStartsWithIgnoringCase("https://") || link.kStartsWithIgnoringCase("http://")
    }

    /// True for a link that may be stored: a web address or a page, and nothing that could run code.
    public static func isValid(_ link: String?) -> Bool {
        guard let link, link.kLength <= maxLength,
              !link.utf16.contains(where: { kIsISOControl($0) || $0 == 0x20 })
        else { return false }
        if pageOf(link) != nil { return true }
        return isWeb(link) && link.kSubstringAfter("://").kSubstringBefore("/").utf16.contains(0x2E)
    }

    /// A web address as typed or pasted, made whole: trimmed, and given
    /// `https://` when it has no scheme. Nil when it is not one.
    public static func cleanWeb(_ text: String) -> String? {
        var trimmed = text.kTrim()
        // Kotlin's removeSurrounding("<", ">"): only when both are there.
        if trimmed.kLength >= 2, trimmed.kStartsWith("<"), trimmed.kEndsWith(">") {
            trimmed = trimmed.kRemovePrefix("<").kRemoveSuffix(">")
        }
        if trimmed.isEmpty { return nil }
        let whole = trimmed.kIndexOf("://") != nil ? trimmed : "https://" + trimmed
        return isWeb(whole) && isValid(whole) ? whole : nil
    }

    /// A link read from storage: kept when valid, dropped otherwise.
    public static func sanitize(_ link: String?) -> String? { isValid(link) ? link : nil }

    /// The YouTube video an address points at, as its eleven-character id, or
    /// nil. Watch pages, short links, shorts, live and embed addresses all count.
    public static func youTubeId(_ url: String) -> String? {
        let text = url.kTrim()
        let range = NSRange(location: 0, length: (text as NSString).length)
        guard let match = youTube.firstMatch(in: text, options: [], range: range),
              let id = Range(match.range(at: 1), in: text)
        else { return nil }
        return String(text[id])
    }

    /// The bare host of a web address, without `www.`: what a card shows for where it leads.
    public static func site(_ url: String) -> String {
        url.kSubstringAfter("://").kSubstringBefore("/").kSubstringBefore("?").kSubstringBefore(":")
            .kRemovePrefix("www.").lowercased()
    }

    private static let youTube = try! NSRegularExpression(
        pattern: #"^(?:https?://)?(?:www\.|m\.|music\.)?(?:youtube\.com/(?:watch\?(?:.*&)?v=|shorts/|live/|embed/)|youtu\.be/|youtube-nocookie\.com/embed/)([A-Za-z0-9_-]{11})(?:[?&#/].*)?$"#,
        options: [.caseInsensitive]
    )
}
