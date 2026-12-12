import Foundation
import Testing
@testable import BanshoSync

@Suite("Google sign-in")
struct GoogleOAuthTests {
    static let clientId = "123456-abc9.apps.googleusercontent.com"

    private func oauth(_ http: any Http) -> GoogleOAuth {
        GoogleOAuth(clientId: Self.clientId, http: http)!
    }

    private func query(_ url: URL) -> [String: String] {
        let items = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []
        return Dictionary(items.map { ($0.name, $0.value ?? "") }, uniquingKeysWith: { first, _ in first })
    }

    private func attempt(_ state: String = "s1") -> GoogleOAuth.Attempt {
        GoogleOAuth.Attempt(url: URL(string: "https://accounts.google.com")!, state: state, verifier: "v1")
    }

    // MARK: The client id

    @Test("the redirect is the client id reversed")
    func redirect() throws {
        let oauth = try #require(GoogleOAuth(clientId: " \(Self.clientId)\n", http: Scripted { _ in HttpResponse(code: 500) }))

        #expect(oauth.clientId == Self.clientId)
        #expect(oauth.callbackScheme == "com.googleusercontent.apps.123456-abc9")
        #expect(oauth.redirectURI == "com.googleusercontent.apps.123456-abc9:/oauthredirect")
    }

    @Test("anything but an iOS client id of Google's is not set up", arguments: [
        "", "   ", "$(GOOGLE_IOS_CLIENT_ID)", "123456-abc9", ".apps.googleusercontent.com",
        "12 34.apps.googleusercontent.com", "12/34.apps.googleusercontent.com", "12:34.apps.googleusercontent.com",
    ])
    func notAClientId(_ text: String) {
        #expect(GoogleOAuth(clientId: text, http: Scripted { _ in HttpResponse(code: 500) }) == nil)
    }

    // MARK: PKCE and the page

    @Test("the challenge is the verifier's SHA-256 in base64url, as RFC 7636's example")
    func challenge() {
        #expect(GoogleOAuth.challenge(for: "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk") == "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM")
    }

    @Test("a verifier is 43 unreserved characters, new each time")
    func verifier() {
        let verifiers = (0..<20).map { _ in GoogleOAuth.verifier() }

        #expect(Set(verifiers).count == 20)
        for verifier in verifiers {
            #expect(verifier.count == 43)
            #expect(verifier.allSatisfy { $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "-" || $0 == "_") })
        }
    }

