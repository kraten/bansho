import BanshoModel
import BanshoSync
import SwiftUI

// The library the app starts with, and the libraries the snapshot scenes show:
// the notebooks and folders of Android's library renders (its test fixtures),
// with dates set back from now as Android's are.

extension LibraryStore {
    /// The store the app starts with, over the library kept on the device. A
    /// library snapshot scene starts instead with the library its Android
    /// render shows, kept in memory, in the view it shows.
    static func forApp() -> LibraryStore {
        #if DEBUG
        if let scene = LibraryScenes.scene {
            let now = Int64((Date().timeIntervalSince1970 * 1000).rounded())
            let store = LibraryStore(persistence: InMemoryLibraryPersistence(LibrarySeed.contents(for: scene, now: now)), defaults: nil)
            store.load()
            LibrarySeed.view(for: scene, in: store)
            return store
        }
        #endif
        let store = LibraryStore(persistence: FolderLibraryPersistence(DeviceLibrary.shared))
        store.load()
        return store
    }
}

#if DEBUG
enum LibrarySeed {
    private static let hour: Int64 = 3_600_000

    private static func notebook(
        _ id: String,
        _ title: String,
        pages: Int,
        cover: Int,
        paper: Paper = .default,
        size: PageSize = .a4,
        favourite: Bool = false,
        hoursAgo: Int64,
        folder: String? = nil,
        trashed: Bool = false,
        now: Int64
    ) -> NotebookSummary {
        let at = now - hoursAgo * hour
        return NotebookSummary(
            notebook: Notebook(
                id: id,
                title: title,
                folderId: folder,
                cover: cover,
                paper: paper,
                pageSize: size,
                favorite: favourite,
                createdAt: now - 400 * hour,
                updatedAt: at,
                openedAt: at,
                trashedAt: trashed ? at : nil
            ),
            pageCount: pages,
            firstPageId: "\(id)-p1",
            contentAt: at
        )
    }

    /// The six notebooks at the top of the library in Android's render.
    private static func shelf(_ now: Int64, favourite: Bool = true, folder: (Int) -> String? = { _ in nil }) -> [NotebookSummary] {
        [
            notebook("n1", "Organic Chemistry", pages: 48, cover: 0, favourite: favourite, hoursAgo: 1, folder: folder(1), now: now),
            notebook("n2", "Linear Algebra", pages: 31, cover: 3, paper: Paper(template: .grid, tone: .white), hoursAgo: 5, folder: folder(2), now: now),
            notebook("n3", "Thermodynamics, problem sets", pages: 12, cover: 1, paper: Paper(template: .dots, tone: .ivory), hoursAgo: 26, folder: folder(3), now: now),
            notebook("n4", "Lab journal", pages: 7, cover: 2, paper: Paper(template: .cornell, tone: .mist), hoursAgo: 50, folder: folder(4), now: now),
            notebook("n5", "Sketches", pages: 3, cover: 4, paper: Paper(template: .blank, tone: .white), size: PageSize.a4.rotated(), hoursAgo: 80, folder: folder(5), now: now),
            notebook("n6", "Night reading", pages: 9, cover: 5, paper: Paper(template: .ruled, tone: .night), hoursAgo: 200, folder: folder(6), now: now),
        ]
    }

    /// The folders: Semester 2 holds five notebooks and two folders, Exam prep one notebook.
    private static func folders(_ now: Int64) -> [Folder] {
        let then = now - 4_730 * hour
        return [
            Folder(id: "f1", name: "Semester 2", parentId: nil, createdAt: then, updatedAt: then),
            Folder(id: "f2", name: "Exam prep", parentId: nil, createdAt: then, updatedAt: then, colour: 5),
            Folder(id: "f3", name: "Week 3", parentId: "f1", createdAt: then, updatedAt: then),
            Folder(id: "f4", name: "Week 4", parentId: "f1", createdAt: then, updatedAt: then),
            Folder(id: "f5", name: "Lecture notes", parentId: "f3", createdAt: then, updatedAt: then, colour: 7),
        ]
    }

