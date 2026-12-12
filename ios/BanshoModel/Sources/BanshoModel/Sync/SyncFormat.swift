import Foundation

/// A sync store this version of Bansho must not write to: encrypted, say, or
/// from a newer version. Android's `UnsupportedStoreException`.
public struct UnsupportedStoreError: Error, Equatable, Sendable {
    public var message: String

    public init(_ message: String) {
        self.message = message
    }
}

/// Where each file of a sync store lives. Android's `SyncLayout`; see
/// `docs/spec/sync-format.md`.
///
/// The store is a flat set of names; `/` only groups them.
public enum SyncLayout {
    public static let store = "store.json"
    public static let manifest = "manifest.json"
    private static let devices = "devices/"
    private static let log = "log/"
    private static let snapshot = "snapshot/"
    private static let blobs = "blobs/"
    private static let logSuffix = ".json.gz"
    private static let deviceLength = 36

    public static func devicePath(_ device: String) -> String { "\(devices)\(device).json" }

    public static func logPath(_ device: String, _ sequence: Int64) -> String {
        "\(log)\(device)/\(padded(sequence, 12))\(logSuffix)"
    }

    public static func blobPath(_ hash: String) -> String { "\(blobs)\(hash)" }

    /// A snapshot's directory name: its stamp, so snapshots sort in the order they were taken, and its writer.
    public static func snapshotName(_ stamp: Int64, _ device: String) -> String { "\(padded(stamp, 20))-\(device)" }

    public static func manifestPath(_ snapshot: String) -> String { "\(Self.snapshot)\(snapshot)/\(manifest)" }

    public static func partPath(_ snapshot: String, _ part: String) -> String { "\(Self.snapshot)\(snapshot)/\(part)" }

    public static func partName(_ index: Int) -> String { "\(padded(Int64(index + 1), 4))\(logSuffix)" }

    /// One set of changes in a device's log.
    public struct LogName: Equatable, Hashable, Sendable {
        public var device: String
        public var sequence: Int64
    }

    /// A file in a snapshot's directory.
    public struct SnapshotFile: Equatable, Sendable {
        public var snapshot: String
        public var stamp: Int64
        public var device: String
        public var file: String
    }

    /// Which device's log, and which set in it, `name` is; nil for any other name.
    public static func parseLog(_ name: String) -> LogName? {
        guard name.hasPrefix(log), name.hasSuffix(logSuffix), name.utf8.count >= log.utf8.count + logSuffix.utf8.count else { return nil }
        let rest = String(name.dropFirst(log.count).dropLast(logSuffix.count))
        guard let slash = rest.firstIndex(of: "/"), rest.distance(from: rest.startIndex, to: slash) == deviceLength else { return nil }
        let device = String(rest[..<slash])
        guard Ids.isValid(device) else { return nil }
        let digits = rest[rest.index(after: slash)...]
        guard digits.count == 12, digits.allSatisfy(isDigit), let sequence = Int64(digits), sequence > 0 else { return nil }
        return LogName(device: device, sequence: sequence)
    }

    public static func parseSnapshot(_ name: String) -> SnapshotFile? {
        guard name.hasPrefix(snapshot) else { return nil }
        let rest = name.dropFirst(snapshot.count)
        guard let slash = rest.firstIndex(of: "/") else { return nil }
        let directory = String(rest[..<slash])
        let file = String(rest[rest.index(after: slash)...])
        guard !file.isEmpty, !file.contains("/") else { return nil }
        guard let dash = directory.firstIndex(of: "-"), directory.distance(from: directory.startIndex, to: dash) == 20 else { return nil }
        let digits = directory[..<dash]
        guard digits.allSatisfy(isDigit), let stamp = Int64(digits) else { return nil }
        let device = String(directory[directory.index(after: dash)...])
        guard Ids.isValid(device) else { return nil }
        return SnapshotFile(snapshot: directory, stamp: stamp, device: device, file: file)
    }

