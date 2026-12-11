import BanshoModel
import SwiftUI

/// Bansho for iPhone and iPad: one app for both, reading and writing the same
/// notes as the Android app. The document model lives in the BanshoModel
/// package beside this folder.
@main
struct BanshoApp: App {
    var body: some Scene {
        WindowGroup {
            LibraryView()
        }
    }
}
