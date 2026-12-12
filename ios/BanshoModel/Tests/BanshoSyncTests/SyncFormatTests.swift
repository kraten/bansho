import Foundation
import Testing
@testable import BanshoModel

/// The files of a sync store, read and written as Android's SyncFormat does.
@Suite("The files of a sync store")
struct SyncFormatTests {
    private let device = "01890000-0000-7000-8000-00000000000a"

    @Test("what is compressed opens again")
    func gzipRoundTrip() throws {
        for size in [0, 1, 100, 70_000, 300_000] {
            let bytes = Data((0..<size).map { UInt8(truncatingIfNeeded: $0 &* 31 &+ $0 / 7) })
            #expect(try SyncFormat.gunzip(SyncFormat.gzip(bytes)) == bytes)
        }
    }

    @Test("a file compressed elsewhere opens, a name in its header and two members too")
    func gzipFromElsewhere() throws {
        // Python's gzip module, which writes the same format as Java's GZIPOutputStream.
        let one = try #require(Data(base64Encoded: "H4sIAAAAAAAA/+3LMQ6AIBBE0d5jTE1jy21WRSGG3QTQmBDvLucwU86fvI7dSpYGj0W0RoPDmXQbe42iR6gj3KHUZAo/O8jVopVxP3inTk1NTU1NTU1NTU39E/0BuqihDxwMAAA="))
        let line = Data(#"{"format":"bansho","kind":"changes","version":1,"author":"x"}"#.utf8) + Data([0x0A])
        #expect(try SyncFormat.gunzip(one) == Data(Array(repeating: [UInt8](line), count: 50).joined()))
        let two = try #require(Data(base64Encoded: "H4sICAAAAAAA/25hbWVkLmpzb24Ay0jNyclXAAD2+YHtBgAAAB+LCAAAAAAAAP8rzy/KSQEAQxF3OgUAAAA="))
        #expect(try SyncFormat.gunzip(two) == Data("hello world".utf8))
    }

    @Test("damaged or oversized files are refused")
    func gzipRefusals() throws {
        var damaged = try SyncFormat.gzip(Data("hello hello hello".utf8))
        damaged[damaged.count - 6] ^= 0xFF
        #expect(throws: FolderFormatError.self) { try SyncFormat.gunzip(damaged) }
        #expect(throws: FolderFormatError.self) { try SyncFormat.gunzip(Data("not gzip".utf8)) }
        let truncated = try SyncFormat.gzip(Data(repeating: 7, count: 5_000)).prefix(12)
        #expect(throws: FolderFormatError.self) { try SyncFormat.gunzip(Data(truncated)) }
        #expect(throws: (any Error).self) { try Gzip.decompress(try Gzip.compress(Data(repeating: 1, count: 10_000)), limit: 9_999) }
    }

    @Test("names are laid out and read back as Android lays them out")
    func layout() {
        #expect(SyncLayout.logPath(device, 7) == "log/\(device)/000000000007.json.gz")
        #expect(SyncLayout.parseLog("log/\(device)/000000000007.json.gz") == SyncLayout.LogName(device: device, sequence: 7))
        #expect(SyncLayout.parseLog("log/\(device)/000000000000.json.gz") == nil)
        #expect(SyncLayout.parseLog("log/\(device)/7.json.gz") == nil)
        #expect(SyncLayout.parseLog("log/not-a-device/000000000007.json.gz") == nil)
        let name = SyncLayout.snapshotName(12_345, device)
        #expect(name == "00000000000000012345-\(device)")
        #expect(SyncLayout.parseSnapshot(SyncLayout.partPath(name, SyncLayout.partName(0)))
            == SyncLayout.SnapshotFile(snapshot: name, stamp: 12_345, device: device, file: "0001.json.gz"))
        #expect(SyncLayout.parseSnapshot("snapshot/99999999999999999999-\(device)/manifest.json") == nil)
        let hash = String(repeating: "ab", count: 32)
        #expect(SyncLayout.parseBlob(SyncLayout.blobPath(hash)) == hash)
        #expect(SyncLayout.parseBlob("blobs/" + hash.uppercased()) == nil)
        #expect(SyncLayout.parseDevice(SyncLayout.devicePath(device)) == device)
        #expect(SyncLayout.parseDevice("devices/x.json") == nil)
    }

    @Test("a device's note and a manifest read back")
    func notesAndManifests() throws {
        let other = "01890000-0000-7000-8000-00000000000b"
        let note = SyncFormat.DeviceNote(id: device, name: "iPad", platform: "ios", app: "0.1.0", seen: 1_765_000_000_000, wrote: 12, read: [other: 3])
        #expect(try SyncFormat.decodeDevice(SyncFormat.encodeDevice(note)) == note)
        let manifest = SyncFormat.Manifest(device: device, stamp: 1_234_567_890_123_456, app: 4, covers: [device: 9, other: 2], parts: ["0001.json.gz"])
        #expect(try SyncFormat.decodeManifest(SyncFormat.encodeManifest(manifest)) == manifest)
        let text = String(decoding: SyncFormat.encodeManifest(manifest), as: UTF8.self)
        #expect(text.contains(#""stamp": "1234567890123456""#))
    }

    @Test("a store that is encrypted, or from a newer Bansho, is refused")
    func stores() throws {
        try SyncFormat.checkStore(SyncFormat.encodeStore())
        #expect(throws: UnsupportedStoreError.self) {
            try SyncFormat.checkStore(Data(#"{ "format": "bansho", "kind": "store", "version": 1, "encryption": "age" }"#.utf8))
        }
        #expect(throws: UnsupportedStoreError.self) {
            try SyncFormat.checkStore(Data(#"{ "format": "bansho", "kind": "store", "version": 2 }"#.utf8))
        }
    }
}
