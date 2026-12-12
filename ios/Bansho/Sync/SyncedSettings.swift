import BanshoModel
import Foundation

/// The settings that sync, by their names in a sync store
/// (`docs/spec/sync-format.md`), over the values the app keeps in its user
/// defaults. Android's `SettingsStore.syncedValues`, `applySynced` and
/// `seedValues`.
///
/// Every change to one is told to the library, which stamps it and sends it;
/// what changed on another device is written back here. Appearance, the tool
/// in hand and whether a pen has been seen stay on each device.
@MainActor
enum SyncedSettings {
    /// Where the values live: the app's own defaults, or the snapshot runs' own.
    static var defaults: UserDefaults {
        #if DEBUG
        if Snapshot.scene != nil { return UserDefaults(suiteName: "bansho.snapshot") ?? .standard }
        #endif
        return .standard
    }

    /// Where changes are recorded; nil leaves them unrecorded (tests, snapshot runs).
    static var library: DeviceLibrary? = {
        #if DEBUG
        if Snapshot.scene != nil { return nil }
        #endif
        return DeviceLibrary.shared
    }()

    private static let lockedPrefix = "notebooks.locked."
    private static let lockedKey = "locked_notebooks"
    private static let maxIdLength = 64

    /// Sync names of the settings kept as text, and the key each is kept under.
    private static let texts: [String: String] = [
        "tools.pen": "pen",
        "tools.ballpoint": "ballpoint",
        "tools.highlighter": "highlighter",
        "tools.shape": "shape",
        "tools.arrow": "arrow",
        "tools.text": "text",
        "tools.textFont": "text_font",
        "tools.shapeLook": "shape_look",
        "tools.arrowLook": "arrow_look",
        "tools.arrowKind": "arrow_kind",
        "tools.eraserMode": "eraser_mode",
        "tools.fingers": "finger_mode",
        "notebooks.pageFlow": "page_flow",
        "library.sort": "library.sort",
        "library.newPaper": "library.paper.template",
        "library.newTone": "library.paper.tone",
    ]

    /// Those kept as whole numbers.
    private static let numbers: [String: String] = [
        "tools.shapeKind": "shape_kind",
        "tools.eraserSize": "eraser_size",
        "library.newCover": "library.cover",
    ]

    /// Those kept as true or false.
    private static let flags: [String: String] = [
        "library.newLandscape": "library.landscape",
        "library.newLetter": "library.letterSize",
    ]

    /// The value of every setting that syncs and has been set on this device, as text.
    static func values(_ d: UserDefaults = defaults) -> [String: String] {
        var out: [String: String] = [:]
        for (name, key) in texts {
            if let value = d.string(forKey: key) { out[name] = value }
        }
        for (name, key) in numbers {
            if let value = d.object(forKey: key) as? Int { out[name] = String(value) }
        }
        for (name, key) in flags {
            if let value = d.object(forKey: key) as? Bool { out[name] = value ? "true" : "false" }
        }
        for id in d.stringArray(forKey: lockedKey) ?? [] where (1...maxIdLength).contains(id.count) {
            out[lockedPrefix + id] = "true"
        }
        return out
    }

    /// Runs `change`, then records the settings that sync which it changed,
    /// nil meaning back to the default.
    static func recording(_ d: UserDefaults? = nil, _ change: () -> Void) {
        let store = d ?? defaults
        let before = values(store)
        change()
        let after = values(store)
        var changed: [String: String?] = [:]
        for name in Set(before.keys).union(after.keys) where before[name] != after[name] {
            changed[name] = .some(after[name])
        }
        if !changed.isEmpty, store === defaults { library?.recordSettings(changed) }
    }

    /// Takes in settings changed on another device, nil meaning back to the
    /// default. Nothing is sent back. A value that cannot be read is dropped,
    /// and reading falls back as ever.
    static func apply(_ changes: [String: String?], to d: UserDefaults = defaults) {
        for (name, value) in changes {
            if name.hasPrefix(lockedPrefix) {
                let id = String(name.dropFirst(lockedPrefix.count))
                guard (1...maxIdLength).contains(id.count) else { continue }
                var ids = Set(d.stringArray(forKey: lockedKey) ?? [])
                if value == "true" { ids.insert(id) } else { ids.remove(id) }
                d.set(ids.sorted(), forKey: lockedKey)
            } else if let key = texts[name] {
                if let value { d.set(value, forKey: key) } else { d.removeObject(forKey: key) }
            } else if let key = numbers[name] {
                if let value {
                    if let number = Int(value) { d.set(number, forKey: key) }
                } else {
                    d.removeObject(forKey: key)
                }
            } else if let key = flags[name] {
                if let value {
                    if value == "true" || value == "false" { d.set(value == "true", forKey: key) }
                } else {
                    d.removeObject(forKey: key)
                }
            }
        }
    }

    /// The settings this device chose before it synced: the ones that differ from the defaults.
    static func seedValues(_ d: UserDefaults = defaults) -> [String: String] {
        let fallback = defaultValues
        return values(d).filter { fallback[$0.key] != $0.value }
    }

    /// What every setting that syncs reads as when it was never set: such a value is never seeded.
    static var defaultValues: [String: String] {
        let suite = "bansho.synced-defaults"
        guard let scratch = UserDefaults(suiteName: suite) else { return [:] }
        scratch.removePersistentDomain(forName: suite)
        SettingsStore.writeTools(ToolState(), to: scratch)
        LibraryStore.writePrefs(LibraryPrefs(), to: scratch)
        scratch.set(PageFlow.vertical.rawValue, forKey: "page_flow")
        let out = values(scratch)
        scratch.removePersistentDomain(forName: suite)
        return out
    }
}