    /// What stands inside the folders.
    private static func filed(_ now: Int64) -> [NotebookSummary] {
        let back: Int64 = 4_730
        return [
            notebook("s1", "Quantum mechanics", pages: 22, cover: 3, hoursAgo: back, folder: "f1", now: now),
            notebook("s2", "Statistics", pages: 14, cover: 2, paper: Paper(template: .grid, tone: .white), hoursAgo: back + 3, folder: "f1", now: now),
            notebook("s3", "Calculus III", pages: 30, cover: 0, hoursAgo: back + 20, folder: "f1", now: now),
            notebook("s4", "Essays", pages: 6, cover: 4, hoursAgo: back + 40, folder: "f1", now: now),
            notebook("s5", "Reading list", pages: 2, cover: 1, hoursAgo: back + 60, folder: "f1", now: now),
            notebook("e1", "Past papers", pages: 18, cover: 5, hoursAgo: back, folder: "f2", now: now),
        ]
    }

    private static func trashed(_ now: Int64) -> [NotebookSummary] {
        [
            notebook("t1", "Old drafts", pages: 4, cover: 2, hoursAgo: 30, trashed: true, now: now),
            notebook("t2", "Scratch", pages: 1, cover: 5, hoursAgo: 300, trashed: true, now: now),
        ]
    }

    static func contents(for scene: String, now: Int64) -> LibraryContents {
        let topFolders = folders(now).filter { $0.id == "f1" || $0.id == "f2" }
        switch scene {
        case "library-first-run", "library-sync-suggestion", "library-phone-sync-suggestion":
            return .empty
        case "library-folder":
            // Semester 2 holds the first three notebooks, as Android's picture of a folder has it.
            let inside: Set<String> = ["s1", "s2", "s3", "s4", "s5"]
            return LibraryContents(
                notebooks: shelf(now, folder: { $0 <= 3 ? "f1" : nil }) + filed(now).filter { !inside.contains($0.id) },
                folders: topFolders
            )
        case "library-empty-folder":
            return LibraryContents(notebooks: shelf(now) + filed(now).filter { $0.notebook.folderId == "f2" }, folders: topFolders)
        case "library-empty-favourites":
            return LibraryContents(notebooks: shelf(now, favourite: false) + filed(now), folders: folders(now))
        case let name where name.hasPrefix("library-trash") || name == "library-delete-dialog" || name == "library-empty-trash-dialog":
            return LibraryContents(notebooks: shelf(now) + filed(now) + trashed(now), folders: folders(now))
        default:
            return LibraryContents(notebooks: shelf(now) + filed(now), folders: folders(now))
        }
    }

    /// Puts the store in the view the scene shows.
    @MainActor
    static func view(for scene: String, in store: LibraryStore) {
        switch scene {
        case "library-folder", "library-empty-folder":
            store.openFolder("f1")
        case "library-empty-favourites":
            store.showSection(.favourites)
        case let name where name.hasPrefix("library-trash") || name == "library-delete-dialog" || name == "library-empty-trash-dialog":
            store.showSection(.trash)
        default:
            break
        }
    }

    /// Stand-in handwriting for a notebook's first page, as Android's test
    /// fixtures draw it: wavy lines on the paper, from a seed taken from the
    /// notebook's id. The real ink is the editor's to draw.
    @MainActor
    static func ink(_ store: LibraryStore) -> (String) -> AnyView? {
        { id in
            guard let notebook = store.notebook(id)?.notebook else { return nil }
            return AnyView(StandInInk(size: notebook.pageSize, dark: notebook.paper.tone.dark, seed: javaHash(id)))
        }
    }
}

/// Wavy lines standing in for handwriting, drawn in page points on a page filling the space across.
private struct StandInInk: View {
    let size: PageSize
    let dark: Bool
    let seed: Int32

