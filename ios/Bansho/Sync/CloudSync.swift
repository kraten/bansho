import BanshoModel
import BanshoSync
import Foundation
import Network
import Observation
import UIKit

/// How the app reaches the person's Google Drive: signing in, and a store for
/// a signed-in account. `GoogleDrive` is the real one.
@MainActor
protocol DriveConnector: AnyObject {
    /// Whether this copy of Bansho has what it needs to sign in to Google.
    var isSetUp: Bool { get }
    /// Asks the person to sign in and allow Bansho its folder in their Drive.
    func connect() async -> DriveConnection
    func store(account: String) -> RemoteStore
    /// Gives back Bansho's access to the account's Drive. What is in it stays.
    func revoke(account: String) async
}

/// How asking the person to connect ended.
enum DriveConnection: Equatable, Sendable {
    case connected(account: String)
    /// The person backed out: nothing to say about it.
    case cancelled
    case failed(CloudSync.ConnectFailure)
}

/// Where the library syncs to, if anywhere, and how that is going. Android's
/// `CloudSync`.
///
/// Nothing here goes online until the person connects an account. Once they
/// have, it syncs a few seconds after each change, every minute while the app
/// is on screen, when asked, and from the background when iOS lets it.
/// Pictures and PDFs move only on a connection that is not metered, unless
/// the person asked for the sync.
@MainActor
@Observable
final class CloudSync {
    enum Problem: Equatable, Sendable {
        /// Google wants the person to sign in again, or Bansho lost its access.
        case signIn
        /// No connection. Tried again later.
        case offline
        /// The person's Google storage is full.
        case full
        /// Another device synced with a newer Bansho, which this one must be updated to read.
        case update
        /// Something else failed. Tried again later.
        case failed
    }

    /// Why connecting an account did not work, until the person tries again.
    enum ConnectFailure: Equatable, Sendable {
        /// This copy of Bansho has no Google client id in its configuration: sync is not set up.
        case notSetUp
        /// Google does not know this copy of the app: its client id or bundle id is not registered.
        case notRegistered
        /// Google could not be reached.
        case offline
        /// Anything else Google refused.
        case refused
    }

    /// - account: the connected account, nil when none is.
    /// - waitingFiles: pictures and PDFs waiting for a connection that is not metered.
    /// - space: how full the account's storage is, when known.
    struct Status: Equatable, Sendable {
        var account: String?
        var syncing = false
        var progress: SyncProgress?
        /// When the last sync finished, in Unix milliseconds.
        var lastSync: Int64?
        var problem: Problem?
        var waitingFiles = 0
        var space: DriveSpace?

        var connected: Bool { account != nil }
    }

    private(set) var status = Status()
    /// True while the person is connecting an account.
    private(set) var connecting = false
    /// Why the last attempt to connect did not, until the person tries again.
    private(set) var connectFailure: ConnectFailure?

    /// The one the app runs.
    static let shared = CloudSync()

    /// How Google is reached; nil in a preview.
    @ObservationIgnored var connector: DriveConnector?
    @ObservationIgnored private var library: DeviceLibrary?
    @ObservationIgnored private var engine: SyncEngine?
    @ObservationIgnored private var saved = Saved(cloud: CloudState(device: Ids.next()), connected: false, lastSync: nil)
    @ObservationIgnored private var store: RemoteStore?
    @ObservationIgnored private var seeded = false
    @ObservationIgnored private var running = false
    @ObservationIgnored private var againManually = false
    @ObservationIgnored private var settleTask: Task<Void, Never>?
    @ObservationIgnored private var watchTask: Task<Void, Never>?
    @ObservationIgnored private var listeners: [UUID: (Incoming) -> Void] = [:]
    @ObservationIgnored private let network = NetworkWatch()
    @ObservationIgnored private let preview: Bool
    @ObservationIgnored private var previewSetUp = false
    /// When something last changed on this device, so an open notebook is not reloaded under the pen.
    @ObservationIgnored private(set) var lastLocalChange = Date.distantPast

