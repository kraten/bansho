import Foundation

/// Where each account's refresh token is kept: the Keychain in the app,
/// memory in tests. Nothing else of the sign-in is kept anywhere.
public protocol RefreshTokenVault: Sendable {
    func load(account: String) throws -> String?
    func save(_ token: String, account: String) throws
    func remove(account: String) throws
}

/// A vault kept in memory, for tests and snapshot scenes.
public final class MemoryTokenVault: RefreshTokenVault, @unchecked Sendable {
    private let lock = NSLock()
    private var tokens: [String: String]

    public init(_ tokens: [String: String] = [:]) {
        self.tokens = tokens
    }

    public func load(account: String) throws -> String? {
        locked { tokens[account] }
    }

    public func save(_ token: String, account: String) throws {
        locked { tokens[account] = token }
    }

    public func remove(account: String) throws {
        _ = locked { tokens.removeValue(forKey: account) }
    }

    private func locked<T>(_ body: () -> T) -> T {
        lock.lock()
        defer { lock.unlock() }
        return body()
    }
}

/// Access tokens for one account, made from its refresh token as they run
/// out. The access token is held in memory only, with when it runs out; the
/// refresh token stays in the vault.
///
/// Throws ``RemoteError/auth(_:)`` when there is no refresh token or Google no
/// longer accepts it, so the person is asked to sign in again; a `URLError`
/// when Google could not be reached; ``RemoteError/failed(_:)`` for the rest,
/// tried again later.
public actor GoogleTokenSource: TokenSource {
    public nonisolated let account: String
    private let oauth: GoogleOAuth
    private let vault: any RefreshTokenVault
    private let now: @Sendable () -> Date

    private var current: (token: String, expires: Date)?
    private var renewing: Task<String, any Error>?

    /// A token this close to running out is renewed first.
    static let margin: TimeInterval = 60

    public init(oauth: GoogleOAuth, account: String, vault: any RefreshTokenVault, now: @escaping @Sendable () -> Date = { Date() }) {
        self.oauth = oauth
        self.account = account
        self.vault = vault
        self.now = now
    }

    /// Keeps the access token Google just gave, so the first request need not make another.
    public func keep(_ grant: GoogleOAuth.Grant) {
        current = (grant.accessToken, now().addingTimeInterval(grant.expiresIn))
    }

    public func token() async throws -> String {
        if let current, fresh(current.expires) { return current.token }
        return try await renew()
    }

    public func refresh(stale: String) async throws -> String {
        if let current {
            // Another request renewed it since this one was sent.
            if current.token != stale, fresh(current.expires) { return current.token }
            if current.token == stale { self.current = nil }
        }
        return try await renew()
    }

    private func fresh(_ expires: Date) -> Bool {
        expires.timeIntervalSince(now()) > Self.margin
    }

    /// One renewal at a time: requests that need a token meanwhile wait for the same one.
    private func renew() async throws -> String {
        if let renewing { return try await renewing.value }
        let task = Task { try await self.fetch() }
        renewing = task
        defer { renewing = nil }
        return try await task.value
    }

    private func fetch() async throws -> String {
        let stored: String?
        do {
            stored = try vault.load(account: account)
        } catch {
            throw RemoteError.failed("the saved sign-in could not be read")
        }
        guard let stored else { throw RemoteError.auth("there is no saved sign-in for this account") }
        let grant: GoogleOAuth.Grant
        do {
            grant = try await oauth.refresh(stored)
        } catch let refused as GoogleOAuthError {
            switch refused {
            case .notRegistered(let reason): throw RemoteError.auth("Google does not know this copy of Bansho (\(reason))")
            case .cancelled: throw RemoteError.auth("Google refused the sign-in")
            case .refused(let reason): throw RemoteError.failed(reason)
            }
        }
        if let turned = grant.refreshToken, turned != stored {
            try? vault.save(turned, account: account)
        }
        current = (grant.accessToken, now().addingTimeInterval(grant.expiresIn))
        return grant.accessToken
    }
}
