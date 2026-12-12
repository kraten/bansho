import CryptoKit
import Foundation

/// Why signing in to Google did not work.
public enum GoogleOAuthError: Error, Equatable, Sendable {
    /// The person backed out, or said no on Google's page.
    case cancelled
    /// Google does not know this copy of the app: its client id, bundle id or redirect is not registered.
    case notRegistered(String)
    /// Anything else Google refused, or an answer that was not for this sign-in.
    case refused(String)
}

/// Signing in to Google with no Google library: OAuth 2.0 for installed apps,
/// an authorization code with PKCE (S256) shown in the system's own web
/// sheet, asking for Drive's app data folder and nothing else. An iOS client
/// of Google's has no secret, so none is sent.
///
/// This is the part that needs no screen, so it is tested on the Mac; the
/// app shows the page and hands back what Google sent.
public struct GoogleOAuth: Sendable {
    /// Drive's app data folder, and nothing else.
    public static let scope = "https://www.googleapis.com/auth/drive.appdata"

    static let authorizeURL = "https://accounts.google.com/o/oauth2/v2/auth"
    static let tokenURL = "https://oauth2.googleapis.com/token"
    static let revokeURL = "https://oauth2.googleapis.com/revoke"

    /// The app's client id, `<id>.apps.googleusercontent.com`.
    public let clientId: String
    /// The scheme Google sends the person back to: the client id reversed, `com.googleusercontent.apps.<id>`.
    public let callbackScheme: String
    private let http: any Http

    /// Nil when `clientId` is not an iOS client id of Google's.
    public init?(clientId: String, http: any Http = URLSessionHttp()) {
        let whole = clientId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let scheme = Self.callbackScheme(forClientId: whole) else { return nil }
        self.clientId = whole
        self.callbackScheme = scheme
        self.http = http
    }

