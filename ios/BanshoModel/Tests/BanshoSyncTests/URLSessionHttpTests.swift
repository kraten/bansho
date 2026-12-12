import Foundation
import Testing
@testable import BanshoSync

/// The real `URLSession` transport, with the network replaced by a
/// `URLProtocol` that answers as a test says. Each test uses its own host.
@Suite("URLSession transport")
struct URLSessionHttpTests {
    enum Reply: Sendable {
        case respond(code: Int, headers: [String: String], chunks: [Data])
        case redirect(to: String)
        case fail(URLError)
        /// Never answers, like a server that cannot be reached.
        case silent
    }

    /// What a request looked like when it reached the network.
    struct Seen: Sendable {
        var method: String
        var url: String
        var headers: [String: String]
        var body: Data
    }

    final class Stub: URLProtocol, @unchecked Sendable {
        nonisolated(unsafe) private static var replies: [String: Reply] = [:]
        nonisolated(unsafe) private static var seen: [String: [Seen]] = [:]
        private static let lock = NSLock()

        static func answer(_ host: String, with reply: Reply) {
            lock.withLock { replies[host] = reply }
        }

        static func requests(_ host: String) -> [Seen] {
            lock.withLock { seen[host] ?? [] }
        }

        override class func canInit(with request: URLRequest) -> Bool { true }

        override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

        override func startLoading() {
            let host = request.url?.host ?? ""
            var body = request.httpBody ?? Data()
            if let stream = request.httpBodyStream {
                stream.open()
                var buffer = [UInt8](repeating: 0, count: 64 * 1024)
                while true {
                    let read = stream.read(&buffer, maxLength: buffer.count)
                    if read <= 0 { break }
                    body.append(buffer, count: read)
                }
                stream.close()
            }
            let headers = request.allHTTPHeaderFields ?? [:]
            let seen = Seen(method: request.httpMethod ?? "", url: request.url?.absoluteString ?? "", headers: headers, body: body)
            let reply = Self.lock.withLock {
                Self.seen[host, default: []].append(seen)
                return Self.replies[host] ?? .fail(URLError(.cannotFindHost))
            }
            let url = request.url!
            switch reply {
            case .respond(let code, let headers, let chunks):
                let response = HTTPURLResponse(url: url, statusCode: code, httpVersion: "HTTP/1.1", headerFields: headers)!
                client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
                for chunk in chunks { client?.urlProtocol(self, didLoad: chunk) }
                client?.urlProtocolDidFinishLoading(self)
            case .redirect(let target):
                let response = HTTPURLResponse(url: url, statusCode: 302, httpVersion: "HTTP/1.1", headerFields: ["Location": target])!
                client?.urlProtocol(self, wasRedirectedTo: URLRequest(url: URL(string: target)!), redirectResponse: response)
                client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
                client?.urlProtocolDidFinishLoading(self)
            case .fail(let error):
                client?.urlProtocol(self, didFailWithError: error)
            case .silent:
                break
            }
        }

        override func stopLoading() {}
    }

    private func http(connectTimeout: TimeInterval = 20, maxBodyBytes: Int64 = URLSessionHttp.maxBodyBytes) -> URLSessionHttp {
        URLSessionHttp(connectTimeout: connectTimeout, readTimeout: 60, maxBodyBytes: maxBodyBytes, protocols: [Stub.self])
    }

    private func host() -> String { "h\(UUID().uuidString.prefix(8).lowercased()).test" }

    private func temporary() -> URL {
        FileManager.default.temporaryDirectory.appendingPathComponent("http-\(UUID().uuidString)")
    }

    @Test("the method, headers and body go out as given; header names come back in lower case")
    func sendsAndReceives() async throws {
        let host = host()
        Stub.answer(host, with: .respond(code: 201, headers: ["Content-Type": "application/json", "X-Thing": "1"], chunks: [Data("{".utf8), Data("}".utf8)]))

        let response = try await http().send(HttpRequest("PATCH", "https://\(host)/files/1?uploadType=media", headers: ["Authorization": "Bearer t", "Content-Type": "application/octet-stream"], body: Data([1, 2, 3])))

        #expect(response.code == 201)
        #expect(response.ok)
        #expect(response.headers["content-type"] == "application/json")
        #expect(response.headers["x-thing"] == "1")
        #expect(response.body == Data("{}".utf8))
        let seen = try #require(Stub.requests(host).first)
        #expect(seen.method == "PATCH")
        #expect(seen.url == "https://\(host)/files/1?uploadType=media")
        #expect(seen.headers["Authorization"] == "Bearer t")
        #expect(seen.headers["Content-Type"] == "application/octet-stream")
        #expect(seen.body == Data([1, 2, 3]))
        #expect(seen.headers["Cookie"] == nil)
    }

