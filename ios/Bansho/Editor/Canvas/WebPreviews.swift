import BanshoModel
import Foundation

/// Previews of web addresses, Android's `WebPreviews`: the page's title,
/// description, site and picture, fetched once, when a link is added, and
/// kept with the note.
///
/// This and the video player are the only things in Bansho that go online,
/// and only when the user adds a link or presses play. Nothing about the user
/// is sent: only a request for the page, as any browser makes, with no cookies.
enum WebPreviews {
    /// What a preview shows. `image` is its picture's bytes, to be kept with the notebook.
    struct Preview {
        var kind: WebKind
        var url: String
        var title: String
        var description: String
        var site: String
        var image: Data?
        var imageType: String?
    }

    static let maxPageBytes = 768 * 1024
    static let maxJsonBytes = 64 * 1024
    static let maxImageBytes = 5 * 1024 * 1024
    private static let agent = "Mozilla/5.0 (iPad) Bansho"

    private static let session: URLSession = {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.httpCookieStorage = nil
        configuration.httpShouldSetCookies = false
        configuration.urlCache = nil
        configuration.timeoutIntervalForRequest = 8
        return URLSession(configuration: configuration)
    }()

    /// The preview of `url`, fetched now. A YouTube address gives a video; any
    /// other page a card. When the page cannot be reached it gives what is known
    /// without it (the address and its site), never an error.
    static func preview(_ url: String) async -> Preview {
        if let video = Links.youTubeId(url) { return await videoPreview(url, video) }
        let site = Links.site(url)
        guard let page = await fetch(url, limit: maxPageBytes),
              page.type?.lowercased().contains("html") != false
        else { return Preview(kind: .card, url: url, title: "", description: "", site: site) }
        let meta = parse(String(decoding: page.bytes, as: UTF8.self), base: page.url)
        var preview = Preview(kind: .card, url: url, title: meta.title, description: meta.description, site: meta.site ?? site)
        if let image = meta.image, let got = await picture(image) {
            preview.image = got.bytes
            preview.imageType = got.type
        }
        return preview
    }

    private static func videoPreview(_ url: String, _ video: String) async -> Preview {
        // YouTube's own description of a video: its title and channel, as JSON.
        var title = ""
        var channel = ""
        let watch = "https://www.youtube.com/watch?v=\(video)"
        let query = watch.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? watch
        if let found = await fetch("https://www.youtube.com/oembed?format=json&url=\(query)", limit: maxJsonBytes),
           let json = try? JSONSerialization.jsonObject(with: found.bytes) as? [String: Any] {
            title = json["title"] as? String ?? ""
            channel = json["author_name"] as? String ?? ""
        }
        var preview = Preview(kind: .video, url: url, title: title, description: channel, site: "youtube.com")
        if let got = await picture("https://i.ytimg.com/vi/\(video)/hqdefault.jpg") {
            preview.image = got.bytes
            preview.imageType = got.type
        }
        return preview
    }

    /// A picture, if the address gives one.
    private static func picture(_ address: String) async -> (bytes: Data, type: String?)? {
        guard let got = await fetch(address, limit: maxImageBytes) else { return nil }
        let type = got.type?.split(separator: ";").first.map { $0.trimmingCharacters(in: .whitespaces).lowercased() }
        if let type, !type.hasPrefix("image/") { return nil }
        return (got.bytes, type ?? "image/jpeg")
    }

    /// Fetches an address, following redirects, reading at most `limit` bytes. Nil for anything but a success.
    private static func fetch(_ address: String, limit: Int) async -> (bytes: Data, url: String, type: String?)? {
        guard Links.isWeb(address), let url = URL(string: address) else { return nil }
        var request = URLRequest(url: url)
        request.setValue(agent, forHTTPHeaderField: "User-Agent")
        request.setValue("text/html,application/json,image/*;q=0.9,*/*;q=0.5", forHTTPHeaderField: "Accept")
        do {
            let (stream, response) = try await session.bytes(for: request)
            guard let http = response as? HTTPURLResponse, (200..<300).contains(http.statusCode) else { return nil }
            var bytes = Data()
            for try await byte in stream {
                bytes.append(byte)
                if bytes.count >= limit { break }
            }
            return (bytes, http.url?.absoluteString ?? address, http.value(forHTTPHeaderField: "Content-Type"))
        } catch {
            return nil
        }
    }