    /// The scheme Google sends the person back to for `clientId`: `<id>.apps.googleusercontent.com`
    /// becomes `com.googleusercontent.apps.<id>`. Nil when it is not an iOS client id of Google's.
    public static func callbackScheme(forClientId clientId: String) -> String? {
        let suffix = ".apps.googleusercontent.com"
        let whole = clientId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard whole.hasSuffix(suffix) else { return nil }
        let id = whole.dropLast(suffix.count)
        guard !id.isEmpty, id.allSatisfy({ $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "-") }) else { return nil }
        return "com.googleusercontent.apps.\(id)"
    }

    /// Where Google sends the person back, with the code.
    public var redirectURI: String { "\(callbackScheme):/oauthredirect" }

    // MARK: The page

    /// One sign-in: the page to show, and what must come back from it.
    public struct Attempt: Sendable, Equatable {
        public let url: URL
        /// Sent to Google and checked on the way back, so an answer to another sign-in is refused.
        public let state: String
        /// The PKCE secret: only its hash goes in the page's address, and it goes with the code to redeem it.
        public let verifier: String
    }

    /// A new sign-in, with a fresh verifier and state.
    public func attempt() -> Attempt {
        let verifier = Self.verifier()
        let state = Self.randomText(bytes: 16)
        return Attempt(url: authorizationURL(state: state, challenge: Self.challenge(for: verifier)), state: state, verifier: verifier)
    }

    /// Google's sign-in page for this app. An installed app is given a refresh token without asking for one.
    public func authorizationURL(state: String, challenge: String) -> URL {
        let query: KeyValuePairs<String, String> = [
            "client_id": clientId,
            "redirect_uri": redirectURI,
            "response_type": "code",
            "scope": Self.scope,
            "code_challenge": challenge,
            "code_challenge_method": "S256",
            "state": state,
        ]
        let text = query.map { "\(formEncode($0.key))=\(formEncode($0.value))" }.joined(separator: "&")
        return URL(string: "\(Self.authorizeURL)?\(text)")!
    }

    /// The code in what Google sent back, once it is known to answer `attempt`.
    public func code(from callback: URL, for attempt: Attempt) throws -> String {
        guard let parts = URLComponents(url: callback, resolvingAgainstBaseURL: false),
              parts.scheme?.lowercased() == callbackScheme.lowercased()
        else { throw GoogleOAuthError.refused("the answer did not come from Google's sign-in") }
        let items = parts.queryItems ?? []
        func value(_ name: String) -> String? { items.first { $0.name == name }?.value }
        if let error = value("error") { throw Self.failure(error, status: nil) }
        guard value("state") == attempt.state else { throw GoogleOAuthError.refused("the answer was not for this sign-in") }
        guard let code = value("code"), !code.isEmpty else { throw GoogleOAuthError.refused("Google sent no code") }
        return code
    }

    // MARK: Tokens

    /// What Google gives for a code or a refresh token.
    public struct Grant: Sendable, Equatable {
        public var accessToken: String
        /// How long the access token lasts from when it was given, in seconds.
        public var expiresIn: TimeInterval
        /// Given at sign-in; at a refresh, only when Google turns it over.
        public var refreshToken: String?

        public init(accessToken: String, expiresIn: TimeInterval, refreshToken: String?) {
            self.accessToken = accessToken
            self.expiresIn = expiresIn
            self.refreshToken = refreshToken
        }
    }

    /// Redeems the code Google sent back, with the attempt's verifier.
    public func exchange(code: String, verifier: String) async throws -> Grant {
        try await grant([
            "client_id": clientId,
            "code": code,
            "code_verifier": verifier,
            "grant_type": "authorization_code",
            "redirect_uri": redirectURI,
        ])
    }

    /// A fresh access token. Throws ``RemoteError/auth(_:)`` when Google no longer
    /// accepts `refreshToken` and the person must sign in again.
    public func refresh(_ refreshToken: String) async throws -> Grant {
        try await grant([
            "client_id": clientId,
            "grant_type": "refresh_token",
            "refresh_token": refreshToken,
        ])
    }

    /// Gives back the access `token` grants: a refresh token, and every access token made from it.
    /// A token Google no longer knows is taken as already given back.
    public func revoke(_ token: String) async throws {
        let response = try await http.send(
            HttpRequest("POST", Self.revokeURL, headers: [Self.contentType: Self.form], body: formBody(["token": token]))
        )
        if response.ok { return }
        let error = Self.errorCode(response)
        if error == "invalid_token" { return }
        throw Self.failure(error, status: response.code)
    }

    // MARK: Connecting

    /// Who signed in, with what Google gave.
    public struct Connection: Sendable, Equatable {
        public var account: String
        public var grant: Grant
    }

    /// Finishes a sign-in with what Google sent back: the code is redeemed,
    /// then Drive is asked which account the token is for, as Android's
    /// `GoogleDrive.identify` does.
    ///
    /// Throws ``GoogleOAuthError``, ``RemoteError`` when Google or Drive
    /// refused, or a `URLError` when they could not be reached.
    public func connect(callback: URL, attempt: Attempt) async throws -> Connection {
        let code = try code(from: callback, for: attempt)
        let grant = try await exchange(code: code, verifier: attempt.verifier)
        let drive = DriveStore(tokens: FixedToken(value: grant.accessToken), http: http)
        guard let email = try await drive.about().email else { throw GoogleOAuthError.refused("Drive did not say who signed in") }
        return Connection(account: email, grant: grant)
    }

    // MARK: Parts

    private func grant(_ fields: KeyValuePairs<String, String>) async throws -> Grant {
        let response = try await http.send(
            HttpRequest("POST", Self.tokenURL, headers: [Self.contentType: Self.form], body: formBody(fields))
        )
        guard response.ok else { throw Self.failure(Self.errorCode(response), status: response.code) }
        guard let json = try? JSONSerialization.jsonObject(with: response.body) as? [String: Any],
              let access = json["access_token"] as? String, !access.isEmpty
        else { throw GoogleOAuthError.refused("Google gave no token") }
        let expiresIn: TimeInterval
        switch json["expires_in"] {
        case let seconds as NSNumber: expiresIn = seconds.doubleValue
        case let seconds as String: expiresIn = TimeInterval(seconds) ?? 0
        default: expiresIn = 0
        }
        let refresh = (json["refresh_token"] as? String).flatMap { $0.isEmpty ? nil : $0 }
        return Grant(accessToken: access, expiresIn: expiresIn, refreshToken: refresh)
    }

    /// Google's name for what went wrong, as in `{"error": "invalid_grant", "error_description": ...}`.
    static func errorCode(_ response: HttpResponse) -> String? {
        guard let json = try? JSONSerialization.jsonObject(with: response.body) as? [String: Any] else { return nil }
        switch json["error"] {
        case let code as String: return code
        case let error as [String: Any]: return error["status"] as? String
        default: return nil
        }
    }

    /// What Google's error means here.
    static func failure(_ error: String?, status: Int?) -> any Error {
        switch error {
        case "invalid_grant":
            return RemoteError.auth("Google no longer accepts this sign-in")
        case "invalid_client", "unauthorized_client", "redirect_uri_mismatch":
            return GoogleOAuthError.notRegistered(error ?? "")
        case "access_denied":
            return GoogleOAuthError.cancelled
        default:
            let said = [status.map { "Google answered \($0)" } ?? "Google refused", error.map { "(\($0))" }]
            return GoogleOAuthError.refused(said.compactMap { $0 }.joined(separator: " "))
        }
    }

    /// A PKCE verifier: 32 random bytes as base64url, 43 characters.
    static func verifier() -> String {
        randomText(bytes: 32)
    }

    /// The PKCE S256 challenge for `verifier`: base64url of its SHA-256.
    static func challenge(for verifier: String) -> String {
        base64URL(Data(SHA256.hash(data: Data(verifier.utf8))))
    }

    static func randomText(bytes count: Int) -> String {
        var generator = SystemRandomNumberGenerator()
        return base64URL(Data((0..<count).map { _ in UInt8.random(in: .min ... .max, using: &generator) }))
    }

    static func base64URL(_ data: Data) -> String {
        data.base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }

    private static let contentType = "Content-Type"
    private static let form = "application/x-www-form-urlencoded"
}

/// The one token Google just gave, to ask Drive who it is for.
private struct FixedToken: TokenSource {
    let value: String

    func token() async throws -> String { value }

    func refresh(stale: String) async throws -> String {
        throw RemoteError.auth("the new token was refused")
    }
}
