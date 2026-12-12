import Foundation

// Words only the iPhone and iPad app needs, in the same style as the strings
// made from Android's strings.xml (Strings.swift, which is generated and not
// edited by hand).

extension S {
    /// This copy of Bansho has no Google client id in its configuration, so it cannot connect.
    static var syncNotSetUp: String { String(localized: "sync_not_set_up", defaultValue: "Sync is not set up in this copy of Bansho.") }
}