    /// What a page says about itself in its head.
    struct Meta: Equatable {
        var title: String
        var description: String
        var site: String?
        var image: String?
    }

    /// Reads a page's own description of itself: the Open Graph tags first,
    /// then the plain ones. The picture's address is made whole against `base`.
    static func parse(_ html: String, base: String) -> Meta {
        let head = String((html.range(of: "</head>", options: .caseInsensitive).map { html[..<$0.lowerBound] } ?? html[...]).prefix(maxPageBytes))
        var metas: [(String, String)] = []
        for tag in matches("<meta\\b[^>]*>", in: head) {
            var attributes: [String: String] = [:]
            for attribute in groups("([a-zA-Z:-]+)\\s*=\\s*(\"([^\"]*)\"|'([^']*)')", in: tag) {
                attributes[attribute[1].lowercased()] = unescape(attribute[3].isEmpty ? attribute[4] : attribute[3])
            }
            let key = (attributes["property"] ?? attributes["name"] ?? "").lowercased()
            let content = attributes["content"] ?? ""
            if !key.isEmpty, !content.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { metas.append((key, content)) }
        }
        func first(_ keys: String...) -> String? {
            for key in keys { if let found = metas.first(where: { $0.0 == key }) { return found.1.trimmingCharacters(in: .whitespacesAndNewlines) } }
            return nil
        }
        let title = first("og:title", "twitter:title")
            ?? groups("<title[^>]*>([\\s\\S]*?)</title>", in: head).first.map { unescape($0[1]).trimmingCharacters(in: .whitespacesAndNewlines) }
            ?? ""
        let description = first("og:description", "twitter:description", "description") ?? ""
        let site = first("og:site_name")
        let image = first("og:image:secure_url", "og:image", "twitter:image", "twitter:image:src").flatMap { URL(string: $0.trimmingCharacters(in: .whitespaces), relativeTo: URL(string: base))?.absoluteString }
        func squeeze(_ text: String) -> String { text.replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression) }
        return Meta(
            title: String(squeeze(title).prefix(300)),
            description: String(squeeze(description).prefix(600)),
            site: site.map { String($0.prefix(120)) },
            image: image.flatMap { Links.isWeb($0) ? $0 : nil }
        )
    }

    private static func matches(_ pattern: String, in text: String) -> [String] {
        groups(pattern, in: text).map { $0[0] }
    }

    private static func groups(_ pattern: String, in text: String) -> [[String]] {
        guard let expression = try? NSRegularExpression(pattern: pattern, options: [.caseInsensitive]) else { return [] }
        let whole = text as NSString
        return expression.matches(in: text, range: NSRange(location: 0, length: whole.length)).map { match in
            (0..<match.numberOfRanges).map { i in
                let range = match.range(at: i)
                return range.location == NSNotFound ? "" : whole.substring(with: range)
            }
        }
    }

    private static let named = ["amp": "&", "lt": "<", "gt": ">", "quot": "\"", "apos": "'", "nbsp": " ", "ndash": "\u{2013}", "mdash": "\u{2014}", "hellip": "\u{2026}"]

    private static func unescape(_ text: String) -> String {
        var out = ""
        var rest = text[...]
        while let amp = rest.firstIndex(of: "&") {
            out += rest[..<amp]
            guard let semi = rest[amp...].firstIndex(of: ";"), rest.distance(from: amp, to: semi) <= 10 else {
                out += "&"
                rest = rest[rest.index(after: amp)...]
                continue
            }
            let name = String(rest[rest.index(after: amp)..<semi])
            var replaced: String?
            if name.lowercased().hasPrefix("#x"), let code = UInt32(name.dropFirst(2), radix: 16), let scalar = Unicode.Scalar(code) {
                replaced = String(Character(scalar))
            } else if name.hasPrefix("#"), let code = UInt32(name.dropFirst()), let scalar = Unicode.Scalar(code) {
                replaced = String(Character(scalar))
            } else {
                replaced = named[name]
            }
            out += replaced ?? String(rest[amp...semi])
            rest = rest[rest.index(after: semi)...]
        }
        return out + rest
    }
}
