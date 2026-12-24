import Foundation

/// What arrived from other devices in one sync, for an open notebook and the
/// settings. Android's `Incoming`, and besides it the folders, which Android's
/// library follows in its database, and the files.
///
/// - folders: folders that were made, changed or deleted.
/// - notebooks: notebooks whose own row, pages or ink changed.
/// - pages: pages whose ink changed.
/// - pageLists: notebooks whose list of pages changed.
/// - settings: the names of settings that changed.
/// - files: the pictures and PDFs that arrived, by the notebooks that now have
///   them. A file often comes long after the page it is on, since files wait
///   for Wi-Fi; its notebook is then here and not in `notebooks`.
public struct Incoming: Equatable, Sendable {
    public var folders: Set<String> = []
    public var notebooks: Set<String> = []
    public var pages: Set<String> = []
    public var pageLists: Set<String> = []
    public var settings: Set<String> = []
    public var files: [String: Set<String>] = [:]

    public init(folders: Set<String> = [], notebooks: Set<String> = [], pages: Set<String> = [], pageLists: Set<String> = [], settings: Set<String> = [], files: [String: Set<String>] = [:]) {
        self.folders = folders
        self.notebooks = notebooks
        self.pages = pages
        self.pageLists = pageLists
        self.settings = settings
        self.files = files
    }

    public var isEmpty: Bool { !hasRows && files.isEmpty }
    /// Whether anything but files arrived.
    public var hasRows: Bool { !(folders.isEmpty && notebooks.isEmpty && pages.isEmpty && pageLists.isEmpty && settings.isEmpty) }

    public static func + (a: Incoming, b: Incoming) -> Incoming {
        Incoming(
            folders: a.folders.union(b.folders),
            notebooks: a.notebooks.union(b.notebooks),
            pages: a.pages.union(b.pages),
            pageLists: a.pageLists.union(b.pageLists),
            settings: a.settings.union(b.settings),
            files: a.files.merging(b.files) { $0.union($1) }
        )
    }
}

/// What the sync engine needs from the library on a device: the rows changed
/// here and not yet sent, a way to mark them sent without losing a change
/// made in between, every row for a snapshot, the stored files, and a way to
/// bring in rows from other devices, the newest of each row winning.
/// Android's `SyncDao` and the engine's `apply`, over whatever keeps the
/// library.
///
/// A row made or changed on this device and not yet sent carries no origin.
/// Marking it sent gives it this device's id; a row brought in keeps the id
/// of the device that made it.
public protocol SyncLibrary: AnyObject {
    /// Writes every record that wins over the row held, each kept as made by
    /// the device its `by` names, or `fallback` when it names none.
    func apply(_ changes: FolderFormat.Changes, device: String, fallback: String) -> Incoming

    /// Whether anything changed here has not been sent.
    var hasUnsent: Bool { get }
    func unsentSettings() -> [SettingRecord]
    func unsentFolders() -> [FolderRecord]
    func unsentNotebooks() -> [NotebookRecord]
    func unsentPages() -> [PageRecord]
    /// The pages that may hold elements not sent yet.
    func pagesWithUnsentElements() -> [String]
    func unsentElements(onPage pageId: String) -> [ElementRecord]
    /// Marks the records sent by `device`, each only if its row has not changed again since.
    func markSent(_ changes: FolderFormat.Changes, device: String)
    /// Every record has been sent once more, to a store new to this device.
    func finishResending()
    /// Everything is news to a store this device has not written to before. Stamps stay as they are.
    func resendAll()

    func allSettings() -> [SettingRecord]
    func allFolders() -> [FolderRecord]
    func allNotebooks() -> [NotebookRecord]
    func allPages() -> [PageRecord]
    /// Every page that holds element records, live or deleted, in id order.
    func allElementPages() -> [String]
    func allElements(onPage pageId: String) -> [ElementRecord]

    /// Every stored file a live row uses: a page's PDF, a picture, a card's preview.
    func liveFiles() -> Set<String>
    func hasFile(_ hash: String) -> Bool
    func fileURL(_ hash: String) -> URL?
    /// Keeps a fetched file whose bytes were checked against `hash`, and says which notebooks now have it that did not.
    @discardableResult
    func keepFile(_ hash: String, from url: URL) -> Incoming
    /// Gives every place that uses a stored file a copy of it, where the library keeps files in more than one place,
    /// and says which notebooks got one.
    @discardableResult
    func spreadFiles() -> Incoming

    /// A new stamp from the library's clock, above every stamp it has issued or seen.
    func nextStamp() -> Int64
}
