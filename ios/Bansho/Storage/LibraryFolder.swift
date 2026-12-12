import BanshoModel
import Foundation

extension DeviceLibrary {
    /// The library this app keeps: in Application Support, or under
    /// `BANSHO_HOME` in a debug run.
    @MainActor static let shared: DeviceLibrary = {
        #if DEBUG
        if let home = Snapshot.environment["BANSHO_HOME"] {
            return DeviceLibrary(root: URL(fileURLWithPath: home))
        }
        #endif
        let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        return DeviceLibrary(root: support.appendingPathComponent("Library", isDirectory: true))
    }()
}