    init() {
        preview = false
    }

    /// A stand-in that only shows a status, for snapshot scenes and previews.
    init(preview status: Status, connecting: Bool = false, failure: ConnectFailure? = nil, setUp: Bool = true) {
        self.status = status
        self.connecting = connecting
        self.connectFailure = failure
        preview = true
        previewSetUp = setUp
    }

    /// Whether this copy of Bansho has a Google client id to sign in with.
    var isSetUp: Bool { preview ? previewSetUp : connector?.isSetUp ?? false }

    // MARK: - Starting

    /// Reads what is kept on the device and follows the library. Call once, early.
    func start(library: DeviceLibrary, connector: DriveConnector) {
        guard !preview, self.library == nil else { return }
        self.library = library
        self.connector = connector
        let scratch = FileManager.default.temporaryDirectory.appendingPathComponent("sync-fetch", isDirectory: true)
        engine = SyncEngine(library: library, info: Self.deviceInfo, scratch: { scratch })
        if let state = Self.readState() { saved = state } else { writeState(saved) }
        if saved.connected { status = Status(account: saved.cloud.account, lastSync: saved.lastSync) }
        network.start()
        library.onChange = { [weak self] in self?.libraryChanged() }
        if saved.connected { Task { await cycle(manual: false) } }
    }

    /// Called with what arrived from other devices, after it is written: more than once in a sync
    /// that fetches files. Returns a token to stop listening.
    @discardableResult
    func listen(_ listener: @escaping (Incoming) -> Void) -> UUID {
        let id = UUID()
        listeners[id] = listener
        return id
    }

    func stopListening(_ id: UUID) {
        listeners[id] = nil
    }

    // MARK: - What the person does

    /// Asks the person to sign in to Google and connects their Drive. A
    /// different account from the last one is a different store: everything
    /// this device holds is sent to it, merged with what is already there.
    func connect() {
        guard !connecting else { return }
        guard let connector, connector.isSetUp else {
            connectFailure = .notSetUp
            return
        }
        connecting = true
        connectFailure = nil
        Task {
            let result = await connector.connect()
            connecting = false
            switch result {
            case let .connected(account):
                connected(account)
            case .cancelled:
                break
            case let .failed(reason):
                connectFailure = reason
            }
        }
    }

    private func connected(_ account: String) {
        let previous = saved.cloud
        let cloud: CloudState
        if previous.account == account {
            cloud = previous
        } else {
            library?.resendAll()
            cloud = CloudState(device: previous.device, account: account)
        }
        store = nil
        update(Saved(cloud: cloud, connected: true, lastSync: saved.lastSync))
        status = Status(account: account, lastSync: saved.lastSync)
        BackgroundSync.schedule()
        Task { await cycle(manual: true) }
    }

    /// Stops syncing and gives back Bansho's access to the account's Drive.
    /// What is in the store stays there, and so does everything on this device.
    func disconnect() {
        let account = status.account
        store = nil
        update(Saved(cloud: saved.cloud, connected: false, lastSync: saved.lastSync))
        status = Status()
        BackgroundSync.cancel()
        if let account, let connector {
            Task { await connector.revoke(account: account) }
        }
    }

    /// Syncs now, pictures and PDFs included whatever the connection.
    func syncNow() {
        Task { await cycle(manual: true) }
    }

    /// Forgets why the last attempt to connect failed.
    func dismissConnectFailure() {
        connectFailure = nil
    }

    // MARK: - When to sync

    /// The app came on screen: other devices' changes are looked for every minute while it stays.
    func appeared() {
        guard !preview, watchTask == nil else { return }
        watchTask = Task { [weak self] in
            while !Task.isCancelled {
                guard let self else { return }
                let last = saved.lastSync ?? 0
                if saved.connected, HlcClock.systemMillis() - last > Self.freshMillis { await cycle(manual: false) }
                try? await Task.sleep(for: .seconds(Self.pollSeconds))
            }
        }
    }

