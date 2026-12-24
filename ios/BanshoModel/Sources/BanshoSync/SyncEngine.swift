import BanshoModel
import CryptoKit
import Foundation

/// Where this device stands with one store. Kept on the device, never copied
/// to another: a copy would make two devices write under one id. Android's `CloudState`.
///
/// - device: this device's id.
/// - account: which store `read` and `wrote` are about, as the person knows it; nil before the first connection.
/// - read: for each other device, the last of its sets of changes brought in.
/// - wrote: the last set of changes this device wrote.
/// - noteAt: when this device last wrote its note, in Unix milliseconds.
public struct CloudState: Equatable, Sendable {
    public var device: String
    public var account: String?
    public var read: [String: Int64]
    public var wrote: Int64
    public var noteAt: Int64

    public init(device: String, account: String? = nil, read: [String: Int64] = [:], wrote: Int64 = 0, noteAt: Int64 = 0) {
        self.device = device
        self.account = account
        self.read = read
        self.wrote = wrote
        self.noteAt = noteAt
    }
}

/// What the engine says about this device in its note.
///
/// - appCode: the app's version code, which decides whose snapshots it may trust.
public struct DeviceInfo: Sendable {
    public var name: String
    public var platform: String
    public var app: String
    public var appCode: Int

    public init(name: String, platform: String, app: String, appCode: Int) {
        self.name = name
        self.platform = platform
        self.app = app
        self.appCode = appCode
    }
}

/// What one sync did.
///
/// - received: records brought in from other devices.
/// - sent: records this device sent.
/// - waitingFiles: pictures and PDFs left to send or fetch, because files were not to be moved this time.
public struct SyncOutcome: Sendable {
    public var state: CloudState
    public var incoming: Incoming
    public var received: Int
    public var sent: Int
    public var waitingFiles: Int
}

/// Syncs the library with a ``RemoteStore``, as `docs/spec/sync-format.md`
/// describes: brings in every other device's sets of changes, fetches and
/// sends pictures and PDFs, sends what changed here, and keeps the store
/// compact. Every row is merged by its stamp, the newest winning, so any two
/// devices that have seen the same changes hold the same library. Android's
/// `SyncEngine`, step for step.
///
/// One sync at a time per library: the caller serialises them.
@MainActor
public final class SyncEngine {
    /// Most records in one set of changes.
    public static let batch = 1_000
    /// Most records in one part of a snapshot.
    public static let part = 2_000
    /// A snapshot is due once other devices have written more sets than this since the newest one...
    public static let snapshotAfterOthers = 200
    /// ...or this device has.
    public static let snapshotAfterOwn: Int64 = 50
    /// At most this many files are removed in one sync, so tidying never holds a sync up for long.
    static let tidyBudget = 200
    static let hourMillis: Int64 = 60 * 60 * 1000
    static let dayMillis: Int64 = 24 * hourMillis
    /// A device writes its note at least this often while it syncs, even with nothing new.
    static let noteEveryMillis: Int64 = 6 * hourMillis

    private let library: SyncLibrary
    private let info: DeviceInfo
    private let scratch: () -> URL
    private let wallClock: () -> Int64

    /// Manifests already read: a finished snapshot never changes.
    private var manifests: [String: SyncFormat.Manifest?] = [:]
    /// Whether the store was checked in this run of the app.
    private var checkedStore = false

    /// - scratch: where files being fetched wait until they are checked.
    public init(library: SyncLibrary, info: DeviceInfo, scratch: @escaping () -> URL, wallClock: @escaping () -> Int64 = HlcClock.systemMillis) {
        self.library = library
        self.info = info
        self.scratch = scratch
        self.wallClock = wallClock
    }

