import BanshoModel
import Foundation
import OSLog

/// Keeps the scratch page in the app's own storage, as a page file
/// (see `PageFile`), until the iPhone and iPad app has notebooks of its own.
///
/// Saving waits a moment for the pen to pause, and writes the whole file at
/// once so a crash never leaves half a page. A file this app cannot read is
/// set aside, never written over.
@MainActor
final class PageStore {
    private let url: URL
    private var pending: Task<Void, Never>?
    private var latest: PageFile?
    private let log = Logger(subsystem: "app.bansho", category: "page")

    init(name: String = "scratch-page") {
        url = URL.applicationSupportDirectory
            .appending(path: "Bansho", directoryHint: .isDirectory)
            .appending(path: "\(name).json")
    }

    func load() -> PageFile {
        guard let data = try? Data(contentsOf: url) else { return PageFile() }
        do {
            return try PageFile.decode(data)
        } catch {
            let aside = url.deletingPathExtension().appendingPathExtension("unreadable-\(Int(Date().timeIntervalSince1970)).json")
            try? FileManager.default.moveItem(at: url, to: aside)
            log.error("Set aside a page that could not be read: \(String(describing: error), privacy: .public)")
            return PageFile()
        }
    }

    /// Saves `page` once the pen has paused for a moment.
    func save(_ page: PageFile) {
        latest = page
        pending?.cancel()
        pending = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(400))
            guard !Task.isCancelled else { return }
            self?.flush()
        }
    }

    /// Writes what is waiting at once: when the app leaves the screen.
    func flush() {
        pending?.cancel()
        pending = nil
        guard let page = latest else { return }
        latest = nil
        do {
            let data = try page.encoded()
            try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
            try data.write(to: url, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        } catch {
            log.error("Could not save the page: \(String(describing: error), privacy: .public)")
        }
    }
}
