import Foundation
@testable import BanshoSync

/// Tokens numbered as they are given, counting refreshes.
final class CountingTokens: TokenSource, @unchecked Sendable {
    private let lock = NSLock()
    private var issuedCount = 0
    private var refreshedCount = 0

    var issued: Int { locked { issuedCount } }
    var refreshed: Int { locked { refreshedCount } }

    func token() async throws -> String {
        locked {
            issuedCount += 1
            return "token-\(issuedCount)"
        }
    }

    func refresh(stale: String) async throws -> String {
        locked {
            refreshedCount += 1
            issuedCount += 1
            return "token-\(issuedCount)"
        }
    }

    private func locked<T>(_ body: () -> T) -> T {
        lock.lock()
        defer { lock.unlock() }
        return body()
    }
}

/// Drive's app data folder, in memory, answering the requests the store makes
/// as Drive's REST API documents. Android's `FakeDrive` in `DriveStoreTest`,
/// with resumable uploads as well.
final class FakeDrive: Http, @unchecked Sendable {
    struct File: Equatable {
        var name: String
        var bytes: Data
    }

    private let lock = NSLock()
    private var stored: [(id: String, file: File)] = []
    private var sent: [HttpRequest] = []
    private var next = 1
    private var pending: [String: String] = [:]

    var refuseToken: String? {
        get { locked { refuse } }
        set { locked { refuse = newValue } }
    }

    var full: Bool {
        get { locked { isFull } }
        set { locked { isFull = newValue } }
    }

    var busyTimes: Int {
        get { locked { busy } }
        set { locked { busy = newValue } }
    }

    /// Where a resumable upload is sent; Drive's own upload address unless a test says otherwise.
    var uploadAddress: String {
        get { locked { address } }
        set { locked { address = newValue } }
    }

    /// An error Drive answers every request with, when set: its status and reason.
    var refuseAll: (code: Int, reason: String)? {
        get { locked { refusal } }
        set { locked { refusal = newValue } }
    }

    private var refuse: String?
    private var isFull = false
    private var busy = 0
    private var address = "https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable&upload_id=up"
    private var refusal: (code: Int, reason: String)?

    /// Every file, by Drive's id, in the order they were made.
    var files: [(id: String, file: File)] { locked { stored } }

    var requests: [HttpRequest] { locked { sent } }

    func put(id: String, name: String, bytes: Data) {
        locked { stored.append((id, File(name: name, bytes: bytes))) }
    }

    func send(_ request: HttpRequest) async throws -> HttpResponse {
        try lock.withLock { try respond(request) }
    }

