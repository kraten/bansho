import Foundation
import Testing
@testable import BanshoModel
@testable import BanshoSync

/// Android's SyncEngineTest, on iOS: simulated devices, each with its own
/// library, files and clock, syncing through one store kept in memory.
/// Whatever they do, and in whatever order they sync, once each has synced
/// after the last change they must hold the same library.
@MainActor
@Suite("Sync between devices", .serialized)
final class SyncEngineTests {
    let store = MemoryStore()
    var devices: [SyncDevice] = []

    deinit {
        let devices = devices
        Task { @MainActor in devices.forEach { $0.remove() } }
    }

    func device(_ name: String, now: Int64 = syncStart, id: String = Ids.next()) -> SyncDevice {
        let device = SyncDevice(name, now: now, id: id)
        devices.append(device)
        return device
    }

    /// Syncs every device in turn, twice, so each has seen everything every other one sent.
    func settle() async throws {
        for _ in 0..<2 {
            for device in devices { try await device.sync(store) }
        }
    }

    func expectSameEverywhere(sourceLocation: SourceLocation = #_sourceLocation) throws {
        let first = try devices[0].canonical()
        for device in devices.dropFirst() {
            #expect(try device.canonical() == first, "\(device.name) differs from \(devices[0].name)", sourceLocation: sourceLocation)
        }
    }

    @Test("a second device receives the whole library")
    func aSecondDeviceReceivesTheWholeLibrary() async throws {
        let tablet = device("Tablet")
        let phone = device("Phone")
        let folder = tablet.createFolder("Semester 2")
        let notebook = tablet.createNotebook("Biology", folder: folder.id, cover: 2)
        let page = try #require(tablet.pages(notebook.id).first)
        tablet.applyEdit(notebook.id, saved: [stroke(page.id, z: 1), text(page.id, "Cells")])

        let sent = try await tablet.sync(store)
        let received = try await phone.sync(store)

        #expect(sent.sent == 5)
        #expect(received.received == 5)
        #expect(received.incoming.notebooks.contains(notebook.id))
        #expect(phone.library.notebook(notebook.id)?.title == "Biology")
        #expect(phone.elements(page.id).compactMap { if case let .text(t) = $0 { t.text } else { nil } } == ["Cells"])
        try expectSameEverywhere()
        // Nothing changed since: a second sync sends nothing.
        let again = try await tablet.sync(store)
        #expect(again.sent == 0)
    }

    @Test("edits made offline on two devices converge")
    func editsMadeOfflineOnTwoDevicesConverge() async throws {
        let tablet = device("Tablet")
        let phone = device("Phone")
        let notebook = tablet.createNotebook("Biology")
        let page = try #require(tablet.pages(notebook.id).first)
        let shared = stroke(page.id, z: 1)
        let other = stroke(page.id, z: 2)
        tablet.applyEdit(notebook.id, saved: [shared, other])
        try await tablet.sync(store)
        try await phone.sync(store)

        // Both go offline. The tablet renames, writes, and erases one stroke; the phone, a
        // little later by its clock, renames too, moves the stroke the tablet erased, and
        // adds a page.
        tablet.now += 1_000
        tablet.renameNotebook(notebook.id, "Biology 101")
        tablet.applyEdit(notebook.id, removed: [shared.id], saved: [text(page.id, "Tablet")])
        phone.now += 2_000
        phone.renameNotebook(notebook.id, "Cell biology")
        let held = try #require(phone.elements(page.id).first { $0.id == shared.id })
        phone.applyEdit(notebook.id, saved: [held.moved(30, 40)])
        var extra = try #require(phone.pages(notebook.id).first)
        extra.id = Ids.next()
        extra.orderKey = "b"
        phone.savePage(extra)
        // And the tablet erases the other stroke last of all.
        tablet.now += 5_000
        tablet.applyEdit(notebook.id, removed: [other.id])

        try await tablet.sync(store)
        try await phone.sync(store)
        try await tablet.sync(store)

        try expectSameEverywhere()
        // The newer of each pair of changes won, on both.
        for device in devices {
            #expect(device.library.notebook(notebook.id)?.title == "Cell biology")
            let ids = device.elements(page.id).map(\.id)
            #expect(ids.contains(shared.id))
            #expect(!ids.contains(other.id))
            #expect(device.pages(notebook.id).map(\.id).contains(extra.id))
        }
    }

