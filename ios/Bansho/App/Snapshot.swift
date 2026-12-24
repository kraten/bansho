import SwiftUI
import UIKit

/// A way to see the app without a simulator or a device, for checking its
/// screens against Android's renders: build for Mac Catalyst (Debug), then run
///
///     BANSHO_SCENE=<scene> BANSHO_SNAPSHOT=/path/shot.png \
///         .../Debug-maccatalyst/Bansho.app/Contents/MacOS/Bansho
///
/// The app opens in the scene named, waits for it to settle, writes the window
/// to the PNG and quits. `BANSHO_DARK=1` puts the dark palette in force;
/// `BANSHO_WINDOW=1280x800` sizes the window (Android's renders are 1280 by
/// 800 dp); `BANSHO_DELAY` is the wait in seconds; `BANSHO_HOME` keeps the
/// library somewhere other than the app's own folder; `BANSHO_IMPORT=<pdf>`
/// brings a PDF into it as if it had been picked.
///
/// Every feature reads `Snapshot.scene` to open in the state a scene names.
/// None of this is compiled into a release build.
enum Snapshot {
    static let environment = ProcessInfo.processInfo.environment

    /// The scene asked for, or nil in ordinary use.
    static var scene: String? {
        #if DEBUG
        environment["BANSHO_SCENE"]
        #else
        nil
        #endif
    }

    /// True when the scene asked for starts with this name.
    static func scene(_ prefix: String) -> Bool { scene?.hasPrefix(prefix) ?? false }

    static var forcedScheme: ColorScheme? {
        #if DEBUG
        if environment["BANSHO_DARK"] == "1" { return .dark }
        if environment["BANSHO_SCENE"] != nil { return .light }
        #endif
        return nil
    }

    @MainActor
    static func startIfAsked() {
        #if DEBUG
        guard let path = environment["BANSHO_SNAPSHOT"] else { return }
        let delay = Double(environment["BANSHO_DELAY"] ?? "") ?? 2.5
        if let size = environment["BANSHO_WINDOW"]?.split(separator: "x").compactMap({ Double($0) }), size.count == 2 {
            for case let scene as UIWindowScene in UIApplication.shared.connectedScenes {
                let wanted = CGSize(width: size[0], height: size[1])
                scene.sizeRestrictions?.minimumSize = wanted
                scene.sizeRestrictions?.maximumSize = wanted
                #if targetEnvironment(macCatalyst)
                // No title bar over the app, so the window shows what a tablet's screen would.
                scene.titlebar?.titleVisibility = .hidden
                scene.titlebar?.toolbar = nil
                #endif
            }
        }
        DispatchQueue.main.asyncAfter(deadline: .now() + delay) {
            write(to: path)
            exit(0)
        }
        #endif
    }

    @MainActor
    private static func write(to path: String) {
        let windows = UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .flatMap(\.windows)
        guard let window = windows.first(where: \.isKeyWindow) ?? windows.first else { return }
        let format = UIGraphicsImageRendererFormat()
        format.scale = 2
        let image = UIGraphicsImageRenderer(bounds: window.bounds, format: format).image { _ in
            window.drawHierarchy(in: window.bounds, afterScreenUpdates: true)
        }
        try? image.pngData()?.write(to: URL(fileURLWithPath: path))
    }
}
