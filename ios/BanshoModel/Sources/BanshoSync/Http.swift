import Foundation

/// One HTTP request. The body is `body` or `bodyFile`, never both; a response
/// body goes to `saveTo` when it is given and the request succeeded.
/// Android's `HttpRequest`.
public struct HttpRequest: Sendable {
    public var method: String
    public var url: String
    public var headers: [String: String]
    public var body: Data?
    public var bodyFile: URL?
    public var saveTo: URL?

    public init(
        _ method: String,
        _ url: String,
        headers: [String: String] = [:],
        body: Data? = nil,
        bodyFile: URL? = nil,
        saveTo: URL? = nil
    ) {
        self.method = method
        self.url = url
        self.headers = headers
        self.body = body
        self.bodyFile = bodyFile
        self.saveTo = saveTo
    }
}

/// A response: its status, its headers (names in lower case) and its body,
/// empty when saved to a file. Android's `HttpResponse`.
public struct HttpResponse: Sendable {
    public var code: Int
    public var headers: [String: String]
    public var body: Data

    public init(code: Int, headers: [String: String] = [:], body: Data = Data()) {
        self.code = code
        self.headers = headers
        self.body = body
    }

    public var ok: Bool { (200...299).contains(code) }
}

/// Sends requests. Tests answer with a stand-in. Android's `Http`.
///
/// A failure to reach the server throws a `URLError`, so whoever asked can
/// tell being offline from a refusal, which comes back as a response.
public protocol Http: Sendable {
    func send(_ request: HttpRequest) async throws -> HttpResponse
}

/// ``Http`` over an ephemeral `URLSession`, which keeps no cookies, no cache
/// and no credentials, follows no redirects and sends nothing but what it is
/// given. Android's `UrlHttp`.
///
/// Timeouts are Android's: 60 seconds without a byte read, and 20 seconds to
/// connect. `URLSession` has no timeout for connecting alone, so a request
/// the server has shown no sign of within 20 seconds (no byte of its body
/// taken, no response begun) is given up as timed out.
public final class URLSessionHttp: Http {
    private let session: URLSession
    private let tasks: Tasks

    public convenience init() {
        self.init(connectTimeout: 20, readTimeout: 60)
    }

    /// - protocols: stand-ins for the network, for tests.
    init(
        connectTimeout: TimeInterval,
        readTimeout: TimeInterval,
        maxBodyBytes: Int64 = URLSessionHttp.maxBodyBytes,
        protocols: [AnyClass]? = nil
    ) {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.httpCookieStorage = nil
        configuration.httpShouldSetCookies = false
        configuration.httpCookieAcceptPolicy = .never
        configuration.urlCache = nil
        configuration.urlCredentialStorage = nil
        configuration.requestCachePolicy = .reloadIgnoringLocalAndRemoteCacheData
        configuration.timeoutIntervalForRequest = readTimeout
        configuration.waitsForConnectivity = false
        if let protocols { configuration.protocolClasses = protocols }
        let queue = OperationQueue()
        queue.maxConcurrentOperationCount = 1
        queue.name = "app.bansho.http"
        tasks = Tasks(connectTimeout: connectTimeout, maxBodyBytes: maxBodyBytes)
        session = URLSession(configuration: configuration, delegate: tasks, delegateQueue: queue)
    }

    deinit {
        session.finishTasksAndInvalidate()
    }