    @Test("changes made in the same millisecond settle the same way everywhere")
    func changesMadeInTheSameMillisecondSettleTheSameWayEverywhere() async throws {
        let a = device("A", id: "01890000-0000-7000-8000-00000000000a")
        let b = device("B", id: "01890000-0000-7000-8000-00000000000b")
        let notebook = a.createNotebook("Shared")
        try await a.sync(store)
        try await b.sync(store)

        // Both clocks read the same and have seen the same stamps: they mint the same stamp.
        let at = syncStart + 10_000
        a.now = at
        b.now = at
        a.renameNotebook(notebook.id, "From A")
        b.renameNotebook(notebook.id, "From B")
        #expect(a.library.notebooks[notebook.id]?.stamp == b.library.notebooks[notebook.id]?.stamp)

        try await a.sync(store)
        try await b.sync(store)
        try await a.sync(store)

        try expectSameEverywhere()
        // The larger device id wins the tie.
        #expect(a.library.notebook(notebook.id)?.title == "From B")
    }

    @Test("a deletion that arrives first still wins")
    func aDeletionThatArrivesFirstStillWins() async throws {
        // Logs are read in the order of their devices' ids: "c..." is read before "d...".
        let writer = device("Writer", id: "01890000-0000-7000-8000-0000000000d0")
        let eraser = device("Eraser", id: "01890000-0000-7000-8000-0000000000c0")
        let reader = device("Reader", id: "01890000-0000-7000-8000-0000000000e0")
        let notebook = writer.createNotebook("Notes")
        let page = try #require(writer.pages(notebook.id).first)
        let line = stroke(page.id, z: 1)
        writer.applyEdit(notebook.id, saved: [line])
        try await writer.sync(store)
        try await eraser.sync(store)
        eraser.now += 1_000
        eraser.applyEdit(notebook.id, removed: [line.id])
        try await eraser.sync(store)

        // The reader brings in the eraser's log first: the deletion of a stroke it has never
        // seen. The stroke itself, older, arrives after and must stay deleted.
        try await reader.sync(store)

        #expect(reader.elements(page.id).isEmpty)
        try await settle()
        try expectSameEverywhere()
    }

    @Test("a change made while sending goes with the next sync")
    func aChangeMadeWhileSendingGoesWithTheNextSync() async throws {
        let tablet = device("Tablet")
        let phone = device("Phone")
        let notebook = tablet.createNotebook("Biology")
        try await tablet.sync(store)
        try await phone.sync(store)

        tablet.now += 1_000
        tablet.renameNotebook(notebook.id, "First")
        let renamed = Flag()
        store.onWrite = { name in
            // The person renames again while the first name is on its way.
            guard !renamed.value, SyncLayout.parseLog(name) != nil else { return }
            renamed.value = true
            await MainActor.run {
                tablet.now += 1_000
                tablet.renameNotebook(notebook.id, "Second")
            }
        }
        try await tablet.sync(store)
        store.onWrite = nil
        #expect(tablet.library.unsentNotebooks().count == 1)

        try await settle()
        #expect(phone.library.notebook(notebook.id)?.title == "Second")
        try expectSameEverywhere()
    }

    @Test("pictures travel with their notebook, and wait for Wi-Fi when asked")
    func picturesTravelWithTheirNotebookAndWaitForWifiWhenAsked() async throws {
        let tablet = device("Tablet")
        let phone = device("Phone")
        let notebook = tablet.createNotebook("Biology")
        let page = try #require(tablet.pages(notebook.id).first)
        let bytes = Data([0x89, 0x50, 0x4E, 0x47, 1, 2, 3])
        let hash = try #require(tablet.library.storeFile(bytes, mime: "image/png", in: notebook.id))
        tablet.applyEdit(notebook.id, saved: [.image(ImageElement(id: Ids.next(), pageId: page.id, z: 9, blob: hash, width: 40, height: 30))])

        // On a metered connection the picture waits; the notebook does not.
        let metered = try await tablet.sync(store, files: false)
        #expect(metered.waitingFiles == 1)
        #expect(store.files[SyncLayout.blobPath(hash)] == nil)
        let first = try await phone.sync(store)
        #expect(first.received > 0)
        #expect(!phone.library.hasFile(hash))

        try await tablet.sync(store)
        try await phone.sync(store)

        let url = try #require(phone.library.fileURL(hash, in: notebook.id))
        #expect(try Data(contentsOf: url) == bytes)
        // Kept under the name its kind gives it, as Android's blob row knows it as image/png.
        #expect(url.lastPathComponent == "\(hash).png")
    }