    /// The hash a stored file is kept under, or nil when `name` is not one.
    public static func parseBlob(_ name: String) -> String? {
        guard name.hasPrefix(blobs) else { return nil }
        let hash = String(name.dropFirst(blobs.count))
        guard hash.utf8.count == 64, hash.utf8.allSatisfy({ (0x30...0x39).contains($0) || (0x61...0x66).contains($0) }) else { return nil }
        return hash
    }

    /// The device a note is about, or nil when `name` is not a device's note.
    public static func parseDevice(_ name: String) -> String? {
        guard name.hasPrefix(devices), name.hasSuffix(".json"), name.count > devices.count + 5 else { return nil }
        let device = String(name.dropFirst(devices.count).dropLast(".json".count))
        return Ids.isValid(device) ? device : nil
    }

    private static func isDigit(_ character: Character) -> Bool { character >= "0" && character <= "9" }

    private static func padded(_ value: Int64, _ width: Int) -> String {
        let text = String(value)
        return text.count >= width ? text : String(repeating: "0", count: width - text.count) + text
    }
}

/// The files of a sync store other than its stored pictures and PDFs. Sets of
/// changes are ``FolderFormat/Changes``, compressed. Android's `SyncFormat`;
/// see `docs/spec/sync-format.md`.
public enum SyncFormat {
    public static let kindStore = "store"
    public static let kindDevice = "device"
    public static let kindSnapshot = "snapshot"

    /// No encryption: the only kind this version reads and writes.
    public static let encryptionNone = "none"

    /// Largest a compressed file may grow when opened, so a damaged or hostile one cannot fill the memory.
    public static let maxUnpackedBytes = 256 * 1024 * 1024

    private static let maxName = 200

    /// What one device says about itself.
    ///
    /// - seen: when it last synced, in Unix milliseconds.
    /// - wrote: the last set of changes it wrote.
    /// - read: for each other device, the last set of changes it has brought in.
    public struct DeviceNote: Equatable, Sendable {
        public var id: String
        public var name: String
        public var platform: String
        public var app: String
        public var seen: Int64
        public var wrote: Int64
        public var read: [String: Int64]

        public init(id: String, name: String, platform: String, app: String, seen: Int64, wrote: Int64, read: [String: Int64]) {
            self.id = id
            self.name = name
            self.platform = platform
            self.app = app
            self.seen = seen
            self.wrote = wrote
            self.read = read
        }
    }

    /// A finished snapshot.
    ///
    /// - app: the version code of the app that wrote it.
    /// - covers: for each device, the set of changes up to which the snapshot holds its changes.
    /// - parts: the names of its part files, in its directory.
    public struct Manifest: Equatable, Sendable {
        public var device: String
        public var stamp: Int64
        public var app: Int
        public var covers: [String: Int64]
        public var parts: [String]

        public init(device: String, stamp: Int64, app: Int, covers: [String: Int64], parts: [String]) {
            self.device = device
            self.stamp = stamp
            self.app = app
            self.covers = covers
            self.parts = parts
        }
    }

    public static func encodeStore() -> Data {
        FolderFormat.document(kindStore) { root in
            root["encryption"] = .string(encryptionNone)
        }
    }

    /// Throws ``UnsupportedStoreError`` when the store is one this version must leave alone.
    public static func checkStore(_ bytes: Data) throws {
        let root: JsonObject
        do {
            root = try FolderFormat.open(bytes, kindStore)
        } catch let FolderFormatError.malformed(message) {
            throw UnsupportedStoreError(message)
        } catch FolderFormatError.newerVersion {
            // Android reads a newer store as unreadable too: either way it must be left alone.
            throw UnsupportedStoreError("the store was written by a newer Bansho")
        }
        let encryption = root["encryption"].flatMap { $0.isPrimitive ? $0.content : nil } ?? encryptionNone
        if encryption != encryptionNone { throw UnsupportedStoreError("the store is encrypted (\(encryption))") }
    }

