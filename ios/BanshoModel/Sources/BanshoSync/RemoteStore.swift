import Foundation

/// One file in a ``RemoteStore``.
public struct RemoteFile: Equatable, Sendable {
    public var name: String
    public var size: Int64

    public init(name: String, size: Int64) {
        self.name = name
        self.size = size
    }
}

/// Why a store refused. Android's `RemoteMissingException`,
/// `RemoteFullException` and `RemoteAuthException`.
public enum RemoteError: Error, Equatable, Sendable {
    /// The file asked for is not in the store, or no longer.
    case missing(String)
    /// The store refused because the person's storage is full.
    case full(String)
    /// The store needs the person to sign in again, or to grant access again.
    case auth(String)
    /// Anything else the store said no to, in its words. Tried again later.
    case failed(String)
}

/// How much of the person's Google storage is used, in bytes; `limit` is nil when there is none.
public struct DriveSpace: Equatable, Sendable {
    public var used: Int64
    public var limit: Int64?

    public init(used: Int64, limit: Int64?) {
        self.used = used
        self.limit = limit
    }
}

/// Where a library syncs: a flat set of named files, as
/// `docs/spec/sync-format.md` describes. Google Drive's app data folder is
/// one; a test keeps one in memory. Android's `RemoteStore`.
///
/// Every call does its own input and output and may throw: a ``RemoteError``,
/// or a `URLError` when the network fails.
public protocol RemoteStore: AnyObject, Sendable {
    /// Every file in the store. It may lag behind a file written a moment ago.
    func list() async throws -> [RemoteFile]

    /// The bytes of the file named `name`. Throws ``RemoteError/missing(_:)`` when there is none.
    func read(_ name: String) async throws -> Data

    /// Writes the file named `name`, replacing the one of that name if there is one.
    func write(_ name: String, _ bytes: Data) async throws

    /// Writes a copy of the file at `source` as `name`. Large files are streamed, not held in memory.
    func upload(_ name: String, from source: URL) async throws

    /// Copies the file named `name` to `target`. Throws ``RemoteError/missing(_:)`` when there is none.
    func download(_ name: String, to target: URL) async throws

    /// Removes the file named `name`. Nothing happens when there is none.
    func delete(_ name: String) async throws
}

/// A store that can say how full the person's storage is.
public protocol SpaceReporter: Sendable {
    func space() async throws -> DriveSpace?
}

/// A store kept in memory: for tests, and for the app's snapshot scenes.
/// `onWrite` runs before each write, so a test can make things happen in the middle of a sync.
public final class MemoryStore: RemoteStore, @unchecked Sendable {
    private let lock = NSLock()
    private var stored: [String: Data] = [:]
    private var hook: (@Sendable (String) async -> Void)?

    public init(files: [String: Data] = [:]) {
        stored = files
    }

    /// Every file, by name.
    public var files: [String: Data] {
        get { locked { stored } }
        set { locked { stored = newValue } }
    }

    /// Runs before each write and upload, with the name being written.
    public var onWrite: (@Sendable (String) async -> Void)? {
        get { locked { hook } }
        set { locked { hook = newValue } }
    }

    public func list() async throws -> [RemoteFile] {
        locked { stored.keys.sorted().map { RemoteFile(name: $0, size: Int64(stored[$0]?.count ?? 0)) } }
    }

    public func read(_ name: String) async throws -> Data {
        guard let bytes = locked({ stored[name] }) else { throw RemoteError.missing(name) }
        return bytes
    }

    public func write(_ name: String, _ bytes: Data) async throws {
        if let hook = onWrite { await hook(name) }
        locked { stored[name] = bytes }
    }

    public func upload(_ name: String, from source: URL) async throws {
        try await write(name, Data(contentsOf: source))
    }

    public func download(_ name: String, to target: URL) async throws {
        try await read(name).write(to: target)
    }

    public func delete(_ name: String) async throws {
        _ = locked { stored.removeValue(forKey: name) }
    }

    private func locked<T>(_ body: () -> T) -> T {
        lock.lock()
        defer { lock.unlock() }
        return body()
    }
}