    @Test("a picture or PDF that comes after its page is told of by itself")
    func aFileThatComesAfterItsPageIsToldOfByItself() async throws {
        let tablet = device("Tablet")
        let phone = device("Phone")
        let notebook = tablet.createNotebook("Biology")
        let page = try #require(tablet.pages(notebook.id).first)
        let picture = try #require(tablet.library.storeFile(Data([0x89, 0x50, 0x4E, 0x47, 1]), mime: "image/png", in: notebook.id))
        let preview = try #require(tablet.library.storeFile(Data([0x89, 0x50, 0x4E, 0x47, 2]), mime: "image/png", in: notebook.id))
        let pdf = try #require(tablet.library.storeFile(Data([0x25, 0x50, 0x44, 0x46, 3]), mime: "application/pdf", in: notebook.id))
        tablet.applyEdit(notebook.id, saved: [
            .image(ImageElement(id: Ids.next(), pageId: page.id, z: 9, blob: picture, width: 40, height: 30)),
            .web(WebElement(id: Ids.next(), pageId: page.id, z: 10, kind: .link, url: "https://example.org", title: "", description: "", site: "", image: preview, width: 40, height: 30)),
        ])
        tablet.savePage(Page(id: Ids.next(), notebookId: notebook.id, orderKey: try OrderKey.between(page.orderKey, nil), size: .a4, paper: .default, pdf: PdfRef(blobHash: pdf, pageIndex: 0)))

        // The pages go over a metered connection, the files later over Wi-Fi.
        try await tablet.sync(store, files: false)
        var told: [Incoming] = []
        try await phone.sync(store) { told.append($0) }
        #expect(told.count == 1)
        #expect(told.first?.notebooks == [notebook.id])
        #expect(told.first?.files.isEmpty == true)

        try await tablet.sync(store)
        told = []
        let outcome = try await phone.sync(store) { incoming in
            // Each is there to be read by the time it is told of.
            for hash in incoming.files[notebook.id] ?? [] { #expect(phone.library.fileURL(hash, in: notebook.id) != nil) }
            told.append(incoming)
        }
        #expect(told.count == 3)
        #expect(told.allSatisfy { !$0.hasRows })
        #expect(told.reduce(Incoming(), +).files == [notebook.id: [picture, preview, pdf]])
        #expect(outcome.incoming.files == [notebook.id: [picture, preview, pdf]])

        // Once is enough, and the tablet had them all along.
        told = []
        try await phone.sync(store) { told.append($0) }
        try await tablet.sync(store) { told.append($0) }
        #expect(told.isEmpty)
    }

    @Test("a file two notebooks use is told of for both")
    func aFileTwoNotebooksUseIsToldOfForBoth() async throws {
        let tablet = device("Tablet")
        let phone = device("Phone")
        let bytes = Data([0x89, 0x50, 0x4E, 0x47, 1])
        func notebook(_ title: String) throws -> (id: String, hash: String) {
            let notebook = tablet.createNotebook(title)
            let page = try #require(tablet.pages(notebook.id).first)
            let hash = try #require(tablet.library.storeFile(bytes, mime: "image/png", in: notebook.id))
            tablet.applyEdit(notebook.id, saved: [.image(ImageElement(id: Ids.next(), pageId: page.id, z: 9, blob: hash, width: 40, height: 30))])
            return (notebook.id, hash)
        }
        let first = try notebook("Biology")
        let second = try notebook("Botany")
        try await tablet.sync(store)
        #expect(try await phone.sync(store).incoming.files == [first.id: [first.hash], second.id: [first.hash]])

        // One more takes its copy from those already here, and nothing is fetched.
        let third = try notebook("Zoology")
        try await tablet.sync(store, files: false)
        #expect(try await phone.sync(store, files: false).incoming.files == [third.id: [first.hash]])
    }

    @Test("folders alone are told of")
    func foldersAloneAreToldOf() async throws {
        let tablet = device("Tablet")
        let phone = device("Phone")
        try await tablet.sync(store)
        try await phone.sync(store)

        var folder = tablet.createFolder("Semester 1")
        try await tablet.sync(store)
        var told: [Incoming] = []
        try await phone.sync(store) { told.append($0) }
        #expect(told == [Incoming(folders: [folder.id])])

        tablet.now += 1_000
        folder.name = "Semester 2"
        tablet.library.saveFolder(folder)
        try await tablet.sync(store)
        told = []
        try await phone.sync(store) { told.append($0) }
        #expect(told == [Incoming(folders: [folder.id])])

        tablet.now += 1_000
        tablet.library.deleteFolder(folder.id)
        try await tablet.sync(store)
        told = []
        try await phone.sync(store) { told.append($0) }
        #expect(told == [Incoming(folders: [folder.id])])
    }

    @Test("a sync that fails has told what it brought in")
    func aSyncThatFailsHasToldWhatItBroughtIn() async throws {
        let tablet = device("Tablet")
        let phone = device("Phone")
        let notebook = tablet.createNotebook("Biology")
        let page = try #require(tablet.pages(notebook.id).first)
        var hashes: [String] = []
        for byte in UInt8(1)...2 {
            let hash = try #require(tablet.library.storeFile(Data([0x89, 0x50, 0x4E, 0x47, byte]), mime: "image/png", in: notebook.id))
            tablet.applyEdit(notebook.id, saved: [.image(ImageElement(id: Ids.next(), pageId: page.id, z: Int64(byte), blob: hash, width: 40, height: 30))])
            hashes.append(hash)
        }
        hashes.sort()
        try await tablet.sync(store)

        // The connection goes while the second picture is on its way.
        var told: [Incoming] = []
        await #expect(throws: URLError.self) {
            try await phone.sync(BreakingStore(store, at: SyncLayout.blobPath(hashes[1]))) { told.append($0) }
        }
        #expect(told.count == 2)
        #expect(told.first?.notebooks == [notebook.id])
        #expect(told.last == Incoming(files: [notebook.id: [hashes[0]]]))

        // The next sync brings what is left, and does not say the rest again.
        told = []
        try await phone.sync(store) { told.append($0) }
        #expect(told == [Incoming(files: [notebook.id: [hashes[1]]])])
    }