    @Test("the page asks for an authorization code for Drive's app data folder alone, with PKCE")
    func authorizationURL() throws {
        let url = oauth(Scripted { _ in HttpResponse(code: 500) }).authorizationURL(state: "st ate", challenge: "ch-al_lenge")

        #expect(url.absoluteString == "https://accounts.google.com/o/oauth2/v2/auth"
            + "?client_id=123456-abc9.apps.googleusercontent.com"
            + "&redirect_uri=com.googleusercontent.apps.123456-abc9%3A%2Foauthredirect"
            + "&response_type=code"
            + "&scope=https%3A%2F%2Fwww.googleapis.com%2Fauth%2Fdrive.appdata"
            + "&code_challenge=ch-al_lenge"
            + "&code_challenge_method=S256"
            + "&state=st+ate")
        let asked = query(url)
        #expect(Set(asked.keys) == ["client_id", "redirect_uri", "response_type", "scope", "code_challenge", "code_challenge_method", "state"])
        #expect(asked["scope"] == "https://www.googleapis.com/auth/drive.appdata")
    }

    @Test("an attempt's page carries its state and its verifier's challenge, never the verifier")
    func attemptPage() {
        let made = oauth(Scripted { _ in HttpResponse(code: 500) }).attempt()
        let asked = query(made.url)

        #expect(asked["state"] == made.state)
        #expect(asked["code_challenge"] == GoogleOAuth.challenge(for: made.verifier))
        #expect(!made.url.absoluteString.contains(made.verifier))
        #expect(made.state.count == 22)
    }

    // MARK: What comes back

    @Test("the code comes back with the attempt's state")
    func callbackCode() throws {
        let callback = URL(string: "com.googleusercontent.apps.123456-abc9:/oauthredirect?state=s1&code=4/0Ab-cd_e&scope=https://www.googleapis.com/auth/drive.appdata")!

        #expect(try oauth(Scripted { _ in HttpResponse(code: 500) }).code(from: callback, for: attempt()) == "4/0Ab-cd_e")
    }

    @Test("what comes back is checked before its code is used", arguments: [
        ("com.googleusercontent.apps.123456-abc9:/oauthredirect?state=s2&code=c", GoogleOAuthError.refused("the answer was not for this sign-in")),
        ("com.googleusercontent.apps.123456-abc9:/oauthredirect?code=c", GoogleOAuthError.refused("the answer was not for this sign-in")),
        ("com.googleusercontent.apps.999-other:/oauthredirect?state=s1&code=c", GoogleOAuthError.refused("the answer did not come from Google's sign-in")),
        ("com.googleusercontent.apps.123456-abc9:/oauthredirect?state=s1", GoogleOAuthError.refused("Google sent no code")),
        ("com.googleusercontent.apps.123456-abc9:/oauthredirect?state=s1&code=", GoogleOAuthError.refused("Google sent no code")),
        ("com.googleusercontent.apps.123456-abc9:/oauthredirect?error=access_denied&state=s1", GoogleOAuthError.cancelled),
        ("com.googleusercontent.apps.123456-abc9:/oauthredirect?error=invalid_client", GoogleOAuthError.notRegistered("invalid_client")),
        ("com.googleusercontent.apps.123456-abc9:/oauthredirect?error=unauthorized_client&state=s1", GoogleOAuthError.notRegistered("unauthorized_client")),
        ("com.googleusercontent.apps.123456-abc9:/oauthredirect?error=redirect_uri_mismatch", GoogleOAuthError.notRegistered("redirect_uri_mismatch")),
        ("com.googleusercontent.apps.123456-abc9:/oauthredirect?error=admin_policy_enforced&state=s1", GoogleOAuthError.refused("Google refused (admin_policy_enforced)")),
    ])
    func callbackRefused(_ callback: String, _ expected: GoogleOAuthError) {
        #expect(throws: expected) { try oauth(Scripted { _ in HttpResponse(code: 500) }).code(from: URL(string: callback)!, for: attempt()) }
    }

    // MARK: Tokens

    @Test("the code is redeemed with the verifier, and no secret")
    func exchange() async throws {
        let http = Scripted { _ in json(200, #"{"access_token":"a1","expires_in":3599,"refresh_token":"r1","scope":"https://www.googleapis.com/auth/drive.appdata","token_type":"Bearer"}"#) }

        let grant = try await oauth(http).exchange(code: "4/0Ab", verifier: "v1")

        #expect(grant == GoogleOAuth.Grant(accessToken: "a1", expiresIn: 3599, refreshToken: "r1"))
        let request = try #require(http.requests.first)
        #expect(request.method == "POST")
        #expect(request.url == "https://oauth2.googleapis.com/token")
        #expect(request.headers == ["Content-Type": "application/x-www-form-urlencoded"])
        #expect(formFields(request) == [
            "client_id": Self.clientId,
            "code": "4/0Ab",
            "code_verifier": "v1",
            "grant_type": "authorization_code",
            "redirect_uri": "com.googleusercontent.apps.123456-abc9:/oauthredirect",
        ])
        #expect(String(decoding: request.body!, as: UTF8.self).hasPrefix("client_id=123456-abc9.apps.googleusercontent.com&code=4%2F0Ab&"))
    }

    @Test("a refresh sends the refresh token and keeps it when Google gives no new one")
    func refresh() async throws {
        let http = Scripted { _ in json(200, #"{"access_token":"a2","expires_in":"3600"}"#) }

        let grant = try await oauth(http).refresh("r1")

        #expect(grant == GoogleOAuth.Grant(accessToken: "a2", expiresIn: 3600, refreshToken: nil))
        let request = try #require(http.requests.first)
        #expect(request.url == "https://oauth2.googleapis.com/token")
        #expect(formFields(request) == ["client_id": Self.clientId, "grant_type": "refresh_token", "refresh_token": "r1"])
    }

    @Test("Google's refusals mean signing in again, an unregistered app, or a refusal", arguments: [
        (400, #"{"error":"invalid_grant","error_description":"Token has been expired or revoked."}"#, RemoteError.auth("Google no longer accepts this sign-in") as any Error),
        (401, #"{"error":"invalid_client","error_description":"Unauthorized"}"#, GoogleOAuthError.notRegistered("invalid_client")),
        (400, #"{"error":"unauthorized_client"}"#, GoogleOAuthError.notRegistered("unauthorized_client")),
        (400, #"{"error":"redirect_uri_mismatch"}"#, GoogleOAuthError.notRegistered("redirect_uri_mismatch")),
        (400, #"{"error":"invalid_request"}"#, GoogleOAuthError.refused("Google answered 400 (invalid_request)")),
        (503, "Service Unavailable", GoogleOAuthError.refused("Google answered 503")),
        (200, #"{"expires_in":3600}"#, GoogleOAuthError.refused("Google gave no token")),
        (200, "not json", GoogleOAuthError.refused("Google gave no token")),
    ] as [(Int, String, any Error & Sendable)])
    func tokenRefusals(code: Int, body: String, expected: any Error & Sendable) async throws {
        let http = Scripted { _ in json(code, body) }

        let thrown = await #expect(throws: (any Error).self) { try await oauth(http).refresh("r1") }

        #expect(String(reflecting: thrown!) == String(reflecting: expected))
    }

    @Test("Google out of reach stays a URLError")
    func tokenOffline() async throws {
        let http = Scripted { _ in throw URLError(.notConnectedToInternet) }

        await #expect(throws: URLError(.notConnectedToInternet)) { try await oauth(http).refresh("r1") }
    }

    @Test("revoking posts the token in the body, never in the address")
    func revoke() async throws {
        let http = Scripted { _ in HttpResponse(code: 200) }

        try await oauth(http).revoke("r1/secret")

        let request = try #require(http.requests.first)
        #expect(request.method == "POST")
        #expect(request.url == "https://oauth2.googleapis.com/revoke")
        #expect(request.headers == ["Content-Type": "application/x-www-form-urlencoded"])
        #expect(formFields(request) == ["token": "r1/secret"])
    }

    @Test("a token Google no longer knows is already revoked")
    func revokeUnknown() async throws {
        try await oauth(Scripted { _ in json(400, #"{"error":"invalid_token","error_description":"Token expired or revoked"}"#) }).revoke("r1")
    }

    @Test("a revocation Google refuses says so")
    func revokeRefused() async throws {
        await #expect(throws: GoogleOAuthError.refused("Google answered 503")) {
            try await oauth(Scripted { _ in HttpResponse(code: 503) }).revoke("r1")
        }
    }

    // MARK: Connecting

    /// Google's token endpoint and Drive, answering a sign-in.
    private func google(about: HttpResponse = json(200, #"{"user":{"emailAddress":"student@example.com"},"storageQuota":{"usage":"1"}}"#)) -> Scripted {
        Scripted { request in
            if request.url == GoogleOAuth.tokenURL {
                return json(200, #"{"access_token":"a1","expires_in":3599,"refresh_token":"r1"}"#)
            }
            if request.url.hasPrefix("https://www.googleapis.com/drive/v3/about?") {
                return request.headers["Authorization"] == "Bearer a1" ? about : HttpResponse(code: 401)
            }
            return HttpResponse(code: 404)
        }
    }

    @Test("connecting redeems the code, then asks Drive whose account it is")
    func connect() async throws {
        let http = google()
        let callback = URL(string: "com.googleusercontent.apps.123456-abc9:/oauthredirect?state=s1&code=c1")!

        let connection = try await oauth(http).connect(callback: callback, attempt: attempt())

        #expect(connection == GoogleOAuth.Connection(account: "student@example.com", grant: GoogleOAuth.Grant(accessToken: "a1", expiresIn: 3599, refreshToken: "r1")))
        #expect(http.requests.map(\.url) == [
            "https://oauth2.googleapis.com/token",
            "https://www.googleapis.com/drive/v3/about?fields=user%28emailAddress%29%2CstorageQuota%28limit%2Cusage%29",
        ])
        #expect(http.requests.allSatisfy { !$0.url.contains("c1") && !$0.url.contains("r1") && !$0.url.contains("a1") })
    }

    @Test("an answer to another sign-in is refused before anything is sent")
    func connectWrongState() async throws {
        let http = google()
        let callback = URL(string: "com.googleusercontent.apps.123456-abc9:/oauthredirect?state=forged&code=c1")!

        await #expect(throws: GoogleOAuthError.refused("the answer was not for this sign-in")) {
            try await oauth(http).connect(callback: callback, attempt: attempt())
        }
        #expect(http.requests.isEmpty)
    }

    @Test("Drive refusing the new token is a refusal to sign in")
    func connectDriveRefuses() async throws {
        let http = google(about: HttpResponse(code: 401))
        let callback = URL(string: "com.googleusercontent.apps.123456-abc9:/oauthredirect?state=s1&code=c1")!

        await #expect(throws: RemoteError.auth("the new token was refused")) {
            try await oauth(http).connect(callback: callback, attempt: attempt())
        }
    }

    @Test("Drive not saying whose account it is is a refusal")
    func connectNoEmail() async throws {
        let http = google(about: json(200, #"{"storageQuota":{"usage":"1"}}"#))
        let callback = URL(string: "com.googleusercontent.apps.123456-abc9:/oauthredirect?state=s1&code=c1")!

        await #expect(throws: GoogleOAuthError.refused("Drive did not say who signed in")) {
            try await oauth(http).connect(callback: callback, attempt: attempt())
        }
    }
}
