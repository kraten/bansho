import Foundation

/// One name in a directory of a ``FolderTree``.
public struct TreeEntry: Equatable, Hashable, Sendable {
    public var name: String
    public var directory: Bool
    /// Last change, in milliseconds since 1970, or 0 when the store does not say.
    public var modified: Int64
    public var size: Int64

    public init(name: String, directory: Bool, modified: Int64, size: Int64) {
        self.name = name
        self.directory = directory
        self.modified = modified
        self.size = size
    }
}

/// Why a ``FolderTree`` call failed.
public enum FolderTreeError: Error, Equatable, Sendable {
    /// A step of a path that is empty, a dot step or holds a separator.
    case unsafeName(String)
    /// The file could not be written, with the system's reason.
    case cannotWrite(String)
}

/// The linked folder as the code sees it: names under one root, reached by a
/// path of names. The same as Android's `FolderTree`. The app keeps its
/// library in one on the device (``FileTree``); the format code works the
/// same on anything that implements this.
///
/// Every call does its own input and output, so call from a background task.
public protocol FolderTree {
    /// What is in the directory at `path`: an empty list when it is not there.
    func list(_ path: [String]) throws -> [TreeEntry]

    /// The bytes of the file at `path`, or nil when there is no such file.
    func read(_ path: [String]) throws -> Data?

    /// Writes the file at `path`, replacing what was there and making the directories above it.
    func write(_ path: [String], _ bytes: Data) throws

    /// Writes a copy of the file at `source` at `path`, as ``write(_:_:)`` does.
    func copyFrom(_ path: [String], source: URL) throws

    /// Removes the file or directory at `path`, with everything in it. False when nothing was there.
    @discardableResult
    func delete(_ path: [String]) throws -> Bool

    /// Gives the file or directory at `path` a new name in the same directory. False when it could not.
    @discardableResult
    func rename(_ path: [String], newName: String) throws -> Bool
}

extension FolderTree {
    public func copyFrom(_ path: [String], source: URL) throws {
        try write(path, Data(contentsOf: source))
    }
}

/// A ``FolderTree`` on the file system, rooted at a directory. A file is
/// written beside its final name and moved into place, so a reader never sees
/// half of it, and the temporary name starts with a dot, which every reader
/// of a linked folder skips. The same as Android's `FileTree`.
public struct FileTree: FolderTree, Sendable {
    public let root: URL

    public init(root: URL) {
        self.root = root
    }

    public func list(_ path: [String]) throws -> [TreeEntry] {
        let directory = try resolve(path)
        let keys: [URLResourceKey] = [.isDirectoryKey, .isRegularFileKey, .contentModificationDateKey, .fileSizeKey]
        guard let children = try? FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: keys) else {
            return []
        }
        return children
            .filter { !$0.lastPathComponent.hasPrefix(".") }
            .map { child in
                let values = try? child.resourceValues(forKeys: Set(keys))
                let modified = values?.contentModificationDate.map { Int64(($0.timeIntervalSince1970 * 1000).rounded(.down)) } ?? 0
                let isFile = values?.isRegularFile ?? false
                return TreeEntry(
                    name: child.lastPathComponent,
                    directory: values?.isDirectory ?? false,
                    modified: modified,
                    size: isFile ? Int64(values?.fileSize ?? 0) : 0
                )
            }
            .sorted { $0.name.kLess($1.name) }
    }

    public func read(_ path: [String]) throws -> Data? {
        let file = try resolve(path)
        var isDirectory: ObjCBool = false
        guard FileManager.default.fileExists(atPath: file.path, isDirectory: &isDirectory), !isDirectory.boolValue else { return nil }
        // Removed between the check and the read: the same as not there.
        return try? Data(contentsOf: file)
    }

    public func write(_ path: [String], _ bytes: Data) throws {
        try place(path) { temp in try bytes.write(to: temp) }
    }

    public func copyFrom(_ path: [String], source: URL) throws {
        try place(path) { temp in try FileManager.default.copyItem(at: source, to: temp) }
    }

    private func place(_ path: [String], fill: (URL) throws -> Void) throws {
        let target = try resolve(path)
        guard !path.isEmpty else { throw FolderTreeError.cannotWrite("no file name") }
        let directory = target.deletingLastPathComponent()
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let temp = directory.appendingPathComponent(".\(target.lastPathComponent).\(DispatchTime.now().uptimeNanoseconds).part")
        defer { try? FileManager.default.removeItem(at: temp) }
        try fill(temp)
        // rename(2) replaces the target in one step.
        if Foundation.rename(temp.path, target.path) != 0 {
            throw FolderTreeError.cannotWrite(String(cString: strerror(errno)))
        }
    }

    public func delete(_ path: [String]) throws -> Bool {
        let file = try resolve(path)
        guard FileManager.default.fileExists(atPath: file.path) else { return false }
        do {
            try FileManager.default.removeItem(at: file)
            return true
        } catch {
            return false
        }
    }

    public func rename(_ path: [String], newName: String) throws -> Bool {
        let file = try resolve(path)
        let target = file.deletingLastPathComponent().appendingPathComponent(try checkName(newName))
        let manager = FileManager.default
        guard manager.fileExists(atPath: file.path), !manager.fileExists(atPath: target.path) else { return false }
        do {
            try manager.moveItem(at: file, to: target)
            return true
        } catch {
            return false
        }
    }

    private func resolve(_ path: [String]) throws -> URL {
        try path.reduce(root) { directory, name in directory.appendingPathComponent(try checkName(name)) }
    }

    private func checkName(_ name: String) throws -> String {
        guard FolderLayout.isSafeName(name) else { throw FolderTreeError.unsafeName(name) }
        return name
    }
}