    /// Syncs once.
    ///
    /// - files: whether to move pictures and PDFs this time; records go either way.
    /// - save: called with the state as it moves, so a sync cut short keeps what it did.
    /// - arrived: called with what came from other devices once it is written: the rows before any file is
    ///   fetched, then each file as it comes, so nothing waits behind a large PDF. A sync that fails has
    ///   still said all it brought in, which the next one will not bring in again.
    public func sync(
        store: RemoteStore,
        start: CloudState,
        files: Bool = true,
        progress: (SyncProgress) -> Void = { _ in },
        save: (CloudState) -> Void = { _ in },
        arrived: (Incoming) -> Void = { _ in }
    ) async throws -> SyncOutcome {
        let me = start.device
        progress(SyncProgress(.looking))
        let view = StoreView(try await store.list())
        if !checkedStore {
            if view.names.contains(SyncLayout.store) {
                try SyncFormat.checkStore(try await store.read(SyncLayout.store))
            } else {
                try await store.write(SyncLayout.store, SyncFormat.encodeStore())
            }
            checkedStore = true
        }

        // ---- Bring in ------------------------------------------------------------------
        var state = start
        var read = start.read
        var incoming = Incoming()
        /// What came and has not been told.
        var news = Incoming()
        func take(_ more: Incoming) {
            incoming = incoming + more
            news = news + more
        }
        func tell() {
            if news.isEmpty { return }
            let told = news
            news = Incoming()
            arrived(told)
        }
        defer { tell() }
        var received = 0
        let newest = view.newestSnapshot
        var manifest: SyncFormat.Manifest?
        if let newest { manifest = try await self.manifest(store, newest) }
        var others = Set(view.logs.keys).union(manifest.map { Array($0.covers.keys) } ?? [])
        others.remove(me)
        let fresh = start.read.isEmpty && start.wrote == 0
        let behind = others.contains { device in
            let at = read[device] ?? 0
            let sequences = view.logs[device] ?? []
            return !sequences.contains(at + 1) && (manifest?.covers[device] ?? 0) > at
        }
        if let manifest, let newest, fresh || behind {
            var whole = true
            for (index, part) in manifest.parts.enumerated() {
                progress(SyncProgress(.bringingIn, done: index, total: manifest.parts.count))
                let bytes: Data
                do {
                    bytes = try await store.read(SyncLayout.partPath(newest, part))
                } catch RemoteError.missing {
                    whole = false
                    break
                }
                guard let changes = try decode(bytes) else { continue }
                take(library.apply(changes, device: me, fallback: manifest.device))
                received += changes.size
            }
            if whole {
                for (device, sequence) in manifest.covers where device != me {
                    read[device] = max(read[device] ?? 0, sequence)
                }
                state.read = read
                save(state)
            }
        }
        let toRead = others.reduce(0) { sum, device in
            let at = read[device] ?? 0
            return sum + (view.logs[device] ?? []).filter { $0 > at }.count
        }
        var readNow = 0
        for device in others.sorted() {
            guard let sequences = view.logs[device] else { continue }
            var at = read[device] ?? 0
            while sequences.contains(at + 1) {
                progress(SyncProgress(.bringingIn, done: readNow, total: toRead))
                let bytes: Data
                do {
                    bytes = try await store.read(SyncLayout.logPath(device, at + 1))
                } catch RemoteError.missing {
                    // Tidied away a moment ago: the newest snapshot holds it, next time.
                    break
                }
                if let changes = try decode(bytes) {
                    take(library.apply(changes, device: me, fallback: device))
                    received += changes.size
                }
                at += 1
                readNow += 1
                read[device] = at
                state.read = read
                save(state)
            }
        }

        // ---- Pictures and PDFs -----------------------------------------------------------
        take(library.spreadFiles())
        tell()
        let live = library.liveFiles().sorted()
        let lacking = live.filter { !library.hasFile($0) && view.blobs.contains($0) }
        let unsentFiles = live.filter { !view.blobs.contains($0) && library.hasFile($0) }
        var waiting = 0
        if files {
            for (index, hash) in lacking.enumerated() {
                progress(SyncProgress(.fetchingFiles, done: index, total: lacking.count))
                take(try await fetch(store, hash))
                tell()
            }
            for (index, hash) in unsentFiles.enumerated() {
                progress(SyncProgress(.sendingFiles, done: index, total: unsentFiles.count))
                guard let url = library.fileURL(hash) else { continue }
                try await store.upload(SyncLayout.blobPath(hash), from: url)
            }
        } else {
            waiting = lacking.count + unsentFiles.count
        }

        // ---- Send ----------------------------------------------------------------------
        var sequence = max(start.wrote, view.logs[me]?.max() ?? 0)
        var sent = 0
        let unsentSettings = library.unsentSettings()
        let unsentFolders = library.unsentFolders()
        let unsentNotebooks = library.unsentNotebooks()
        let unsentPages = library.unsentPages()
        let elementPages = library.pagesWithUnsentElements()
        let total = unsentSettings.count + unsentFolders.count + unsentNotebooks.count + unsentPages.count + elementPages.count
        var out = Outgoing()

        func flush() async throws {
            guard out.size > 0 else { return }
            progress(SyncProgress(.sending, done: sent, total: total))
            sequence += 1
            let changes = out.changes(author: info.name, device: me)
            try await store.write(SyncLayout.logPath(me, sequence), SyncFormat.encodeChanges(changes))
            library.markSent(changes, device: me)
            sent += out.size
            out = Outgoing()
            state.wrote = sequence
            save(state)
        }

        func mine(_ origin: String) -> String { origin.isEmpty ? me : origin }

        for var record in unsentSettings {
            record.origin = mine(record.origin)
            out.settings.append(record)
            if out.size >= Self.batch { try await flush() }
        }
        for var record in unsentFolders {
            record.origin = mine(record.origin)
            out.folders.append(record)
            if out.size >= Self.batch { try await flush() }
        }
        for var record in unsentNotebooks {
            record.origin = mine(record.origin)
            out.notebooks.append(record)
            if out.size >= Self.batch { try await flush() }
        }
        for var record in unsentPages {
            record.origin = mine(record.origin)
            out.pages.append(record)
            if out.size >= Self.batch { try await flush() }
        }
        for pageId in elementPages {
            for var record in library.unsentElements(onPage: pageId) {
                record.origin = mine(record.origin)
                out.elements.append(record)
                if out.size >= Self.batch { try await flush() }
            }
        }
        try await flush()
        library.finishResending()

        // ---- This device's note ----------------------------------------------------------
        let now = wallClock()
        if sent > 0 || received > 0 || now - start.noteAt > Self.noteEveryMillis {
            let note = SyncFormat.DeviceNote(id: me, name: info.name, platform: info.platform, app: info.app, seen: now, wrote: sequence, read: read)
            try await store.write(SyncLayout.devicePath(me), SyncFormat.encodeDevice(note))
            state.noteAt = now
            save(state)
        }

        // ---- Keep the store compact --------------------------------------------------------
        progress(SyncProgress(.tidying))
        let sinceOthers = others.reduce(0) { sum, device in
            let covered = manifest?.covers[device] ?? 0
            return sum + (view.logs[device] ?? []).filter { $0 > covered }.count
        }
        let sinceOwn = sequence - (manifest?.covers[me] ?? 0)
        let newestAge = manifest.map { now - HlcClock.millisOf($0.stamp) } ?? Int64.max
        if (sinceOthers > Self.snapshotAfterOthers || sinceOwn > Self.snapshotAfterOwn) && newestAge > Self.hourMillis {
            var covers = read
            covers[me] = sequence
            try await snapshot(store, me, covers)
        }
        try await tidy(store, view, me, now)

        return SyncOutcome(state: state, incoming: incoming, received: received, sent: sent, waitingFiles: waiting)
    }

