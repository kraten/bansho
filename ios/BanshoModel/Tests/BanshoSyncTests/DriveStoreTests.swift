import Foundation
import Testing
@testable import BanshoSync

/// The Drive transport against a stand-in for Drive that answers as its
/// documentation says. Android's `DriveStoreTest`, then what only iOS adds.
@Suite("Drive store")
struct DriveStoreTests {
    let drive = FakeDrive()
    let tokens = CountingTokens()
    let pauses = Pauses()
    let store: DriveStore

    init() {
        store = DriveStore(tokens: tokens, http: drive, pause: pauses.pause)
    }

    // MARK: Android's DriveStoreTest

    @Test("writes, lists, reads and deletes in the app data folder")
    func writesListsReadsAndDeletesInTheAppDataFolder() async throws {
        try await store.write("store.json", Data("{}".utf8))
        try await store.write("log/a/000000000001.json.gz", Data([1, 2, 3]))
        try await store.write("blobs/x", Data([9]))

        let listed = try await store.list()

        #expect(Set(listed.map(\.name)) == ["store.json", "log/a/000000000001.json.gz", "blobs/x"])
        #expect(listed.count == 3)
        #expect(listed.first { $0.name == "blobs/x" }?.size == 1)
        #expect(try await store.read("log/a/000000000001.json.gz") == Data([1, 2, 3]))
        let create = try #require(drive.requests.first { $0.method == "POST" })
        #expect(String(data: create.body!, encoding: .isoLatin1)!.contains(#""parents":["appDataFolder"]"#))

        try await store.delete("blobs/x")
        #expect(!(try await store.list()).map(\.name).contains("blobs/x"))
    }

    @Test("writing a name again replaces its file")
    func writingANameAgainReplacesItsFile() async throws {
        try await store.write("devices/d.json", Data("one".utf8))
        try await store.write("devices/d.json", Data("two".utf8))

        #expect(drive.files.count == 1)
        #expect(String(decoding: try await store.read("devices/d.json"), as: UTF8.self) == "two")
    }

    @Test("a file not listed yet is found by name")
    func aFileNotListedYetIsFoundByName() async throws {
        drive.put(id: "late", name: "snapshot/x/manifest.json", bytes: Data("m".utf8))

        #expect(String(decoding: try await store.read("snapshot/x/manifest.json"), as: UTF8.self) == "m")
    }

    @Test("a missing file says so")
    func aMissingFileSaysSo() async throws {
        await #expect(throws: RemoteError.missing("log/none")) { try await store.read("log/none") }
    }

    @Test("downloads go straight to a file")
    func downloadsGoStraightToAFile() async throws {
        try await store.write("blobs/y", Data([4, 5, 6]))
        let target = FileManager.default.temporaryDirectory.appendingPathComponent("drive-\(UUID().uuidString).test")
        defer { try? FileManager.default.removeItem(at: target) }

        try await store.download("blobs/y", to: target)

        #expect(try Data(contentsOf: target) == Data([4, 5, 6]))
        let get = try #require(drive.requests.last)
        #expect(get.saveTo == target)
    }

    @Test("a refused token is refreshed once")
    func aRefusedTokenIsRefreshedOnce() async throws {
        drive.refuseToken = "token-1"
        try await store.write("a", Data([1]))

        #expect(tokens.refreshed == 1)
        #expect(drive.files.count == 1)
    }

    @Test("a token refused twice means signing in again")
    func aTokenRefusedTwiceMeansSigningInAgain() async throws {
        let stubborn = Scripted { _ in HttpResponse(code: 401) }
        let refused = DriveStore(tokens: tokens, http: stubborn, pause: pauses.pause)

        await #expect(throws: RemoteError.auth("Google refused the sign-in")) { try await refused.list() }
    }

    @Test("a busy Drive is asked again after a pause")
    func aBusyDriveIsAskedAgainAfterAPause() async throws {
        drive.busyTimes = 2
        try await store.write("a", Data([1]))

        #expect(drive.files.count == 1)
        #expect(pauses.all == [.seconds(1), .seconds(2)])
    }