    var body: some View {
        Canvas { context, box in
            let scale = max(box.width / CGFloat(size.width), box.height / CGFloat(size.height))
            context.translateBy(x: (box.width - CGFloat(size.width) * scale) / 2, y: 0)
            context.scaleBy(x: scale, y: scale)
            var state = seed
            func next() -> CGFloat {
                state = state &* 1_103_515_245 &+ 12_345
                return CGFloat((UInt32(bitPattern: state) >> 16) & 0x7fff) / 32767
            }
            let width = CGFloat(size.width)
            let height = CGFloat(size.height)
            let lines = 6 + Int(next() * 5)
            for line in 0..<lines {
                let y = 96 + CGFloat(line) * 48
                if y > height - 120 { break }
                let length = width * (0.35 + next() * 0.45)
                var path = Path()
                var x: CGFloat = 70
                path.move(to: CGPoint(x: x, y: y))
                let wobble = 4 + next() * 5
                let pitch = 9 + next() * 6
                while x < 70 + length {
                    x += 5
                    path.addLine(to: CGPoint(x: x, y: y + sin(x / pitch) * wobble * (0.6 + next() * 0.4)))
                }
                context.stroke(
                    path,
                    with: .color(Color(argb: dark ? 0xFFF3_F1E7 : 0xFF1C_2120)),
                    style: StrokeStyle(lineWidth: 2.2, lineCap: .round)
                )
            }
        }
    }
}
#endif

/// The state each library snapshot scene opens in, beyond what the store
/// holds: a menu or a dialog open, search open, a card held mid-carry. In
/// ordinary use, and in a release build, nothing.
@MainActor
enum LibraryScenes {
    /// The library scene asked for, or nil.
    static var scene: String? {
        guard let scene = Snapshot.scene, scene.hasPrefix("library") else { return nil }
        return scene
    }

    private static func among(_ names: String...) -> Bool { scene.map(names.contains) ?? false }

    static var searchOpen: Bool { among("library-search-open") }
    static var query: String { among("library-search-open") ? "alg" : "" }
    static var createMenuOpen: Bool { among("library-create-menu") }
    static var optionsMenuOpen: Bool { among("library-options-menu", "library-appearance-menu") }

    /// The name of the card whose menu is open.
    static var menuOpenFor: String? {
        if among("library-notebook-menu") { return "Linear Algebra" }
        if among("library-folder-menu", "library-dark-folder-menu") { return "Semester 2" }
        return nil
    }

    /// Where the wash's drift is held: at its start in every scene, or a quarter further for each step of `library-wash-N`.
    static var washHeld: Double? {
        guard let scene else { return nil }
        if scene.hasPrefix("library-wash-"), let step = Int(scene.dropFirst("library-wash-".count)) {
            return Double(step) * 0.25
        }
        return 0
    }

    // MARK: Sync

    /// Motion held still, as Android's renders catch it: the orbit's arc and the offer's light where they start.
    static var motionHeld: Bool { scene != nil }

    /// The hour the greeting is for: Android's pictures of sync were taken in the morning, the rest in the evening.
    nonisolated static var greetingHour: Int {
        // The afternoon's greeting is the longest, so it is the one to try on a narrow phone.
        if let hour = ProcessInfo.processInfo.environment["BANSHO_HOUR"].flatMap(Int.init) { return hour }
        return Snapshot.scene?.contains("sync") == true ? 9 : 20
    }

    /// Whether sync counts as set up in a scene, or nil to ask CloudSync. Android's renders show it
    /// set up; the iOS-only `library-sync-not-set-up` and `library-sync-offer-not-set-up` show it not.
    static var syncSetUp: Bool? {
        guard scene != nil else { return nil }
        return !among("library-sync-not-set-up", "library-sync-offer-not-set-up")
    }

    /// The offers to sync a scene leaves out: in Android's renders the offer shows only where it is
    /// the subject (and on the empty library, which always offers it); everywhere else it is put away.
    static var offerChoices: SyncOfferChoices? {
        guard scene != nil else { return nil }
        #if DEBUG
        if among("library-sync-offer-clicks") { return SyncOfferChoices(defaults: SyncClicks.offerDefaults) }
        #endif
        let offered = among(
            "library-first-run", "library-sync-offer", "library-sync-offer-failed-dark", "library-sync-offer-not-set-up",
            "library-phone-sync-offer", "library-sync-suggestion", "library-phone-sync-suggestion", "library-sync-suggestion-moved"
        )
        return SyncOfferChoices(driveOfferDismissed: !offered, syncSuggestionDismissed: !offered)
    }