    @Test("rows read before a sync fails are told of")
    func rowsReadBeforeASyncFailsAreToldOf() async throws {
        let tablet = device("Tablet")
        let phone = device("Phone")
        let notebook = tablet.createNotebook("Biology")
        try await tablet.sync(store)
        tablet.now += 1_000
        tablet.renameNotebook(notebook.id, "Botany")
        try await tablet.sync(store)

        var told: [Incoming] = []
        await #expect(throws: URLError.self) {
            try await phone.sync(BreakingStore(store, at: SyncLayout.logPath(tablet.state.device, 2))) { told.append($0) }
        }
        #expect(told.map(\.notebooks) == [[notebook.id]])
    }

    @Test("a file that is not what its name says is not kept")
    func aFileThatIsNotWhatItsNameSaysIsNotKept() async throws {
        let tablet = device("Tablet")
        let phone = device("Phone")
        let notebook = tablet.createNotebook("Biology")
        let page = try #require(tablet.pages(notebook.id).first)
        let hash = try #require(tablet.library.storeFile(Data([1, 2, 3]), mime: nil, in: notebook.id))
        tablet.applyEdit(notebook.id, saved: [.image(ImageElement(id: Ids.next(), pageId: page.id, z: 9, blob: hash, width: 40, height: 30))])
        try await tablet.sync(store)
        store.files[SyncLayout.blobPath(hash)] = Data([9, 9, 9])

        try await phone.sync(store)

        #expect(!phone.library.hasFile(hash))
    }

    @Test("settings sync, and the newest wins")
    func settingsSyncAndTheNewestWins() async throws {
        let tablet = device("Tablet")
        let phone = device("Phone")
        // Chosen before sync existed: they travel, but lose to any change made since.
        tablet.library.seedSettings(["tools.pen": "old", "library.sort": "name"])
        phone.now += 1_000
        phone.library.recordSettings(["tools.pen": "phone pen"])
        tablet.now += 2_000
        tablet.library.recordSettings(["notebooks.locked.x": "true"])

        try await tablet.sync(store)
        let incoming = try await phone.sync(store).incoming
        try await tablet.sync(store)

        #expect(incoming.settings == ["library.sort", "notebooks.locked.x"])
        let names = ["tools.pen", "library.sort", "notebooks.locked.x"]
        for device in devices {
            #expect(device.library.settingValues(names) == ["tools.pen": "phone pen", "library.sort": "name", "notebooks.locked.x": "true"])
        }
        // Unlocking removes the setting everywhere.
        phone.now += 5_000
        let unlocked: [String: String?] = ["notebooks.locked.x": nil as String?]
        phone.library.recordSettings(unlocked)
        try await settle()
        #expect(tablet.library.settingValues(["notebooks.locked.x"]) == unlocked)
        try expectSameEverywhere()
    }

    @Test("a new device joins from a snapshot once old logs are gone")
    func aNewDeviceJoinsFromASnapshotOnceOldLogsAreGone() async throws {
        let tablet = device("Tablet")
        let notebook = tablet.createNotebook("Diary")
        let page = try #require(tablet.pages(notebook.id).first)
        // More than enough sets of changes for a snapshot.
        for day in 0..<(SyncEngine.snapshotAfterOwn + 2) {
            tablet.now += 60_000
            tablet.applyEdit(notebook.id, saved: [text(page.id, "Day \(day)")])
            try await tablet.sync(store)
        }
        #expect(store.files.keys.filter { $0.hasSuffix(SyncLayout.manifest) }.count == 1)

        // A day later, the tablet removes the sets of changes the snapshot holds.
        tablet.now += 2 * 24 * 60 * 60 * 1000
        tablet.applyEdit(notebook.id, saved: [text(page.id, "Later")])
        try await tablet.sync(store)
        let logs = store.files.keys.compactMap(SyncLayout.parseLog)
        #expect((logs.map(\.sequence).min() ?? 0) > 1)

        let laptop = device("Laptop", now: tablet.now)
        try await laptop.sync(store)

        #expect(laptop.elements(page.id).count == Int(SyncEngine.snapshotAfterOwn) + 3)
        try expectSameEverywhere()
    }

    @Test("a device away while logs were tidied catches up from the snapshot")
    func aDeviceAwayWhileLogsWereTidiedCatchesUpFromTheSnapshot() async throws {
        let tablet = device("Tablet")
        let phone = device("Phone")
        let notebook = tablet.createNotebook("Diary")
        let page = try #require(tablet.pages(notebook.id).first)
        try await tablet.sync(store)
        try await phone.sync(store)
        for day in 0..<(SyncEngine.snapshotAfterOwn + 2) {
            tablet.now += 60_000
            tablet.applyEdit(notebook.id, saved: [text(page.id, "Day \(day)")])
            try await tablet.sync(store)
        }
        tablet.now += 2 * 24 * 60 * 60 * 1000
        try await tablet.sync(store)
        // The sets the phone has not read yet are gone, but for the few written after the snapshot.
        let left = store.files.keys.compactMap(SyncLayout.parseLog).map(\.sequence)
        #expect((left.min() ?? 0) > SyncEngine.snapshotAfterOwn)

        phone.now = tablet.now
        try await phone.sync(store)

        #expect(phone.elements(page.id).count == Int(SyncEngine.snapshotAfterOwn) + 2)
        try expectSameEverywhere()
    }

    @Test("a store from a newer Bansho is left alone")
    func aStoreFromANewerBanshoIsLeftAlone() async throws {
        let tablet = device("Tablet")
        store.files[SyncLayout.store] = Data(#"{ "format": "bansho", "kind": "store", "version": 2 }"#.utf8)

        await #expect(throws: UnsupportedStoreError.self) { try await tablet.sync(self.store) }
        #expect(Array(store.files.keys) == [SyncLayout.store])
    }

    @Test("a synced deletion survives, edited, erased and sent in one go")
    func aSyncedDeletionSurvives() async throws {
        let tablet = device("Tablet")
        let phone = device("Phone")
        let notebook = tablet.createNotebook("Notes")
        let page = try #require(tablet.pages(notebook.id).first)
        let line = stroke(page.id, z: 1)
        tablet.applyEdit(notebook.id, saved: [line])
        try await tablet.sync(store)
        try await phone.sync(store)

        // Edited, which writes a fresh row, then erased, before the next sync.
        tablet.now += 1_000
        tablet.applyEdit(notebook.id, saved: [line.moved(5, 5)])
        tablet.applyEdit(notebook.id, removed: [line.id])
        let row = try #require(tablet.library.records(onPage: page.id).first { $0.id == line.id })
        #expect(row.deleted)
        #expect(row.origin.isEmpty)
        try await tablet.sync(store)
        try await phone.sync(store)

        #expect(phone.elements(page.id).isEmpty)
    }

    @Test("a notebook deleted for good takes its ink with it everywhere")
    func aNotebookDeletedForGoodTakesItsInkWithItEverywhere() async throws {
        let tablet = device("Tablet")
        let phone = device("Phone")
        let notebook = tablet.createNotebook("Old")
        let page = try #require(tablet.pages(notebook.id).first)
        tablet.applyEdit(notebook.id, saved: [stroke(page.id, z: 1), text(page.id, "x")])
        try await tablet.sync(store)
        try await phone.sync(store)

        tablet.now += 1_000
        tablet.library.deleteNotebookForever(notebook.id)
        try await tablet.sync(store)
        try await phone.sync(store)

        #expect(phone.library.notebook(notebook.id) == nil)
        #expect(phone.library.allElements(onPage: page.id).allSatisfy { $0.deleted })
        #expect(!FileManager.default.fileExists(atPath: phone.root.appendingPathComponent("Old.bansho").path))
        try expectSameEverywhere()
    }

    @Test("many devices doing random things always converge")
    func manyDevicesDoingRandomThingsAlwaysConverge() async throws {
        var random = SeededRandom(seed: 20_261_210)
        for index in 0..<3 { _ = device("Device \(index)", now: syncStart + Int64(random.next(5_000))) }
        let first = devices[0]
        let notebook = first.createNotebook("Shared")
        try await first.sync(store)
        for device in devices { try await device.sync(store) }

        for _ in 0..<300 {
            let device = devices[random.next(devices.count)]
            // Clocks drift apart and sometimes read the same.
            device.now += random.next(5) == 0 ? 0 : Int64(1 + random.next(2_999))
            let pages = device.pages(notebook.id)
            let page = pages[random.next(pages.count)]
            let elements = device.elements(page.id)
            switch random.next(9) {
            case 0:
                device.renameNotebook(notebook.id, "Name \(random.next(100))")
            case 1:
                var copy = page
                copy.id = Ids.next()
                copy.orderKey = "a\(random.next(1000))"
                device.savePage(copy)
            case 2:
                if pages.count > 1 { device.deletePage(page) }
            case 3, 4:
                device.applyEdit(notebook.id, saved: [text(page.id, "w\(random.next(1000))", z: Int64(random.next(100)))])
            case 5:
                if !elements.isEmpty {
                    let target = elements[random.next(elements.count)]
                    device.applyEdit(notebook.id, saved: [target.moved(Float(random.next(50)), 0)])
                }
            case 6:
                if !elements.isEmpty {
                    device.applyEdit(notebook.id, removed: [elements[random.next(elements.count)].id])
                }
            case 7:
                device.library.recordSettings(["tools.pen": "pen \(random.next(10))"])
            default:
                try await device.sync(store)
            }
            if random.next(4) == 0 { try await devices[random.next(devices.count)].sync(store) }
        }
        try await settle()

        try expectSameEverywhere()
    }
}