    // MARK: - Reading

    /// The files of a store, sorted out by what they are.
    private struct StoreView {
        var names: Set<String> = []
        var logs: [String: Set<Int64>] = [:]
        var snapshots: [String: Set<String>] = [:]
        var blobs: Set<String> = []

        init(_ listing: [RemoteFile]) {
            names = Set(listing.map(\.name))
            for name in names {
                if let log = SyncLayout.parseLog(name) {
                    logs[log.device, default: []].insert(log.sequence)
                } else if let part = SyncLayout.parseSnapshot(name) {
                    snapshots[part.snapshot, default: []].insert(part.file)
                } else if let hash = SyncLayout.parseBlob(name) {
                    blobs.insert(hash)
                }
            }
        }

        /// Snapshots whose manifest is written, oldest first.
        var finished: [String] { snapshots.filter { $0.value.contains(SyncLayout.manifest) }.keys.sorted() }

        var newestSnapshot: String? { finished.last }
    }

    private func manifest(_ store: RemoteStore, _ snapshot: String) async throws -> SyncFormat.Manifest? {
        if let known = manifests[snapshot] { return known }
        let found: SyncFormat.Manifest?
        do {
            found = try SyncFormat.decodeManifest(try await store.read(SyncLayout.manifestPath(snapshot)))
        } catch RemoteError.missing {
            return nil
        } catch FolderFormatError.newerVersion {
            throw UnsupportedStoreError("a snapshot was written by a newer Bansho")
        } catch is FolderFormatError {
            found = nil
        }
        manifests[snapshot] = .some(found)
        return found
    }

    /// A set of changes, or nil when it is damaged and must be passed over.
    private func decode(_ bytes: Data) throws -> FolderFormat.Changes? {
        do {
            return try SyncFormat.decodeChanges(bytes)
        } catch FolderFormatError.newerVersion {
            throw UnsupportedStoreError("a set of changes was written by a newer Bansho")
        } catch is FolderFormatError {
            return nil
        }
    }

    // MARK: - Files

    /// Fetches one stored file, keeping it only if its bytes have the hash it is named by.
    private func fetch(_ store: RemoteStore, _ hash: String) async throws -> Incoming {
        let dir = scratch()
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let temp = dir.appendingPathComponent("fetch-\(UUID().uuidString).part")
        defer { try? FileManager.default.removeItem(at: temp) }
        do {
            try await store.download(SyncLayout.blobPath(hash), to: temp)
        } catch RemoteError.missing {
            return Incoming()
        }
        guard try Self.sha256(temp) == hash else { return Incoming() }
        return library.keepFile(hash, from: temp)
    }