    @Test("a full Drive says so")
    func aFullDriveSaysSo() async throws {
        drive.full = true

        await #expect(throws: RemoteError.full("Google storage is full")) { try await store.write("a", Data([1])) }
    }

    @Test("listing follows every page")
    func listingFollowsEveryPage() async throws {
        for i in 1...5 { try await store.write("f\(i)", Data([UInt8(i)])) }

        #expect(try await store.list().map(\.name) == ["f1", "f2", "f3", "f4", "f5"])
        #expect(drive.requests.contains { $0.url.contains("&pageToken=p2") })
    }

    @Test("about gives the account and its space")
    func aboutGivesTheAccountAndItsSpace() async throws {
        let (email, space) = try await store.about()

        #expect(email == "student@example.com")
        #expect(space?.used == 1024)
        #expect(space?.limit == 16_106_127_360)
        #expect(try await store.space() == DriveSpace(used: 1024, limit: 16_106_127_360))
    }

    // MARK: The requests, as Android sends them

    @Test("a listing asks Drive's app data folder for ids, names and sizes")
    func listingRequest() async throws {
        _ = try await store.list()

        let request = try #require(drive.requests.first)
        #expect(request.method == "GET")
        #expect(request.url == "https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&pageSize=1000&fields=nextPageToken%2Cfiles%28id%2Cname%2Csize%29")
        #expect(request.headers == ["Authorization": "Bearer token-1"])
    }