    /// The app left the screen: the minute's looking stops, and what is still unsent goes now, while iOS allows.
    func disappeared() {
        watchTask?.cancel()
        watchTask = nil
        guard saved.connected, library?.hasUnsent == true else { return }
        let application = UIApplication.shared
        var background = UIBackgroundTaskIdentifier.invalid
        background = application.beginBackgroundTask(withName: "Bansho sync") {
            application.endBackgroundTask(background)
            background = .invalid
        }
        Task {
            await cycle(manual: false)
            if background != .invalid { application.endBackgroundTask(background) }
        }
        BackgroundSync.schedule()
    }

    /// One sync from the background. False when it failed in a way worth trying again.
    func syncInBackground() async -> Bool {
        guard saved.connected else { return true }
        await cycle(manual: false)
        guard let problem = status.problem else { return true }
        return problem == .signIn || problem == .update
    }

    /// Whether there are changes here that have not been sent.
    var hasUnsent: Bool { saved.connected && library?.hasUnsent == true }

    /// Something changed on this device: once the library has been still a few seconds, it goes.
    private func libraryChanged() {
        lastLocalChange = Date()
        guard saved.connected else { return }
        settleTask?.cancel()
        settleTask = Task { [weak self] in
            try? await Task.sleep(for: .seconds(Self.settleSeconds))
            guard !Task.isCancelled, let self, self.library?.hasUnsent == true else { return }
            await self.cycle(manual: false)
        }
    }

    // MARK: - Syncing

    private func cycle(manual: Bool) async {
        if running {
            if manual { againManually = true }
            return
        }
        guard saved.connected, let account = saved.cloud.account, let library, let engine, let connector else { return }
        running = true
        defer { running = false }
        status.syncing = true
        status.progress = nil
        do {
            if !seeded {
                library.seedSettings(SyncedSettings.seedValues())
                seeded = true
            }
            let remote = store ?? connector.store(account: account)
            store = remote
            let outcome = try await engine.sync(
                store: remote,
                start: saved.cloud,
                files: manual || !network.metered,
                progress: { [weak self] progress in self?.status.progress = progress },
                save: { [weak self] cloud in
                    guard let self else { return }
                    update(Saved(cloud: cloud, connected: saved.connected, lastSync: saved.lastSync))
                },
                arrived: { [weak self] incoming in self?.take(incoming, from: library) }
            )
            let now = HlcClock.systemMillis()
            update(Saved(cloud: outcome.state, connected: saved.connected, lastSync: now))
            var space = status.space
            if let reporter = remote as? SpaceReporter, let found = try? await reporter.space() { space = found }
            if saved.connected {
                status = Status(account: account, lastSync: now, waitingFiles: outcome.waitingFiles, space: space)
            }
        } catch let failure {
            fail(Self.problem(failure))
        }
        if againManually {
            againManually = false
            running = false
            await cycle(manual: true)
        }
    }

    /// What arrived: its settings are taken in, and whoever listens is told.
    func take(_ incoming: Incoming, from library: DeviceLibrary) {
        if !incoming.settings.isEmpty {
            SyncedSettings.apply(library.settingValues(incoming.settings.sorted()))
        }
        for listener in listeners.values { listener(incoming) }
    }

    private func fail(_ problem: Problem) {
        if problem == .signIn { store = nil }
        status.syncing = false
        status.progress = nil
        status.problem = problem
    }

    static func problem(_ failure: Error) -> Problem {
        switch failure {
        case is UnsupportedStoreError: return .update
        case RemoteError.auth: return .signIn
        case RemoteError.full: return .full
        case let failure as URLError where offlineCodes.contains(failure.code): return .offline
        default: return .failed
        }
    }

    private static let offlineCodes: Set<URLError.Code> = [
        .notConnectedToInternet, .networkConnectionLost, .cannotFindHost, .cannotConnectToHost,
        .dnsLookupFailed, .timedOut, .internationalRoamingOff, .dataNotAllowed, .callIsActive,
    ]