/// A flag a store's write hook can set.
final class Flag: @unchecked Sendable {
    var value = false
}

/// The same numbers on every run.
struct SeededRandom {
    private var state: UInt64

    init(seed: UInt64) {
        state = seed
    }

    mutating func next(_ bound: Int) -> Int {
        state = state &* 6_364_136_223_846_793_005 &+ 1_442_695_040_888_963_407
        return Int((state >> 33) % UInt64(bound))
    }
}

@MainActor
@Suite("A library kept from before sync")
struct LibraryFromBeforeSyncTests {
    @Test("its ink is sent the first time it syncs")
    func inkFromBeforeSyncIsSent() async throws {
        let tablet = SyncDevice("Tablet")
        let phone = SyncDevice("Phone")
        defer { tablet.remove(); phone.remove() }
        let notebook = tablet.createNotebook("Old notes")
        let page = try #require(tablet.pages(notebook.id).first)
        tablet.applyEdit(notebook.id, saved: [stroke(page.id, z: 1), text(page.id, "Kept")])
        // As a library written before sync was there: no note of what is left to send.
        try FileManager.default.removeItem(at: tablet.root.appendingPathComponent(".sync.json"))
        let reopened = DeviceLibrary(root: tablet.root)
        #expect(reopened.pagesWithUnsentElements() == [page.id])
        #expect(reopened.unsentElements(onPage: page.id).count == 2)
    }
}
