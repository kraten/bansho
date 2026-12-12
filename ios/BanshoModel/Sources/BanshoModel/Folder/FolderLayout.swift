import Foundation

/// Where things are in a linked folder. The same as Android's `FolderLayout`.
///
/// ```
/// bansho.json                     the library's folders
/// Organic Chemistry.bansho/       one directory per notebook, named after it
///     notebook.json               the notebook and its pages
///     pages/<page id>.json        what is on each page
///     files/<sha-256>.<ext>       pictures and PDFs the pages use
/// inbox/<stamp>-<word>.json       changes written by anything but the app
/// ```
///
/// A notebook is known by the id inside its `notebook.json`, never by the
/// name of its directory, which follows the title and may change. A path is a
/// list of names from the folder's root.
public enum FolderLayout {
    public static let library = "bansho.json"
    public static let readme = "About this folder.txt"
    public static let notebookSuffix = ".bansho"
    public static let notebook = "notebook.json"
    public static let pages = "pages"
    public static let files = "files"
    public static let inbox = "inbox"

    private static let maxTitleChars = 80

    public static func pageFileName(_ pageId: String) -> String { "\(pageId).json" }

    public static func pagePath(_ notebookDir: String, _ pageId: String) -> [String] { [notebookDir, pages, pageFileName(pageId)] }

    public static func notebookPath(_ notebookDir: String) -> [String] { [notebookDir, notebook] }

    /// The name a stored file goes under: its hash, and an extension for whoever opens it by hand.
    public static func fileName(_ hash: String, mime: String?) -> String {
        let ext: String = switch mime?.lowercased() {
        case "application/pdf": ".pdf"
        case "image/jpeg": ".jpg"
        case "image/png": ".png"
        case "image/webp": ".webp"
        case "image/gif": ".gif"
        case "image/heic", "image/heif": ".heic"
        default: ""
        }
        return hash + ext
    }

    /// The hash a stored file's name stands for, or nil when the name is not one.
    public static func hashOfFileName(_ name: String) -> String? {
        let hash = name.kSubstringBefore(".")
        return ImageElement.isValidHash(hash) ? hash : nil
    }

    /// The name of a set of changes. Names sort in the order the changes were made.
    public static func changesFileName(_ stamp: Int64, _ word: String) -> String {
        let digits = String(stamp.magnitude)
        let width = stamp < 0 ? 19 : 20
        let padded = String(repeating: "0", count: max(0, width - digits.count)) + digits
        return (stamp < 0 ? "-" : "") + padded + "-" + word + ".json"
    }

    /// A directory name for a notebook called `title`, different from every
    /// name in `taken` (compared without regard to case, as many file systems do).
    public static func notebookDirName(_ title: String, taken: [String]) -> String {
        let base = cleanTitle(title)
        let used = Set(taken.map { Array($0.lowercased().utf16) })
        var candidate = base + notebookSuffix
        var n = 2
        while used.contains(Array(candidate.lowercased().utf16)) {
            candidate = "\(base) (\(n))\(notebookSuffix)"
            n += 1
        }
        return candidate
    }

    /// True when `dirName` is what ``notebookDirName(_:taken:)`` would give for `title`, numbered or not.
    public static func dirFitsTitle(_ dirName: String, _ title: String) -> Bool {
        guard dirName.kEndsWith(notebookSuffix) else { return false }
        let stem = Array(dirName.kRemoveSuffix(notebookSuffix).utf16)
        let base = Array(cleanTitle(title).utf16)
        if stem == base { return true }
        // "<base> (<digits>)"
        guard stem.count > base.count + 3, stem.starts(with: base),
              stem[base.count] == 0x20, stem[base.count + 1] == 0x28, stem.last == 0x29
        else { return false }
        let digits = stem[(base.count + 2)..<(stem.count - 1)]
        return !digits.isEmpty && digits.allSatisfy { $0 >= 0x30 && $0 <= 0x39 }
    }

    /// A title made safe to use as a file name on every system the folder may be synced to.
    public static func cleanTitle(_ title: String) -> String {
        let forbidden = Set("/\\:*?\"<>|".utf16)
        // Unsafe characters become spaces, and every run of spaces (as Java's \s sees them) one space.
        var units: [UInt16] = []
        var inSpace = false
        for unit in title.utf16 {
            let c: UInt16 = kIsISOControl(unit) || forbidden.contains(unit) ? 0x20 : unit
            let isSpace = c == 0x20 || c == 0x09 || c == 0x0A || c == 0x0B || c == 0x0C || c == 0x0D
            if isSpace {
                if !inSpace { units.append(0x20) }
                inSpace = true
            } else {
                units.append(c)
                inSpace = false
            }
        }
        var cleaned = String(decoding: units, as: UTF16.self).kTrim()
        var trimmed = Array(cleaned.utf16)
        while let first = trimmed.first, first == 0x2E { trimmed.removeFirst() }
        while let last = trimmed.last, last == 0x2E || last == 0x20 { trimmed.removeLast() }
        cleaned = String(decoding: trimmed, as: UTF16.self).kTake(maxTitleChars).kTrim()
        return cleaned.isEmpty ? "Untitled" : cleaned
    }

    /// A name that can be used as one step of a path: never empty, a dot step or a separator.
    public static func isSafeName(_ name: String) -> Bool {
        let units = Array(name.utf16)
        return !units.isEmpty && name != "." && name != ".." && !units.contains(0x2F) && !units.contains(0x5C) && !units.contains(0)
    }
}