    // MARK: - What is kept on the device

    /// Kept beside the app's data and never in a backup: a device id must never reach another device.
    private struct Saved: Codable, Equatable {
        var cloud: CloudState
        var connected: Bool
        var lastSync: Int64?

        enum Key: String, CodingKey { case device, account, connected, wrote, noteAt, lastSync, read }

        init(cloud: CloudState, connected: Bool, lastSync: Int64?) {
            self.cloud = cloud
            self.connected = connected
            self.lastSync = lastSync
        }

        init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: Key.self)
            let device = try c.decode(String.self, forKey: .device)
            guard Ids.isValid(device) else { throw DecodingError.dataCorruptedError(forKey: .device, in: c, debugDescription: "not an id") }
            let read = (try? c.decode([String: Int64].self, forKey: .read)) ?? [:]
            cloud = CloudState(
                device: device,
                account: try? c.decode(String.self, forKey: .account),
                read: read.filter { Ids.isValid($0.key) },
                wrote: (try? c.decode(Int64.self, forKey: .wrote)) ?? 0,
                noteAt: (try? c.decode(Int64.self, forKey: .noteAt)) ?? 0
            )
            connected = (try? c.decode(Bool.self, forKey: .connected)) ?? false
            lastSync = try? c.decode(Int64.self, forKey: .lastSync)
        }

        func encode(to encoder: Encoder) throws {
            var c = encoder.container(keyedBy: Key.self)
            try c.encode(cloud.device, forKey: .device)
            try c.encodeIfPresent(cloud.account, forKey: .account)
            try c.encode(connected, forKey: .connected)
            try c.encode(cloud.wrote, forKey: .wrote)
            try c.encode(cloud.noteAt, forKey: .noteAt)
            try c.encodeIfPresent(lastSync, forKey: .lastSync)
            try c.encode(cloud.read, forKey: .read)
        }
    }

    private func update(_ next: Saved) {
        saved = next
        writeState(next)
    }

    private static var stateURL: URL {
        let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        return support.appendingPathComponent("Sync", isDirectory: true).appendingPathComponent("cloud-sync.json")
    }

    private func writeState(_ state: Saved) {
        guard !preview, let bytes = try? JSONEncoder().encode(state) else { return }
        var url = Self.stateURL
        try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        // Kept in memory if this fails, and written with the next change.
        guard (try? bytes.write(to: url, options: .atomic)) != nil else { return }
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? url.setResourceValues(values)
    }

    private static func readState() -> Saved? {
        guard let bytes = try? Data(contentsOf: stateURL) else { return nil }
        return try? JSONDecoder().decode(Saved.self, from: bytes)
    }

    private static var deviceInfo: DeviceInfo {
        let bundle = Bundle.main
        let version = bundle.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0"
        let build = Int(bundle.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "") ?? 1
        return DeviceInfo(name: UIDevice.current.name, platform: "ios", app: version, appCode: build)
    }

    /// How long the library must be still before what changed is sent.
    private static let settleSeconds = 4
    /// How often other devices' changes are looked for while the app is on screen.
    private static let pollSeconds = 60
    /// A sync this recent makes coming back to the app need no other.
    private static let freshMillis: Int64 = 20_000
}

/// Whether the connection now costs the person by the byte: a hotspot, a phone's own data, or Low Data Mode.
private final class NetworkWatch: @unchecked Sendable {
    private let monitor = NWPathMonitor()
    private let lock = NSLock()
    private var expensive = false

    var metered: Bool {
        lock.lock()
        defer { lock.unlock() }
        return expensive
    }

    func start() {
        monitor.pathUpdateHandler = { [weak self] path in
            guard let self else { return }
            lock.lock()
            expensive = path.isExpensive || path.isConstrained
            lock.unlock()
        }
        monitor.start(queue: DispatchQueue(label: "app.bansho.network"))
    }
}
