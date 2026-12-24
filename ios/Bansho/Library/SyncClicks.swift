#if DEBUG
import Foundation
import UIKit

/// The sync controls, pressed for real: run the app with
/// `BANSHO_SCENE=library-sync-clicks` (an account connected) or
/// `library-sync-offer-clicks` (the offer at the foot) and it presses each
/// control through the accessibility action a screen reader uses, which runs
/// the same action a tap does, checks what the screen shows after, prints a
/// line for each step and quits. Android's LibraryScreenTest clicks the same.
@MainActor
enum SyncClicks {
    private static var failed = 0

    static func check(_ what: String, _ holds: Bool) {
        if !holds { failed += 1 }
        print("\(holds ? "ok  " : "FAIL") \(what)")
    }

    /// Where the offer scene keeps its choices: its own defaults, emptied first, so the device's are never touched.
    static let offerDefaults: UserDefaults = {
        let name = "app.bansho.sync-clicks"
        let defaults = UserDefaults(suiteName: name) ?? .standard
        defaults.removePersistentDomain(forName: name)
        return defaults
    }()

    static func run(_ scene: String) async -> Never {
        try? await Task.sleep(for: .milliseconds(1200))
        if scene == "library-sync-clicks" {
            await connected()
        } else {
            await offer()
        }
        finish("sync clicks")
    }

    static func finish(_ name: String) -> Never {
        print(failed == 0 ? "\(name): all passed" : "\(name): \(failed) failed")
        exit(failed == 0 ? 0 : 1)
    }

    private static func connected() async {
        check("the mark at the top says how sync stands", shows("Sync: Synced 5 minutes ago") && !shows(S.syncMenu))
        await press(S.libraryOptions)
        check("the library's menu offers Sync", shows(S.syncMenu))
        await press(S.syncMenu)
        check("Sync in the menu opens the Sync dialog", shows("student@gmail.com") && shows("Synced 5 minutes ago"))
        check("with nothing waiting there is nothing to try again", !shows(S.syncTryAgain) && !shows(S.syncSendNow))
        await press(S.syncDisconnect)
        check("Disconnect asks first", shows(S.syncStopTitle) && !shows("student@gmail.com"))
        await press(S.actionCancel)
        check("and its Cancel goes back to the Sync dialog", shows("student@gmail.com") && !shows(S.syncStopTitle))
        await press(S.actionDone)
        check("Done closes it", !shows("student@gmail.com"))
        await press("Sync: Synced 5 minutes ago")
        check("the mark at the top opens it too", shows("student@gmail.com"))
        await press(S.syncDisconnect)
        await press(S.syncDisconnect)
        check("Disconnect in the question closes both", !shows(S.syncStopTitle) && !shows("student@gmail.com"))
    }

    private static func offer() async {
        check("a few notebooks bring the offer", shows(S.syncOfferKeepTitle) && shows(S.syncContinueWithGoogle))
        check("in the create button's place", !shows(S.libraryCreate))
        await press(S.actionNotNow)
        check("Not now puts it away", !shows(S.syncOfferKeepTitle))
        check("and the create button is back", shows(S.libraryCreate))
        check("on this device, under Android's name", offerDefaults.bool(forKey: "sync_suggestion_dismissed"))
        let later = SyncOfferChoices(defaults: offerDefaults)
        let shelf = LibraryShelf(loading: false, liveNotebooks: 12)
        check("and it stays put away the next time the library opens", shelf.syncOffer(connected: false, choices: later) == nil)
        check("the empty library's offer is put away on its own", !later.driveOfferDismissed)
        offerDefaults.removePersistentDomain(forName: "app.bansho.sync-clicks")
    }

    // MARK: The screen, as a screen reader sees it

    static func press(_ label: String) async {
        guard let element = find(label) else {
            check("found \"\(label)\" to press", false)
            return
        }
        _ = element.accessibilityActivate()
        try? await Task.sleep(for: .milliseconds(700))
    }

    static func shows(_ label: String) -> Bool { find(label) != nil }

    /// Where the thing with this name is, on the screen.
    static func place(_ label: String) -> CGRect? { find(label)?.accessibilityFrame }

    private static func find(_ label: String) -> NSObject? {
        let windows = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.flatMap(\.windows)
        for window in windows {
            if let found = search(window, label, depth: 0) { return found }
        }
        return nil
    }

    private static func search(_ object: NSObject, _ label: String, depth: Int) -> NSObject? {
        guard depth < 80 else { return nil }
        if object.isAccessibilityElement, object.accessibilityLabel == label { return object }
        let count = object.accessibilityElementCount()
        if count != NSNotFound, count > 0 {
            for index in 0..<count {
                if let child = object.accessibilityElement(at: index) as? NSObject, let found = search(child, label, depth: depth + 1) {
                    return found
                }
            }
        } else if let children = object.accessibilityElements as? [NSObject] {
            for child in children {
                if let found = search(child, label, depth: depth + 1) { return found }
            }
        }
        if let view = object as? UIView {
            for sub in view.subviews {
                if let found = search(sub, label, depth: depth + 1) { return found }
            }
        }
        return nil
    }
}
#endif
