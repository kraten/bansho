import Foundation
import Testing
@testable import BanshoSync

@Suite("Google tokens")
struct GoogleTokenSourceTests {
    /// A clock a test moves by hand.
    final class Clock: @unchecked Sendable {
        private let lock = NSLock()
        private var time = Date(timeIntervalSince1970: 1_800_000_000)

        var now: Date { lock.withLock { time } }

        func advance(_ seconds: TimeInterval) {
            lock.withLock { time.addTimeInterval(seconds) }
        }
    }

    /// Google's token endpoint giving a1, a2, ... with refreshes counted.
    final class TokenEndpoint: Http, @unchecked Sendable {
        private let lock = NSLock()
        private var given = 0
        private var sent: [HttpRequest] = []
        var turnOver: String?
        var refusal: HttpResponse?
        var delay: Duration = .zero

        var requests: [HttpRequest] { lock.withLock { sent } }

        func send(_ request: HttpRequest) async throws -> HttpResponse {
            if delay > .zero { try await Task.sleep(for: delay) }
            return lock.withLock {
                sent.append(request)
                if let refusal { return refusal }
                given += 1
                let turned = turnOver.map { #","refresh_token":"\#($0)""# } ?? ""
                return json(200, #"{"access_token":"a\#(given)","expires_in":3600\#(turned)}"#)
            }
        }
    }

    struct BrokenVault: RefreshTokenVault {
        struct Locked: Error {}
        func load(account: String) throws -> String? { throw Locked() }
        func save(_ token: String, account: String) throws { throw Locked() }
        func remove(account: String) throws { throw Locked() }
    }

    let clock = Clock()
    let google = TokenEndpoint()
    let vault = MemoryTokenVault(["student@example.com": "r1"])

    private func source(vault: (any RefreshTokenVault)? = nil) -> GoogleTokenSource {
        let clock = clock
        return GoogleTokenSource(
            oauth: GoogleOAuth(clientId: "1-a.apps.googleusercontent.com", http: google)!,
            account: "student@example.com",
            vault: vault ?? self.vault,
            now: { clock.now }
        )
    }

    @Test("a token is made from the saved refresh token, then kept until it nearly runs out")
    func keptUntilItRunsOut() async throws {
        let tokens = source()

        #expect(try await tokens.token() == "a1")
        #expect(formFields(try #require(google.requests.first))["refresh_token"] == "r1")
        clock.advance(3600 - 61)
        #expect(try await tokens.token() == "a1")
        #expect(google.requests.count == 1)
        clock.advance(2)
        #expect(try await tokens.token() == "a2")
        #expect(google.requests.count == 2)
    }

    @Test("a token Google just gave is used without asking again")
    func kept() async throws {
        let tokens = source()
        await tokens.keep(GoogleOAuth.Grant(accessToken: "fresh", expiresIn: 3599, refreshToken: "r1"))

        #expect(try await tokens.token() == "fresh")
        #expect(google.requests.isEmpty)
    }

    @Test("a token Drive refused is replaced")
    func refreshStale() async throws {
        let tokens = source()
        await tokens.keep(GoogleOAuth.Grant(accessToken: "fresh", expiresIn: 3599, refreshToken: nil))

        #expect(try await tokens.refresh(stale: "fresh") == "a1")
        #expect(try await tokens.token() == "a1")
        #expect(google.requests.count == 1)
    }

    @Test("a refused token already replaced by another request is not replaced again")
    func refreshAlreadyRenewed() async throws {
        let tokens = source()
        #expect(try await tokens.token() == "a1")

        #expect(try await tokens.refresh(stale: "older") == "a1")
        #expect(google.requests.count == 1)
    }

    @Test("requests needing a token at once share one renewal")
    func oneRenewalAtATime() async throws {
        google.delay = .milliseconds(50)
        let tokens = source()

        async let first = tokens.token()
        async let second = tokens.token()
        async let third = tokens.refresh(stale: "none")
        let all = try await [first, second, third]

        #expect(all == ["a1", "a1", "a1"])
        #expect(google.requests.count == 1)
    }

    @Test("with no saved refresh token the person must sign in again")
    func noRefreshToken() async throws {
        let tokens = source(vault: MemoryTokenVault())

        await #expect(throws: RemoteError.auth("there is no saved sign-in for this account")) { try await tokens.token() }
        #expect(google.requests.isEmpty)
    }

    @Test("a refresh token Google no longer accepts means signing in again")
    func invalidGrant() async throws {
        google.refusal = json(400, #"{"error":"invalid_grant","error_description":"Token has been expired or revoked."}"#)

        await #expect(throws: RemoteError.auth("Google no longer accepts this sign-in")) { try await source().token() }
    }

    @Test("an app Google no longer knows needs a new sign-in too")
    func notRegistered() async throws {
        google.refusal = json(401, #"{"error":"invalid_client"}"#)

        await #expect(throws: RemoteError.auth("Google does not know this copy of Bansho (invalid_client)")) { try await source().token() }
    }

    @Test("anything else Google refuses is tried again later")
    func otherRefusal() async throws {
        google.refusal = HttpResponse(code: 503)

        await #expect(throws: RemoteError.failed("Google answered 503")) { try await source().token() }
    }

    @Test("a refresh token Google turns over replaces the saved one")
    func turnedOver() async throws {
        google.turnOver = "r2"

        _ = try await source().token()

        #expect(try vault.load(account: "student@example.com") == "r2")
    }

    @Test("a refresh token Google does not turn over stays")
    func notTurnedOver() async throws {
        _ = try await source().token()

        #expect(try vault.load(account: "student@example.com") == "r1")
    }

    @Test("a Keychain that cannot be read is tried again later, not a new sign-in")
    func lockedVault() async throws {
        await #expect(throws: RemoteError.failed("the saved sign-in could not be read")) { try await source(vault: BrokenVault()).token() }
    }

    @Test("a Drive store signs its requests with these tokens and renews a refused one")
    func withDrive() async throws {
        let tokens = source()
        let drive = Scripted { request in
            request.headers["Authorization"] == "Bearer a2" ? json(200, #"{"files":[]}"#) : HttpResponse(code: 401)
        }
        let store = DriveStore(tokens: tokens, http: drive)

        #expect(try await store.list().isEmpty)
        #expect(drive.requests.map { $0.headers["Authorization"] } == ["Bearer a1", "Bearer a2"])
    }
}