    private func respond(_ request: HttpRequest) throws -> HttpResponse {
        sent.append(request)
        let auth = request.headers["Authorization"]
        if auth == nil || auth == "Bearer \(refuse ?? "")" { return json(401, #"{"error":{"code":401}}"#) }
        if busy > 0 {
            busy -= 1
            return json(429, #"{"error":{"errors":[{"reason":"rateLimitExceeded"}]}}"#)
        }
        if let refusal {
            return json(refusal.code, #"{"error":{"errors":[{"reason":"\#(refusal.reason)"}]}}"#)
        }
        let url = request.url
        switch request.method {
        case "GET" where url.contains("/files?") && url.contains("pageSize=1000"):
            let second = url.contains("pageToken=")
            let page = second ? Array(stored.dropFirst(2)) : Array(stored.prefix(2))
            let more = !second && stored.count > 2 ? #","nextPageToken":"p2""# : ""
            let listed = page.map { #"{"id":"\#($0.id)","name":"\#($0.file.name)","size":"\#($0.file.bytes.count)"}"# }
            return json(200, #"{"files":["# + listed.joined(separator: ",") + "]\(more)}")
        case "GET" where url.contains("/files?") && url.contains("q="):
            // Drive's query language: name = '<name>', with \\ and \' inside the quotes.
            let query = url.components(separatedBy: "q=")[1].components(separatedBy: "&")[0]
            let decoded = query.replacingOccurrences(of: "+", with: " ").removingPercentEncoding ?? ""
            guard decoded.hasPrefix("name = '"), decoded.hasSuffix("'") else { return json(400, #"{"error":{"code":400}}"#) }
            var wanted = ""
            var escaped = false
            for character in decoded.dropFirst("name = '".count).dropLast() {
                if escaped || character != "\\" {
                    wanted.append(character)
                    escaped = false
                } else {
                    escaped = true
                }
            }
            let match = stored.filter { $0.file.name == wanted }
            return json(200, #"{"files":["# + match.map { #"{"id":"\#($0.id)","name":"\#($0.file.name)"}"# }.joined(separator: ",") + "]}")
        case "GET" where url.contains("alt=media"):
            let id = between(url, "/files/", "?")
            guard let file = stored.first(where: { $0.id == id })?.file else { return json(404, #"{"error":{"code":404}}"#) }
            if let target = request.saveTo {
                try file.bytes.write(to: target)
                return HttpResponse(code: 200)
            }
            return HttpResponse(code: 200, body: file.bytes)
        case "POST" where url.contains("uploadType=multipart"):
            if isFull { return json(403, #"{"error":{"errors":[{"reason":"storageQuotaExceeded"}]}}"#) }
            let body = String(data: request.body!, encoding: .isoLatin1)!
            guard let name = body.firstMatch(of: /"name":"([^"]+)"/)?.1 else { return json(400, #"{"error":{"code":400}}"#) }
            let boundary = request.headers["Content-Type"]!.components(separatedBy: "boundary=")[1]
            // The second part, by bytes: a string would take "\r\n" as one character.
            let raw = request.body!
            let marker = Data("--\(boundary)".utf8)
            let first = raw.range(of: marker)!
            let second = raw.range(of: marker, in: first.upperBound..<raw.endIndex)!
            let third = raw.range(of: marker, in: second.upperBound..<raw.endIndex)!
            let part = raw[second.upperBound..<third.lowerBound]
            let start = part.range(of: Data("\r\n\r\n".utf8))!.upperBound
            return made(String(name), Data(part[start..<part.endIndex - 2]))
        case "POST" where url.contains("uploadType=resumable"):
            if isFull { return json(403, #"{"error":{"errors":[{"reason":"storageQuotaExceeded"}]}}"#) }
            let metadata = try JSONSerialization.jsonObject(with: request.body!) as! [String: Any]
            pending[address] = metadata["name"] as? String
            return HttpResponse(code: 200, headers: ["location": address], body: Data())
        case "PUT":
            guard let name = pending.removeValue(forKey: url) else { return json(404, #"{"error":{"code":404}}"#) }
            return made(name, try request.body ?? Data(contentsOf: request.bodyFile!))
        case "PATCH" where url.contains("uploadType=media"):
            let id = between(url, "/files/", "?")
            guard let index = stored.firstIndex(where: { $0.id == id }) else { return json(404, #"{"error":{"code":404}}"#) }
            stored[index].file.bytes = try request.body ?? Data(contentsOf: request.bodyFile!)
            return json(200, #"{"id":"\#(id)"}"#)
        case "DELETE":
            let id = String(url.components(separatedBy: "/files/")[1])
            guard let index = stored.firstIndex(where: { $0.id == id }) else { return json(404, "{}") }
            stored.remove(at: index)
            return HttpResponse(code: 204)
        case "GET" where url.contains("/about?"):
            return json(200, #"{"user":{"emailAddress":"student@example.com"},"storageQuota":{"limit":"16106127360","usage":"1024"}}"#)
        default:
            return json(400, #"{"error":{"code":400}}"#)
        }
    }

    private func made(_ name: String, _ bytes: Data) -> HttpResponse {
        let id = "id\(next)"
        next += 1
        stored.append((id, File(name: name, bytes: bytes)))
        return json(200, #"{"id":"\#(id)"}"#)
    }

    private func between(_ text: String, _ start: String, _ end: String) -> String {
        let after = text.components(separatedBy: start)[1]
        return after.components(separatedBy: end)[0]
    }

    private func json(_ code: Int, _ text: String) -> HttpResponse {
        HttpResponse(code: code, body: Data(text.utf8))
    }

    private func locked<T>(_ body: () -> T) -> T {
        lock.lock()
        defer { lock.unlock() }
        return body()
    }
}

/// Answers every request with what `answer` gives, keeping what was asked.
final class Scripted: Http, @unchecked Sendable {
    private let lock = NSLock()
    private var sent: [HttpRequest] = []
    private let answer: @Sendable (HttpRequest) throws -> HttpResponse

    init(_ answer: @escaping @Sendable (HttpRequest) throws -> HttpResponse) {
        self.answer = answer
    }

    var requests: [HttpRequest] {
        lock.lock()
        defer { lock.unlock() }
        return sent
    }

    func send(_ request: HttpRequest) async throws -> HttpResponse {
        lock.withLock { sent.append(request) }
        return try answer(request)
    }
}

/// Pauses that do not wait, kept so a test can see them.
final class Pauses: @unchecked Sendable {
    private let lock = NSLock()
    private var taken: [Duration] = []

    var all: [Duration] {
        lock.lock()
        defer { lock.unlock() }
        return taken
    }

    var pause: @Sendable (Duration) async throws -> Void {
        { [self] duration in
            lock.withLock { taken.append(duration) }
        }
    }
}

func json(_ code: Int, _ text: String, headers: [String: String] = [:]) -> HttpResponse {
    HttpResponse(code: code, headers: headers, body: Data(text.utf8))
}

/// The form fields of a request's body, by name.
func formFields(_ request: HttpRequest) -> [String: String] {
    let text = String(decoding: request.body ?? Data(), as: UTF8.self)
    var fields: [String: String] = [:]
    for pair in text.split(separator: "&") {
        let parts = pair.split(separator: "=", maxSplits: 1).map {
            String($0).replacingOccurrences(of: "+", with: " ").removingPercentEncoding ?? ""
        }
        fields[parts[0]] = parts.count > 1 ? parts[1] : ""
    }
    return fields
}