    static func sha256(_ url: URL) throws -> String {
        let handle = try FileHandle(forReadingFrom: url)
        defer { try? handle.close() }
        var digest = SHA256()
        while let chunk = try handle.read(upToCount: 64 * 1024), !chunk.isEmpty {
            digest.update(data: chunk)
        }
        return digest.finalize().map { String(format: "%02x", $0) }.joined()
    }

    // MARK: - Compaction

    /// Writes every row this device holds, deletions included, as a snapshot: parts first, manifest last.
    private func snapshot(_ store: RemoteStore, _ me: String, _ covers: [String: Int64]) async throws {
        let stamp = library.nextStamp()
        let name = SyncLayout.snapshotName(stamp, me)
        var parts: [String] = []
        var out = Outgoing()

        func flush() async throws {
            guard out.size > 0 else { return }
            let part = SyncLayout.partName(parts.count)
            try await store.write(SyncLayout.partPath(name, part), SyncFormat.encodeChanges(out.changes(author: info.name, device: me)))
            parts.append(part)
            out = Outgoing()
        }

        func mine(_ origin: String) -> String { origin.isEmpty ? me : origin }

        for var record in library.allSettings() {
            record.origin = mine(record.origin)
            out.settings.append(record)
            if out.size >= Self.part { try await flush() }
        }
        for var record in library.allFolders() {
            record.origin = mine(record.origin)
            out.folders.append(record)
            if out.size >= Self.part { try await flush() }
        }
        for var record in library.allNotebooks() {
            record.origin = mine(record.origin)
            out.notebooks.append(record)
            if out.size >= Self.part { try await flush() }
        }
        for var record in library.allPages() {
            record.origin = mine(record.origin)
            out.pages.append(record)
            if out.size >= Self.part { try await flush() }
        }
        for pageId in library.allElementPages() {
            for var record in library.allElements(onPage: pageId) {
                record.origin = mine(record.origin)
                out.elements.append(record)
                if out.size >= Self.part { try await flush() }
            }
        }
        try await flush()
        let manifest = SyncFormat.Manifest(device: me, stamp: stamp, app: info.appCode, covers: covers, parts: parts)
        try await store.write(SyncLayout.manifestPath(name), SyncFormat.encodeManifest(manifest))
        manifests[name] = .some(manifest)
    }

    /// Removes this device's own files that the newest snapshot has made
    /// unneeded, once it has been there a day: its sets of changes the snapshot
    /// holds, and its older or unfinished snapshots.
    private func tidy(_ store: RemoteStore, _ view: StoreView, _ me: String, _ now: Int64) async throws {
        var budget = Self.tidyBudget
        let newest = view.newestSnapshot
        var manifest: SyncFormat.Manifest?
        if let newest { manifest = try await self.manifest(store, newest) }
        let settled = manifest.map { now - HlcClock.millisOf($0.stamp) > Self.dayMillis } ?? false
        if settled, let manifest, manifest.app >= info.appCode {
            let covered = manifest.covers[me] ?? 0
            for sequence in (view.logs[me] ?? []).sorted() {
                if sequence > covered || budget <= 0 { break }
                try await store.delete(SyncLayout.logPath(me, sequence))
                budget -= 1
            }
        }
        for snapshot in view.snapshots.keys.sorted() {
            if budget <= 0 { break }
            guard let files = view.snapshots[snapshot],
                  let parsed = SyncLayout.parseSnapshot(SyncLayout.manifestPath(snapshot)) else { continue }
            if parsed.device != me || snapshot == newest { continue }
            let finished = files.contains(SyncLayout.manifest)
            let old = now - HlcClock.millisOf(parsed.stamp) > Self.dayMillis
            if (finished && settled) || (!finished && old) {
                // The manifest goes first, so nobody starts reading a snapshot that is half gone.
                if finished { try await store.delete(SyncLayout.manifestPath(snapshot)) }
                for file in files.sorted() where file != SyncLayout.manifest {
                    try await store.delete(SyncLayout.partPath(snapshot, file))
                }
                budget -= files.count
            }
        }
    }

    /// Records gathered for one set of changes.
    private struct Outgoing {
        var settings: [SettingRecord] = []
        var folders: [FolderRecord] = []
        var notebooks: [NotebookRecord] = []
        var pages: [PageRecord] = []
        var elements: [ElementRecord] = []

        var size: Int { settings.count + folders.count + notebooks.count + pages.count + elements.count }

        func changes(author: String, device: String) -> FolderFormat.Changes {
            FolderFormat.Changes(author: author, folders: folders, notebooks: notebooks, pages: pages, elements: elements, settings: settings, device: device)
        }
    }
}