    @Test("a new file is one multipart request: its name in the app data folder, then its bytes")
    func multipartLayout() async throws {
        try await store.write("log/a/1.json.gz", Data([0, 0xFF, 13, 10]))

        let request = try #require(drive.requests.first)
        #expect(request.method == "POST")
        #expect(request.url == "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id")
        let type = try #require(request.headers["Content-Type"])
        let boundary = try #require(type.firstMatch(of: /^multipart\/related; boundary=(bansho[0-9a-f]{1,16})$/)?.1)
        var expected = Data("--\(boundary)\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n".utf8)
        expected.append(Data(#"{"name":"log/a/1.json.gz","parents":["appDataFolder"]}"#.utf8))
        expected.append(Data("\r\n--\(boundary)\r\nContent-Type: application/octet-stream\r\n\r\n".utf8))
        expected.append(Data([0, 0xFF, 13, 10]))
        expected.append(Data("\r\n--\(boundary)--\r\n".utf8))
        #expect(request.body == expected)
        #expect(drive.files.first?.file.bytes == Data([0, 0xFF, 13, 10]))
    }

    @Test("a known file is replaced in place, by its id")
    func replaceRequest() async throws {
        try await store.write("devices/d.json", Data("one".utf8))
        try await store.write("devices/d.json", Data("two".utf8))

        let request = try #require(drive.requests.last)
        #expect(request.method == "PATCH")
        #expect(request.url == "https://www.googleapis.com/upload/drive/v3/files/id1?uploadType=media")
        #expect(request.headers["Content-Type"] == "application/octet-stream")
        #expect(request.body == Data("two".utf8))
    }

    @Test("a file removed since it was listed is made afresh")
    func replacedFileGone() async throws {
        try await store.write("a", Data([1]))
        // Another device's tidying removed it.
        try await DriveStore(tokens: CountingTokens(), http: drive).delete("a")

        try await store.write("a", Data([2]))

        #expect(drive.files.map { $0.file } == [FakeDrive.File(name: "a", bytes: Data([2]))])
        #expect(drive.files.first?.id == "id2")
    }

    @Test("a name is looked up with its quotes and backslashes escaped")
    func lookUpEscaping() async throws {
        let name = #"odd\name's"#
        drive.put(id: "odd", name: name, bytes: Data([7]))

        #expect(try await store.read(name) == Data([7]))

        let lookUp = try #require(drive.requests.first)
        #expect(lookUp.url == "https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&q=name+%3D+%27odd%5C%5Cname%5C%27s%27&fields=files%28id%2Cname%29")
        #expect(drive.requests.last?.url == "https://www.googleapis.com/drive/v3/files/odd?alt=media")
    }

    @Test("an id learnt by name is used again without asking")
    func lookUpRemembered() async throws {
        drive.put(id: "late", name: "x", bytes: Data([1]))
        _ = try await store.read("x")
        _ = try await store.read("x")

        #expect(drive.requests.filter { $0.url.contains("q=") }.count == 1)
    }

    @Test("a file gone since it was found is missing, and found afresh next time")
    func readGone() async throws {
        drive.put(id: "x1", name: "x", bytes: Data([1]))
        _ = try await store.read("x")
        try await DriveStore(tokens: CountingTokens(), http: drive).delete("x")

        await #expect(throws: RemoteError.missing("x")) { try await store.read("x") }
        drive.put(id: "x2", name: "x", bytes: Data([2]))
        #expect(try await store.read("x") == Data([2]))
    }

    @Test("deleting a name Drive does not have does nothing")
    func deleteNothing() async throws {
        try await store.delete("nothing")

        #expect(drive.requests.count == 1)
        #expect(drive.requests.first?.url.contains("q=") == true)
    }

    @Test("a deletion Drive answers with 404 is done")
    func deleteAlreadyGone() async throws {
        try await store.write("a", Data([1]))
        try await DriveStore(tokens: CountingTokens(), http: drive).delete("a")

        try await store.delete("a")

        let last = try #require(drive.requests.last)
        #expect(last.method == "DELETE")
        #expect(last.url == "https://www.googleapis.com/drive/v3/files/id1")
    }

    @Test("a deletion Drive refuses says why")
    func deleteRefused() async throws {
        try await store.write("a", Data([1]))
        drive.refuseAll = (500, "backendError")

        await #expect(throws: RemoteError.failed("Drive answered 500 (backendError)")) { try await store.delete("a") }
        #expect(pauses.all.isEmpty)
    }

    @Test("about asks for the account's address and storage only")
    func aboutRequest() async throws {
        _ = try await store.about()

        #expect(drive.requests.first?.url == "https://www.googleapis.com/drive/v3/about?fields=user%28emailAddress%29%2CstorageQuota%28limit%2Cusage%29")
    }

    @Test("storage with no limit has none")
    func unlimitedSpace() async throws {
        let unlimited = Scripted { _ in json(200, #"{"user":{"emailAddress":"a@b.c"},"storageQuota":{"usage":"5"}}"#) }
        let space = try await DriveStore(tokens: tokens, http: unlimited).space()

        #expect(space == DriveSpace(used: 5, limit: nil))
    }

    @Test("one token serves every request until Drive refuses it")
    func tokenKept() async throws {
        try await store.write("a", Data([1]))
        try await store.write("b", Data([2]))
        _ = try await store.list()

        #expect(tokens.issued == 1)
        #expect(drive.requests.allSatisfy { $0.headers["Authorization"] == "Bearer token-1" })
    }

    // MARK: Large files

    @Test("a file over 5 MB is sent in a resumable upload")
    func resumableWrite() async throws {
        let bytes = Data(repeating: 7, count: DriveStore.simpleLimit + 1)
        try await store.write("blobs/big", bytes)

        let open = try #require(drive.requests.first)
        #expect(open.method == "POST")
        #expect(open.url == "https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable&fields=id")
        #expect(open.headers["Content-Type"] == "application/json; charset=UTF-8")
        #expect(open.headers["X-Upload-Content-Type"] == "application/octet-stream")
        #expect(open.headers["X-Upload-Content-Length"] == String(DriveStore.simpleLimit + 1))
        #expect(open.body == Data(#"{"name":"blobs/big","parents":["appDataFolder"]}"#.utf8))
        let put = try #require(drive.requests.last)
        #expect(put.method == "PUT")
        #expect(put.url == drive.uploadAddress)
        #expect(put.headers["Content-Type"] == "application/octet-stream")
        #expect(drive.files.map { $0.file } == [FakeDrive.File(name: "blobs/big", bytes: bytes)])
    }

    @Test("a file of exactly 5 MB still goes in one request")
    func simpleLimit() async throws {
        try await store.write("blobs/edge", Data(repeating: 1, count: DriveStore.simpleLimit))

        #expect(drive.requests.count == 1)
        #expect(drive.requests.first?.url.contains("uploadType=multipart") == true)
    }

    @Test("an upload address off Drive's upload API is refused, and nothing is sent there")
    func unexpectedUploadAddress() async throws {
        drive.uploadAddress = "https://elsewhere.example/upload/drive/v3/files?upload_id=up"

        await #expect(throws: RemoteError.failed("Drive gave an unexpected upload address")) {
            try await store.write("blobs/big", Data(repeating: 7, count: DriveStore.simpleLimit + 1))
        }
        #expect(!drive.requests.contains { $0.method == "PUT" })
    }

    @Test("a resumable upload with no address says so")
    func noUploadAddress() async throws {
        let silent = Scripted { _ in json(200, "{}") }
        let store = DriveStore(tokens: tokens, http: silent)

        await #expect(throws: RemoteError.failed("Drive gave no upload address")) {
            try await store.write("blobs/big", Data(repeating: 7, count: DriveStore.simpleLimit + 1))
        }
    }

    @Test("a small file is uploaded in one request")
    func uploadSmallFile() async throws {
        let source = try temporaryFile(Data([1, 2, 3]))
        defer { try? FileManager.default.removeItem(at: source) }

        try await store.upload("blobs/s", from: source)

        #expect(drive.requests.count == 1)
        #expect(drive.files.map { $0.file } == [FakeDrive.File(name: "blobs/s", bytes: Data([1, 2, 3]))])
    }

    @Test("a large file is streamed from disk, not held in memory")
    func uploadLargeFile() async throws {
        let bytes = Data(repeating: 3, count: DriveStore.simpleLimit + 10)
        let source = try temporaryFile(bytes)
        defer { try? FileManager.default.removeItem(at: source) }

        try await store.upload("blobs/l", from: source)

        let put = try #require(drive.requests.last)
        #expect(put.method == "PUT")
        #expect(put.body == nil)
        #expect(put.bodyFile == source)
        #expect(drive.requests.first?.headers["X-Upload-Content-Length"] == String(bytes.count))
        #expect(drive.files.map { $0.file } == [FakeDrive.File(name: "blobs/l", bytes: bytes)])
    }

    @Test("a known file is replaced from disk in place")
    func uploadReplaces() async throws {
        try await store.write("blobs/r", Data([1]))
        let source = try temporaryFile(Data([2]))
        defer { try? FileManager.default.removeItem(at: source) }

        try await store.upload("blobs/r", from: source)

        let patch = try #require(drive.requests.last)
        #expect(patch.method == "PATCH")
        #expect(patch.bodyFile == source)
        #expect(drive.files.map { $0.file } == [FakeDrive.File(name: "blobs/r", bytes: Data([2]))])
    }

    // MARK: Refusals

    @Test("Drive's refusals mean signing in again, a full Drive, or a failure", arguments: [
        (403, "insufficientPermissions", RemoteError.auth("Bansho may no longer use this Drive (insufficientPermissions)")),
        (403, "appNotAuthorizedToFile", RemoteError.auth("Bansho may no longer use this Drive (appNotAuthorizedToFile)")),
        (403, "insufficientFilePermissions", RemoteError.auth("Bansho may no longer use this Drive (insufficientFilePermissions)")),
        (403, "storageQuotaExceeded", RemoteError.full("Google storage is full")),
        (400, "storageQuotaExceeded", RemoteError.full("Google storage is full")),
        (403, "accessNotConfigured", RemoteError.failed("Drive answered 403 (accessNotConfigured)")),
        (400, "badRequest", RemoteError.failed("Drive answered 400 (badRequest)")),
    ])
    func refusals(code: Int, reason: String, expected: RemoteError) async throws {
        drive.refuseAll = (code, reason)

        await #expect(throws: expected) { try await store.list() }
        #expect(pauses.all.isEmpty)
    }

    @Test("a busy Drive is asked four more times, waiting longer each time, then the failure is given")
    func busyGivesUp() async throws {
        drive.busyTimes = 10

        await #expect(throws: RemoteError.failed("Drive answered 429 (rateLimitExceeded)")) { try await store.list() }
        #expect(pauses.all == [.seconds(1), .seconds(2), .seconds(4), .seconds(8)])
        #expect(drive.requests.count == 5)
    }

    @Test("Drive's server errors and rate limits count as busy", arguments: [
        (500, "backendError"), (503, "backendError"), (403, "userRateLimitExceeded"), (403, "rateLimitExceeded"),
    ])
    func busyAnswers(code: Int, reason: String) async throws {
        let answers = Answers([json(code, #"{"error":{"errors":[{"reason":"\#(reason)"}]}}"#), json(200, #"{"files":[]}"#)])
        let store = DriveStore(tokens: tokens, http: answers, pause: pauses.pause)

        #expect(try await store.list().isEmpty)
        #expect(pauses.all == [.seconds(1)])
    }

    @Test("an error with only a status gives the status as its reason")
    func statusReason() async throws {
        let answers = Scripted { _ in json(400, #"{"error":{"code":400,"status":"INVALID_ARGUMENT"}}"#) }

        await #expect(throws: RemoteError.failed("Drive answered 400 (INVALID_ARGUMENT)")) {
            try await DriveStore(tokens: tokens, http: answers).list()
        }
    }

    @Test("an answer that is not Drive's JSON is a failure")
    func unreadable() async throws {
        let answers = Scripted { _ in HttpResponse(code: 200, body: Data("<html>".utf8)) }

        await #expect(throws: RemoteError.failed("Drive sent something unexpected")) {
            try await DriveStore(tokens: tokens, http: answers).list()
        }
    }

    @Test("a network failure stays a URLError, so the caller can tell being offline")
    func offline() async throws {
        let unreachable = Scripted { _ in throw URLError(.notConnectedToInternet) }

        await #expect(throws: URLError(.notConnectedToInternet)) { try await DriveStore(tokens: tokens, http: unreachable).list() }
    }

    @Test("a token source that wants a new sign-in stops the store")
    func tokenAuth() async throws {
        struct SignedOut: TokenSource {
            func token() async throws -> String { throw RemoteError.auth("signed out") }
            func refresh(stale: String) async throws -> String { throw RemoteError.auth("signed out") }
        }

        await #expect(throws: RemoteError.auth("signed out")) { try await DriveStore(tokens: SignedOut(), http: drive).list() }
        #expect(drive.requests.isEmpty)
    }

    @Test("a listing keeps the first of two files of one name, and a size given as a number")
    func duplicateNames() async throws {
        let answers = Scripted { _ in
            json(200, #"{"files":[{"id":"1","name":"a","size":"3"},{"id":"2","name":"a","size":"9"},{"id":"3","name":"b","size":12},{"id":"4","name":"c"},{"name":"d"}]}"#)
        }

        let listed = try await DriveStore(tokens: tokens, http: answers).list()

        #expect(listed == [RemoteFile(name: "a", size: 3), RemoteFile(name: "b", size: 12), RemoteFile(name: "c", size: 0)])
    }

    // MARK: Encoding

    @Test("query values are encoded as Java's URLEncoder does")
    func encoding() {
        #expect(formEncode("a b*c.d-e_f~g/h'é,()=+&") == "a+b*c.d-e_f%7Eg%2Fh%27%C3%A9%2C%28%29%3D%2B%26")
        #expect(formEncode("") == "")
    }

    private func temporaryFile(_ bytes: Data) throws -> URL {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("drive-\(UUID().uuidString).part")
        try bytes.write(to: url)
        return url
    }
}

/// Gives these answers in turn, then the last again.
final class Answers: Http, @unchecked Sendable {
    private let lock = NSLock()
    private var left: [HttpResponse]

    init(_ answers: [HttpResponse]) {
        left = answers
    }

    func send(_ request: HttpRequest) async throws -> HttpResponse {
        lock.withLock { left.count > 1 ? left.removeFirst() : left[0] }
    }
}