    public static func encodeDevice(_ note: DeviceNote) -> Data {
        FolderFormat.document(kindDevice) { root in
            root["id"] = .string(note.id)
            root["name"] = .string(note.name)
            root["platform"] = .string(note.platform)
            root["app"] = .string(note.app)
            root["seen"] = .number(note.seen)
            root["wrote"] = .number(note.wrote)
            root["read"] = sequencesJson(note.read)
        }
    }

    public static func decodeDevice(_ bytes: Data) throws -> DeviceNote {
        let root = try FolderFormat.open(bytes, kindDevice)
        guard let id = root.string("id"), Ids.isValid(id) else { throw FolderFormatError.malformed("no device id") }
        return DeviceNote(
            id: id,
            name: (root.string("name") ?? "").kTake(maxName),
            platform: (root.string("platform") ?? "").kTake(maxName),
            app: (root.string("app") ?? "").kTake(maxName),
            seen: root.long("seen") ?? 0,
            wrote: root.long("wrote") ?? 0,
            read: sequences(root, "read")
        )
    }

    public static func encodeManifest(_ manifest: Manifest) -> Data {
        FolderFormat.document(kindSnapshot) { root in
            root["device"] = .string(manifest.device)
            root["stamp"] = .string(String(manifest.stamp))
            root["app"] = .number(manifest.app)
            root["covers"] = sequencesJson(manifest.covers)
            root["parts"] = .array(manifest.parts.map(JsonValue.string))
        }
    }

    public static func decodeManifest(_ bytes: Data) throws -> Manifest {
        let root = try FolderFormat.open(bytes, kindSnapshot)
        let parts = root.array("parts").compactMap { value -> String? in
            if case let .string(text) = value { return text }
            return nil
        }
        if parts.contains(where: { $0.isEmpty || $0.contains("/") }) { throw FolderFormatError.malformed("a part name is not a file name") }
        guard let device = root.string("device"), Ids.isValid(device) else { throw FolderFormatError.malformed("no device") }
        guard let stamp = root["stamp"].flatMap({ $0.isPrimitive ? $0.content : nil }).flatMap(kToLongOrNull) else {
            throw FolderFormatError.malformed("no stamp")
        }
        return Manifest(device: device, stamp: stamp, app: root.int("app") ?? 0, covers: sequences(root, "covers"), parts: parts)
    }

    /// A set of changes as a sync store keeps it: compact JSON, compressed.
    public static func encodeChanges(_ changes: FolderFormat.Changes) throws -> Data {
        try Gzip.compress(FolderFormat.encodeChanges(changes, compact: true))
    }

    public static func decodeChanges(_ bytes: Data) throws -> FolderFormat.Changes {
        try FolderFormat.decodeChanges(gunzip(bytes))
    }

    public static func gzip(_ bytes: Data) throws -> Data { try Gzip.compress(bytes) }

    /// Opens compressed bytes, refusing anything that would open larger than ``maxUnpackedBytes``.
    public static func gunzip(_ bytes: Data) throws -> Data {
        do {
            return try Gzip.decompress(bytes, limit: maxUnpackedBytes)
        } catch let error as Gzip.Failure {
            throw FolderFormatError.malformed(error.message)
        }
    }

    /// A map of device id to sequence, in id order so the file reads the same each time.
    private static func sequencesJson(_ map: [String: Int64]) -> JsonValue {
        var object = JsonObject()
        for key in map.keys.sorted(by: { $0.utf8.lexicographicallyPrecedes($1.utf8) }) {
            object[key] = .number(map[key] ?? 0)
        }
        return .object(object)
    }

    /// A map of device id to sequence, skipping anything that is not one.
    private static func sequences(_ root: JsonObject, _ key: String) -> [String: Int64] {
        guard let object = root.object(key) else { return [:] }
        var out: [String: Int64] = [:]
        for (device, value) in object.entries {
            guard Ids.isValid(device), value.isPrimitive, let sequence = value.longValue, sequence >= 0 else { continue }
            out[device] = sequence
        }
        return out
    }
}