    public func send(_ request: HttpRequest) async throws -> HttpResponse {
        guard let url = URL(string: request.url), url.scheme != nil else { throw URLError(.badURL) }
        var asked = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalAndRemoteCacheData, timeoutInterval: session.configuration.timeoutIntervalForRequest)
        asked.httpMethod = request.method
        asked.httpShouldHandleCookies = false
        for (name, value) in request.headers {
            asked.setValue(value, forHTTPHeaderField: name)
        }
        let task: URLSessionTask
        if let body = request.body {
            task = session.uploadTask(with: asked, from: body)
        } else if let file = request.bodyFile {
            task = session.uploadTask(with: asked, fromFile: file)
        } else {
            if ["POST", "PUT", "PATCH"].contains(request.method) { asked.httpBody = Data() }
            task = session.dataTask(with: asked)
        }
        let id = task.taskIdentifier
        return try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { (answer: CheckedContinuation<HttpResponse, any Error>) in
                tasks.start(task, saveTo: request.saveTo, answer: answer)
                // Cancelled before it was started: the handler below found nothing to stop.
                if Task.isCancelled { tasks.cancel(id) }
                task.resume()
            }
        } onCancel: {
            tasks.cancel(id)
        }
    }

    /// A response held in memory is a set of changes or a listing; anything larger goes to a file.
    static let maxBodyBytes: Int64 = 300 * 1024 * 1024

    /// What each running request has received so far, fed by the session's
    /// callbacks on its own serial queue and guarded by a lock for `send`.
    private final class Tasks: NSObject, URLSessionDataDelegate, @unchecked Sendable {
        private struct Running {
            var task: URLSessionTask
            var answer: CheckedContinuation<HttpResponse, any Error>
            var saveTo: URL?
            var response: HTTPURLResponse?
            var body = Data()
            var received: Int64 = 0
            var file: FileHandle?
            var heard = false
            var failure: (any Error)?
        }

        private let lock = NSLock()
        private var running: [Int: Running] = [:]
        private let connectTimeout: TimeInterval
        private let maxBodyBytes: Int64

        init(connectTimeout: TimeInterval, maxBodyBytes: Int64) {
            self.connectTimeout = connectTimeout
            self.maxBodyBytes = maxBodyBytes
        }

        func start(_ task: URLSessionTask, saveTo: URL?, answer: CheckedContinuation<HttpResponse, any Error>) {
            let id = task.taskIdentifier
            locked { running[id] = Running(task: task, answer: answer, saveTo: saveTo) }
            DispatchQueue.global().asyncAfter(deadline: .now() + connectTimeout) { [weak self] in
                self?.giveUpIfUnheard(id)
            }
        }

        func cancel(_ id: Int) {
            let task = locked { () -> URLSessionTask? in
                guard running[id] != nil else { return nil }
                running[id]?.failure = CancellationError()
                return running[id]?.task
            }
            task?.cancel()
        }

        private func giveUpIfUnheard(_ id: Int) {
            let task = locked { () -> URLSessionTask? in
                guard let entry = running[id], !entry.heard, entry.failure == nil else { return nil }
                running[id]?.failure = URLError(.timedOut)
                return entry.task
            }
            task?.cancel()
        }

        // MARK: URLSession callbacks

        func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URLRequest, completionHandler: @escaping @Sendable (URLRequest?) -> Void) {
            // The redirect itself is the answer, as Android's connection gives it.
            completionHandler(nil)
        }

        func urlSession(_ session: URLSession, task: URLSessionTask, didSendBodyData bytesSent: Int64, totalBytesSent: Int64, totalBytesExpectedToSend: Int64) {
            locked { running[task.taskIdentifier]?.heard = true }
        }

        func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive response: URLResponse, completionHandler: @escaping @Sendable (URLSession.ResponseDisposition) -> Void) {
            let id = dataTask.taskIdentifier
            let allowed = locked { () -> Bool in
                guard var entry = running[id] else { return false }
                entry.heard = true
                guard let http = response as? HTTPURLResponse else {
                    entry.failure = URLError(.badServerResponse)
                    running[id] = entry
                    return false
                }
                entry.response = http
                if let target = entry.saveTo, (200...299).contains(http.statusCode) {
                    do {
                        try? FileManager.default.removeItem(at: target)
                        guard FileManager.default.createFile(atPath: target.path, contents: nil) else {
                            throw CocoaError(.fileWriteUnknown, userInfo: [NSFilePathErrorKey: target.path])
                        }
                        entry.file = try FileHandle(forWritingTo: target)
                    } catch {
                        entry.failure = error
                        running[id] = entry
                        return false
                    }
                }
                running[id] = entry
                return true
            }
            completionHandler(allowed ? .allow : .cancel)
        }

        func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
            let id = dataTask.taskIdentifier
            let stop = locked { () -> Bool in
                guard var entry = running[id], entry.failure == nil else { return false }
                if let file = entry.file {
                    do {
                        try file.write(contentsOf: data)
                    } catch {
                        entry.failure = error
                        running[id] = entry
                        return true
                    }
                    running[id] = entry
                    return false
                }
                entry.received += Int64(data.count)
                if entry.received > maxBodyBytes {
                    entry.failure = URLError(.dataLengthExceedsMaximum)
                    entry.body = Data()
                    running[id] = entry
                    return true
                }
                // Moved out first so the append does not copy what came before.
                running[id] = nil
                entry.body.append(data)
                running[id] = entry
                return false
            }
            if stop { dataTask.cancel() }
        }

        func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: (any Error)?) {
            guard let entry = locked({ running.removeValue(forKey: task.taskIdentifier) }) else { return }
            var failure = entry.failure ?? error
            if let file = entry.file {
                do {
                    try file.close()
                } catch {
                    failure = failure ?? error
                }
                if failure != nil, let target = entry.saveTo { try? FileManager.default.removeItem(at: target) }
            }
            if let failure {
                entry.answer.resume(throwing: failure)
                return
            }
            guard let response = entry.response else {
                entry.answer.resume(throwing: URLError(.badServerResponse))
                return
            }
            var headers: [String: String] = [:]
            for (name, value) in response.allHeaderFields {
                guard let name = name as? String else { continue }
                headers[name.lowercased()] = "\(value)"
            }
            entry.answer.resume(returning: HttpResponse(code: response.statusCode, headers: headers, body: entry.body))
        }

        private func locked<T>(_ body: () -> T) -> T {
            lock.lock()
            defer { lock.unlock() }
            return body()
        }
    }
}

/// Text encoded as a form value or a query parameter, as Java's
/// `URLEncoder.encode(text, "UTF-8")` does: letters, digits and `.-*_` as they
/// are, a space as `+`, every other byte of UTF-8 as `%XX`.
func formEncode(_ text: String) -> String {
    var out = ""
    out.reserveCapacity(text.utf8.count)
    for byte in text.utf8 {
        switch byte {
        case UInt8(ascii: "a")...UInt8(ascii: "z"), UInt8(ascii: "A")...UInt8(ascii: "Z"), UInt8(ascii: "0")...UInt8(ascii: "9"),
             UInt8(ascii: "."), UInt8(ascii: "-"), UInt8(ascii: "*"), UInt8(ascii: "_"):
            out.unicodeScalars.append(Unicode.Scalar(byte))
        case UInt8(ascii: " "):
            out.append("+")
        default:
            out.append("%")
            out.append(hexDigits[Int(byte >> 4)])
            out.append(hexDigits[Int(byte & 0x0F)])
        }
    }
    return out
}

/// A form body (`application/x-www-form-urlencoded`) of these fields, in this order.
func formBody(_ fields: KeyValuePairs<String, String>) -> Data {
    Data(fields.map { "\(formEncode($0.key))=\(formEncode($0.value))" }.joined(separator: "&").utf8)
}

private let hexDigits: [Character] = Array("0123456789ABCDEF")