    /// The sync a library scene shows, as Android's LibraryScreenTest stages it, or nil outside the library's scenes.
    static let cloud: CloudSync? = {
        guard let scene else { return nil }
        let now = nowMillis()
        let minute: Int64 = 60_000
        let account = "student@gmail.com"
        switch scene {
        case "library-sync-mark", "library-sync", "library-sync-stop", "library-sync-clicks":
            return CloudSync(preview: .init(account: account, lastSync: now - 5 * minute, space: DriveSpace(used: 3_400_000_000, limit: 16_106_127_360)))
        case "library-sync-mark-offline":
            return CloudSync(preview: .init(account: account, lastSync: now - 60 * minute, problem: .offline))
        case "library-phone-sync":
            return CloudSync(preview: .init(account: account, problem: .offline))
        case "library-sync-mark-sign-in-dark", "library-sync-sign-in-dark":
            return CloudSync(preview: .init(account: account, problem: .signIn))
        case "library-sync-mark-syncing-dark", "library-sync-sending-dark":
            return CloudSync(preview: .init(account: account, syncing: true, progress: SyncProgress(.sending, done: 120, total: 840)))
        case "library-sync-refused":
            return CloudSync(preview: .init(), failure: .notRegistered)
        case "library-sync-offer-failed-dark":
            return CloudSync(preview: .init(), failure: .offline)
        default:
            return CloudSync(preview: .init())
        }
    }()

    /// The ink a scene's cards show, or nil to leave the first pages for the app to fill.
    static func firstPage(_ store: LibraryStore) -> ((String) -> AnyView?)? {
        #if DEBUG
        if scene != nil { return LibrarySeed.ink(store) }
        #endif
        return nil
    }

    /// Opens the scene's dialog, or carries or drops a card, once the shelf is laid out.
    static func stage(drag: LibraryDrag, store: LibraryStore, show: (LibraryDialog) -> Void, drop: (Carried, String?) -> Void) async {
        #if DEBUG
        guard let scene else { return }
        if scene == "library-checks" { await LibraryChecks.run() }
        func notebook(_ title: String) -> NotebookSummary? { store.notebooks.first { $0.notebook.title == title } }
        switch scene {
        case "library-new-notebook-dialog":
            show(.newNotebook)
        case "library-move-dialog":
            if let item = notebook("Lab journal") { show(.move(item)) }
        case "library-move-folder-dialog":
            if let folder = store.folder("f1") { show(.moveFolder(folder)) }
        case "library-delete-dialog":
            if let item = notebook("Scratch") { show(.deleteForever(item)) }
        case "library-empty-trash-dialog":
            show(.emptyTrash)
        case "library-licences":
            show(.licences)
        case "library-sync", "library-sync-new", "library-sync-refused", "library-sync-sending-dark", "library-sync-sign-in-dark", "library-sync-not-set-up":
            show(.sync)
        case "library-sync-stop":
            show(.stopSync)
        case "library-sync-clicks", "library-sync-offer-clicks":
            await SyncClicks.run(scene)
        case "library-moved-notice", "library-sync-suggestion-moved":
            if let item = notebook("Lab journal") { drop(.notebook(item), "f2") }
        case "library-importing":
            store.stage(importing: true)
        case "library-import-failed":
            store.stage(failure: .protected)
        case "library-carrying":
            // As Android's picture was taken: Linear Algebra held and carried over Semester 2.
            try? await Task.sleep(for: .milliseconds(600))
            guard let item = notebook("Linear Algebra"), let card = drag.cardFrames["n-\(item.id)"],
                  let folder = drag.target(folderTargetKey("f1")) else { return }
            drag.hold(.notebook(item), bounds: card, at: CGPoint(x: folder.frame.midX + 15, y: folder.frame.midY + 10), lean: -9)
        default:
            break
        }
        #endif
    }
}