    @Test("a file body is streamed from disk")
    func fileBody() async throws {
        let host = host()
        Stub.answer(host, with: .respond(code: 200, headers: [:], chunks: []))
        let source = temporary()
        let bytes = Data((0..<200_000).map { UInt8($0 % 251) })
        try bytes.write(to: source)
        defer { try? FileManager.default.removeItem(at: source) }

        _ = try await http().send(HttpRequest("PUT", "https://\(host)/upload", bodyFile: source))

        #expect(Stub.requests(host).first?.body == bytes)
    }

    @Test("a refusal is an answer, not an error")
    func refusalIsAnAnswer() async throws {
        let host = host()
        Stub.answer(host, with: .respond(code: 403, headers: [:], chunks: [Data(#"{"error":{}}"#.utf8)]))

        let response = try await http().send(HttpRequest("GET", "https://\(host)/x"))

        #expect(response.code == 403)
        #expect(!response.ok)
        #expect(response.body == Data(#"{"error":{}}"#.utf8))
    }

    @Test("a body asked for in a file goes there, and only when the request succeeded")
    func saveTo() async throws {
        let host = host()
        let target = temporary()
        defer { try? FileManager.default.removeItem(at: target) }
        Stub.answer(host, with: .respond(code: 200, headers: [:], chunks: [Data([1, 2]), Data([3])]))

        let saved = try await http().send(HttpRequest("GET", "https://\(host)/blob", saveTo: target))

        #expect(saved.body.isEmpty)
        #expect(try Data(contentsOf: target) == Data([1, 2, 3]))

        try FileManager.default.removeItem(at: target)
        Stub.answer(host, with: .respond(code: 404, headers: [:], chunks: [Data("gone".utf8)]))
        let missing = try await http().send(HttpRequest("GET", "https://\(host)/blob", saveTo: target))

        #expect(missing.code == 404)
        #expect(missing.body == Data("gone".utf8))
        #expect(!FileManager.default.fileExists(atPath: target.path))
    }

    @Test("a body larger than may be held in memory is refused")
    func capped() async throws {
        let host = host()
        Stub.answer(host, with: .respond(code: 200, headers: [:], chunks: [Data(count: 6), Data(count: 6)]))

        await #expect(throws: URLError(.dataLengthExceedsMaximum)) {
            try await http(maxBodyBytes: 10).send(HttpRequest("GET", "https://\(host)/big"))
        }
    }

    @Test("the cap does not apply to a body saved to a file")
    func capNotForFiles() async throws {
        let host = host()
        let target = temporary()
        defer { try? FileManager.default.removeItem(at: target) }
        Stub.answer(host, with: .respond(code: 200, headers: [:], chunks: [Data(count: 6), Data(count: 6)]))

        _ = try await http(maxBodyBytes: 10).send(HttpRequest("GET", "https://\(host)/big", saveTo: target))

        #expect(try Data(contentsOf: target).count == 12)
    }

    @Test("a redirect is not followed: it is the answer")
    func noRedirects() async throws {
        let host = host()
        let elsewhere = self.host()
        Stub.answer(host, with: .redirect(to: "https://\(elsewhere)/other"))
        Stub.answer(elsewhere, with: .respond(code: 200, headers: [:], chunks: [Data("followed".utf8)]))

        let response = try await http().send(HttpRequest("GET", "https://\(host)/start"))

        #expect(response.code == 302)
        #expect(response.headers["location"] == "https://\(elsewhere)/other")
        #expect(Stub.requests(elsewhere).isEmpty)
    }

    @Test("a network failure is the URLError it was")
    func networkFailure() async throws {
        let host = host()
        Stub.answer(host, with: .fail(URLError(.notConnectedToInternet)))

        let thrown = await #expect(throws: URLError.self) { try await http().send(HttpRequest("GET", "https://\(host)/x")) }
        #expect(thrown?.code == .notConnectedToInternet)
    }

    @Test("a server that shows no sign of life within the connect timeout has timed out")
    func connectTimeout() async throws {
        let host = host()
        Stub.answer(host, with: .silent)

        await #expect(throws: URLError(.timedOut)) {
            try await http(connectTimeout: 0.2).send(HttpRequest("GET", "https://\(host)/x"))
        }
    }

    @Test("a request whose task is cancelled stops")
    func cancelled() async throws {
        let host = host()
        Stub.answer(host, with: .silent)
        let http = http()

        let request = Task { try await http.send(HttpRequest("GET", "https://\(host)/x")) }
        try await Task.sleep(for: .milliseconds(100))
        request.cancel()

        await #expect(throws: CancellationError.self) { try await request.value }
    }

    @Test("an address that is not one is refused before anything is sent")
    func badAddress() async throws {
        await #expect(throws: URLError(.badURL)) { try await http().send(HttpRequest("GET", "not an address")) }
    }
}
