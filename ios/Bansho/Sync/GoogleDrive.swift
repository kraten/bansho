import AuthenticationServices
import BanshoSync
import Foundation
import os
import UIKit

/// Access to the app data folder of the person's own Google Drive. Android's
/// `GoogleDrive`. Nothing is asked of Google until the person connects; then
/// the only access asked for is Drive's app data folder, which holds what
/// Bansho writes there and nothing else of theirs.
///
/// Android signs in through Google Play services. Here Google's own sign-in
/// page is shown in the system's web sheet, which offers an account already
/// signed in to Google, and comes back with an authorization code, made safe
/// by PKCE (``GoogleOAuth``). No Google library is used, and the password
/// never reaches the app. The refresh token is kept in the Keychain on this
/// device only (``KeychainVault``); access tokens are held in memory.
///
/// The client id comes from this build's Info.plist, set in
/// `ios/Config/Sync.xcconfig` (see `docs/google-drive-setup.md`).
@MainActor
final class GoogleDrive {
    /// How connecting ended.
    enum Step: Equatable {
        /// Access granted, for this account.
        case connected(account: String)
        /// The person closed Google's page or said no: nothing to tell them.
        case cancelled
        case failed(CloudSync.ConnectFailure)
    }

    /// The Google client id this build signs in with, from `BanshoGoogleClientID`
    /// in its Info.plist. Nil when it is missing, empty, or not an iOS client id
    /// of Google's (still `$(GOOGLE_IOS_CLIENT_ID)`, say): sync is then not set up.
    static var clientId: String? {
        guard let text = Bundle.main.object(forInfoDictionaryKey: "BanshoGoogleClientID") as? String,
              GoogleOAuth.callbackScheme(forClientId: text) != nil
        else { return nil }
        return text.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private let http: any Http
    private let vault: any RefreshTokenVault
    private let log = Logger(subsystem: "app.bansho", category: "drive")
    /// Each account's tokens, so the access token outlives the store that used it.
    private var sources: [String: GoogleTokenSource] = [:]
    /// Google's page while it is up: the session ends if nothing holds it.
    private var signIn: ASWebAuthenticationSession?
    private let anchor = KeyWindowAnchor()

    init(http: any Http = URLSessionHttp(), vault: any RefreshTokenVault = KeychainVault()) {
        self.http = http
        self.vault = vault
    }

    /// Whether this build has a client id to sign in with.
    var isSetUp: Bool { oauth != nil }

    private var oauth: GoogleOAuth? {
        Self.clientId.flatMap { GoogleOAuth(clientId: $0, http: http) }
    }

    /// Connects: shows Google's sign-in page, redeems what it sends back,
    /// keeps the refresh token, then asks Drive whose account it is.
    func begin() async -> Step {
        guard let oauth else { return .failed(.notSetUp) }
        let attempt = oauth.attempt()
        let callback: URL
        do {
            callback = try await show(attempt.url, callbackScheme: oauth.callbackScheme)
        } catch ASWebAuthenticationSessionError.canceledLogin {
            return .cancelled
        } catch {
            log.error("Google's sign-in page could not be shown: \(String(describing: error), privacy: .public)")
            return .failed(.refused)
        }
        do {
            let connection = try await oauth.connect(callback: callback, attempt: attempt)
            let account = connection.account
            if let refresh = connection.grant.refreshToken {
                try vault.save(refresh, account: account)
            } else if try vault.load(account: account) == nil {
                // Google gives an installed app a refresh token at each sign-in; without one, access would end within the hour.
                log.error("Google gave no refresh token")
                return .failed(.refused)
            }
            await tokenSource(account, oauth).keep(connection.grant)
            return .connected(account: account)
        } catch {
            return step(for: error)
        }
    }

    /// Tokens for `account`, renewed quietly while access lasts.
    func tokens(account: String) -> any TokenSource {
        guard let oauth else { return NotSetUp() }
        return tokenSource(account, oauth)
    }

    /// The account's app data folder, to sync through.
    func store(account: String) -> DriveStore {
        DriveStore(tokens: tokens(account: account), http: http)
    }

    /// Gives back Bansho's access to the account's Drive and forgets its
    /// sign-in. What is in the Drive stays.
    func revoke(account: String) async {
        sources[account] = nil
        do {
            if let refresh = try vault.load(account: account), let oauth {
                try await oauth.revoke(refresh)
            }
        } catch {
            log.warning("Could not give back Drive access: \(String(describing: error), privacy: .public)")
        }
        do {
            try vault.remove(account: account)
        } catch {
            log.error("Could not forget the sign-in: \(String(describing: error), privacy: .public)")
        }
    }

    // MARK: Parts

    private func tokenSource(_ account: String, _ oauth: GoogleOAuth) -> GoogleTokenSource {
        if let source = sources[account] { return source }
        let source = GoogleTokenSource(oauth: oauth, account: account, vault: vault)
        sources[account] = source
        return source
    }

    private func step(for error: any Error) -> Step {
        switch error {
        case GoogleOAuthError.cancelled, is CancellationError:
            return .cancelled
        case GoogleOAuthError.notRegistered(let reason):
            log.error("Google does not know this copy of Bansho (\(reason, privacy: .public))")
            return .failed(.notRegistered)
        case is URLError:
            return .failed(.offline)
        default:
            log.error("Google refused to connect Drive: \(String(describing: error), privacy: .public)")
            return .failed(.refused)
        }
    }

    /// Shows `url` in the system's web sheet until Google sends the person back to `callbackScheme`.
    private func show(_ url: URL, callbackScheme: String) async throws -> URL {
        defer { signIn = nil }
        return try await withCheckedThrowingContinuation { (answer: CheckedContinuation<URL, any Error>) in
            let once = Once(answer)
            let session = ASWebAuthenticationSession(url: url, callback: .customScheme(callbackScheme)) { callback, error in
                if let callback {
                    once.resume(.success(callback))
                } else {
                    once.resume(.failure(error ?? ASWebAuthenticationSessionError(.canceledLogin)))
                }
            }
            session.presentationContextProvider = anchor
            // Offers the Google account already signed in on this device.
            session.prefersEphemeralWebBrowserSession = false
            signIn = session
            if !session.start() {
                once.resume(.failure(ASWebAuthenticationSessionError(.presentationContextInvalid)))
            }
        }
    }
}

/// The window Google's page is shown over: the key window.
private final class KeyWindowAnchor: NSObject, ASWebAuthenticationPresentationContextProviding {
    func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
        MainActor.assumeIsolated {
            let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
            let windows = scenes.flatMap(\.windows)
            if let window = windows.first(where: \.isKeyWindow) ?? windows.first { return window }
            return scenes.first.map { UIWindow(windowScene: $0) } ?? ASPresentationAnchor()
        }
    }
}

/// Resumes a continuation once, whichever of the session's answers comes first.
private final class Once: @unchecked Sendable {
    private let lock = NSLock()
    private var answer: CheckedContinuation<URL, any Error>?

    init(_ answer: CheckedContinuation<URL, any Error>) {
        self.answer = answer
    }

    func resume(_ result: Result<URL, any Error>) {
        let pending = lock.withLock { () -> CheckedContinuation<URL, any Error>? in
            defer { answer = nil }
            return answer
        }
        pending?.resume(with: result)
    }
}

/// The tokens of a build with no client id: none, so the account must be connected again.
private struct NotSetUp: TokenSource {
    func token() async throws -> String {
        throw RemoteError.auth("this copy of Bansho has no Google client id")
    }

    func refresh(stale: String) async throws -> String {
        try await token()
    }
}
