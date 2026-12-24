import BanshoModel
import SwiftUI

/// Bansho for iPhone and iPad: one app for both, reading and writing the same
/// notes as the Android app, and looking the same. The document model lives
/// in the BanshoModel package beside this folder.
@main
struct BanshoApp: App {
    @Environment(\.scenePhase) private var phase

    init() {
        // Sync starts with the app, so changes another device made are looked for at once;
        // nothing goes online until an account is connected.
        #if DEBUG
        if Snapshot.scene == "sync-checks" { Task { await SyncChecks.run() } }
        if Snapshot.scene?.hasSuffix("-arriving") == true { SyncChecks.arriving() }
        #endif
        if Snapshot.scene == nil {
            BackgroundSync.register()
            CloudSync.shared.start(library: DeviceLibrary.shared, connector: GoogleDrive())
        }
    }

    var body: some Scene {
        WindowGroup {
            AppRoot()
                .onAppear { Snapshot.startIfAsked() }
        }
        .onChange(of: phase) { _, phase in
            switch phase {
            case .active: CloudSync.shared.appeared()
            case .background: CloudSync.shared.disappeared()
            default: break
            }
        }
    }
}
