import Foundation

/// Access tokens for the person's Drive, from whatever signed them in.
/// Android's `TokenSource`.
public protocol TokenSource: Sendable {
    /// A token for Drive's app data folder. Throws ``RemoteError/auth(_:)`` when the person must sign in again.
    func token() async throws -> String

    /// Drive refused `stale`: forget it, and give a fresh one.
    func refresh(stale: String) async throws -> String
}

/// A ``RemoteStore`` in the app data folder of the person's own Google Drive:
/// a folder only Bansho (any Bansho client of the same Google Cloud project)
/// can see, which counts toward their Google storage. See
/// `docs/spec/sync-format.md`. Android's `DriveStore`.
///
/// Names are kept whole as Drive file names; Drive's file ids are learnt from
/// the listing. Requests carry the access token and nothing else of the
/// person's.
///
/// Drive's refusals come back as ``RemoteError``; a network failure stays the
/// `URLError` it was, so the caller can tell being offline.
public actor DriveStore: RemoteStore, SpaceReporter {
    private let tokens: any TokenSource
    private let http: any Http
    private let pause: @Sendable (Duration) async throws -> Void

    /// Drive's id for each name, from the last listing and from what this store wrote since.
    private var ids: [String: String] = [:]
    private var token: String?

    /// - pause: waits before asking a busy Drive again; tests pass one that does not wait.
    public init(
        tokens: any TokenSource,
        http: any Http = URLSessionHttp(),
        pause: @escaping @Sendable (Duration) async throws -> Void = { try await Task.sleep(for: $0) }
    ) {
        self.tokens = tokens
        self.http = http
        self.pause = pause
    }

    public func list() async throws -> [RemoteFile] {
        var found: [RemoteFile] = []
        var seen: Set<String> = []
        var learnt: [String: String] = [:]
        var page: String?
        repeat {
            let url = "\(Self.api)/files?spaces=appDataFolder&pageSize=1000"
                + "&fields=\(formEncode("nextPageToken,files(id,name,size)"))"
                + (page.map { "&pageToken=\(formEncode($0))" } ?? "")
            let json = try parse(try await call(HttpRequest("GET", url)).body)
            for case let file as [String: Any] in json["files"] as? [Any] ?? [] {
                guard let name = text(file, "name"), let id = text(file, "id") else { continue }
                // Drive allows two files of one name; either will do, since such files are the same.
                if seen.contains(name) { continue }
                seen.insert(name)
                found.append(RemoteFile(name: name, size: size(file["size"])))
                learnt[name] = id
            }
            page = text(json, "nextPageToken")
        } while page != nil
        // A file written a moment ago may not be listed yet: its id is kept until the listing has it.
        ids.merge(learnt) { _, listed in listed }
        return found
    }

    public func read(_ name: String) async throws -> Data {
        guard let id = try await idOf(name) else { throw RemoteError.missing(name) }
        return try await call(HttpRequest("GET", "\(Self.api)/files/\(id)?alt=media"), missing: name).body
    }

    public func download(_ name: String, to target: URL) async throws {
        guard let id = try await idOf(name) else { throw RemoteError.missing(name) }
        _ = try await call(HttpRequest("GET", "\(Self.api)/files/\(id)?alt=media", saveTo: target), missing: name)
    }

    public func write(_ name: String, _ bytes: Data) async throws {
        if try await replace(name, body: bytes) { return }
        if bytes.count <= Self.simpleLimit {
            try await create(name, bytes)
        } else {
            try await resumable(name, body: bytes, length: Int64(bytes.count))
        }
    }

    public func upload(_ name: String, from source: URL) async throws {
        if try await replace(name, file: source) { return }
        let length = try fileSize(source)
        if length <= Int64(Self.simpleLimit) {
            try await create(name, Data(contentsOf: source))
        } else {
            try await resumable(name, file: source, length: length)
        }
    }

    public func delete(_ name: String) async throws {
        var id = ids.removeValue(forKey: name)
        if id == nil { id = try await lookUp(name) }
        guard let id else { return }
        let response = try await send(HttpRequest("DELETE", "\(Self.api)/files/\(id)"))
        if !response.ok && response.code != 404 { throw failure(response) }
    }

    public func space() async throws -> DriveSpace? {
        try await about().space
    }

    /// Who is signed in and how full their storage is: shown to the person, never stored elsewhere.
    public func about() async throws -> (email: String?, space: DriveSpace?) {
        let url = "\(Self.api)/about?fields=\(formEncode("user(emailAddress),storageQuota(limit,usage)"))"
        let json = try parse(try await call(HttpRequest("GET", url)).body)
        let email = (json["user"] as? [String: Any]).flatMap { text($0, "emailAddress") }
        let quota = json["storageQuota"] as? [String: Any]
        let used = quota.flatMap { text($0, "usage") }.flatMap { Int64($0) }
        let space = used.map { DriveSpace(used: $0, limit: quota.flatMap { text($0, "limit") }.flatMap { Int64($0) }) }
        return (email, space)
    }

    // MARK: Requests

    /// Replaces the file of this name in place if this store knows its id.
    /// False when there is none to replace, or it was removed since it was listed: make it afresh.
    private func replace(_ name: String, body: Data? = nil, file: URL? = nil) async throws -> Bool {
        guard let id = ids[name] else { return false }
        let request = HttpRequest(
            "PATCH",
            "\(Self.upload)/files/\(id)?uploadType=media",
            headers: [Self.contentType: Self.octets],
            body: body,
            bodyFile: file
        )
        do {
            _ = try await call(request, missing: name)
            return true
        } catch RemoteError.missing {
            return false
        }
    }

    /// A new file, its name and bytes in one request.
    private func create(_ name: String, _ bytes: Data) async throws {
        let boundary = "bansho" + String(UInt64.random(in: .min ... .max), radix: 16)
        let metadata = try metadata(name)
        var body = Data(capacity: bytes.count + metadata.count + 256)
        body.append(Data("--\(boundary)\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n".utf8))
        body.append(metadata)
        body.append(Data("\r\n--\(boundary)\r\nContent-Type: \(Self.octets)\r\n\r\n".utf8))
        body.append(bytes)
        body.append(Data("\r\n--\(boundary)--\r\n".utf8))
        let response = try await call(
            HttpRequest(
                "POST",
                "\(Self.upload)/files?uploadType=multipart&fields=id",
                headers: [Self.contentType: "multipart/related; boundary=\(boundary)"],
                body: body
            )
        )
        try remember(name, response)
    }

    /// A large file, in a resumable upload: one request to open it, one to send the bytes.
    private func resumable(_ name: String, body: Data? = nil, file: URL? = nil, length: Int64) async throws {
        let open = try await call(
            HttpRequest(
                "POST",
                "\(Self.upload)/files?uploadType=resumable&fields=id",
                headers: [
                    Self.contentType: "application/json; charset=UTF-8",
                    "X-Upload-Content-Type": Self.octets,
                    "X-Upload-Content-Length": String(length),
                ],
                body: try metadata(name)
            )
        )
        guard let location = open.headers["location"] else { throw RemoteError.failed("Drive gave no upload address") }
        guard location.hasPrefix("\(Self.upload)/") else { throw RemoteError.failed("Drive gave an unexpected upload address") }
        let sent = try await call(HttpRequest("PUT", location, headers: [Self.contentType: Self.octets], body: body, bodyFile: file))
        try remember(name, sent)
    }

    private func remember(_ name: String, _ response: HttpResponse) throws {
        guard let id = text(try parse(response.body), "id") else { throw RemoteError.failed("Drive did not say which file it made") }
        ids[name] = id
    }

    private func idOf(_ name: String) async throws -> String? {
        if let id = ids[name] { return id }
        return try await lookUp(name)
    }

    /// Finds a file Drive did not list yet, by its name.
    private func lookUp(_ name: String) async throws -> String? {
        let escaped = name.replacingOccurrences(of: "\\", with: "\\\\").replacingOccurrences(of: "'", with: "\\'")
        let query = "name = '\(escaped)'"
        let url = "\(Self.api)/files?spaces=appDataFolder&q=\(formEncode(query))&fields=\(formEncode("files(id,name)"))"
        let json = try parse(try await call(HttpRequest("GET", url)).body)
        let files = json["files"] as? [Any] ?? []
        guard let id = files.lazy.compactMap({ ($0 as? [String: Any]).flatMap { self.text($0, "id") } }).first else { return nil }
        ids[name] = id
        return id
    }

    /// Sends `request` with a token, once more with a fresh token if Drive
    /// refused the first, and again after a pause when Drive is busy.
    /// A missing file is ``RemoteError/missing(_:)`` when `missing` names it.
    private func call(_ request: HttpRequest, missing: String? = nil) async throws -> HttpResponse {
        var attempt = 0
        while true {
            let response = try await send(request)
            if response.ok { return response }
            if response.code == 404, let missing {
                ids[missing] = nil
                throw RemoteError.missing(missing)
            }
            if busy(response) && attempt < Self.retries {
                try await pause(.milliseconds(Self.backoffMillis << attempt))
                attempt += 1
                continue
            }
            throw failure(response)
        }
    }

    private func send(_ request: HttpRequest) async throws -> HttpResponse {
        let first: String
        if let token {
            first = token
        } else {
            first = try await tokens.token()
            token = first
        }
        let response = try await http.send(withToken(request, first))
        if response.code != 401 { return response }
        let fresh = try await tokens.refresh(stale: first)
        token = fresh
        let again = try await http.send(withToken(request, fresh))
        if again.code == 401 { throw RemoteError.auth("Google refused the sign-in") }
        return again
    }

    private func withToken(_ request: HttpRequest, _ token: String) -> HttpRequest {
        var signed = request
        signed.headers["Authorization"] = "Bearer \(token)"
        return signed
    }

    private func busy(_ response: HttpResponse) -> Bool {
        response.code == 429 || response.code >= 500
            || (response.code == 403 && ["rateLimitExceeded", "userRateLimitExceeded"].contains(reason(response)))
    }

    private func failure(_ response: HttpResponse) -> RemoteError {
        let reason = reason(response)
        if reason == "storageQuotaExceeded" { return .full("Google storage is full") }
        if response.code == 403, let reason, ["insufficientPermissions", "appNotAuthorizedToFile", "insufficientFilePermissions"].contains(reason) {
            return .auth("Bansho may no longer use this Drive (\(reason))")
        }
        return .failed("Drive answered \(response.code)" + (reason.map { " (\($0))" } ?? ""))
    }

    /// The reason Drive gives for an error, as in `{"error": {"errors": [{"reason": ...}]}}`.
    private func reason(_ response: HttpResponse) -> String? {
        guard let json = try? parse(response.body), let error = json["error"] as? [String: Any] else { return nil }
        let errors = error["errors"] as? [Any] ?? []
        if let reason = errors.lazy.compactMap({ ($0 as? [String: Any]).flatMap { self.text($0, "reason") } }).first {
            return reason
        }
        switch error["status"] {
        case let status as String: return status
        case let status as NSNumber: return status.stringValue
        default: return nil
        }
    }

    // MARK: Parts

    private func metadata(_ name: String) throws -> Data {
        try JSONSerialization.data(
            withJSONObject: ["name": name, "parents": ["appDataFolder"]],
            options: [.sortedKeys, .withoutEscapingSlashes]
        )
    }

    private func parse(_ bytes: Data) throws -> [String: Any] {
        guard let json = try? JSONSerialization.jsonObject(with: bytes) as? [String: Any] else {
            throw RemoteError.failed("Drive sent something unexpected")
        }
        return json
    }

    /// A string field; nil when it is missing or not a string.
    private nonisolated func text(_ object: [String: Any], _ key: String) -> String? {
        object[key] as? String
    }

    /// A file's size, which Drive sends as a string; a whole number is taken too, and anything else is 0.
    private func size(_ value: Any?) -> Int64 {
        switch value {
        case let text as String:
            return Int64(text) ?? 0
        case let number as NSNumber where CFGetTypeID(number) != CFBooleanGetTypeID():
            let whole = number.int64Value
            return NSNumber(value: whole) == number ? whole : 0
        default:
            return 0
        }
    }

    private func fileSize(_ url: URL) throws -> Int64 {
        let attributes = try FileManager.default.attributesOfItem(atPath: url.path)
        return (attributes[.size] as? NSNumber)?.int64Value ?? 0
    }

    static let api = "https://www.googleapis.com/drive/v3"
    static let upload = "https://www.googleapis.com/upload/drive/v3"
    private static let contentType = "Content-Type"
    private static let octets = "application/octet-stream"

    /// Larger files go in a resumable upload, as Drive asks.
    static let simpleLimit = 5 * 1024 * 1024

    private static let retries = 4
    private static let backoffMillis = 1_000
}
