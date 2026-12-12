import BanshoModel
import BanshoSync
import Foundation
import Observation

/// Where the library syncs to, if anywhere, and how that is going. Android's
/// `CloudSync`.
///
/// Nothing here goes online until the person connects an account. Once they
/// have, it syncs a few seconds after each change, every minute while the app
/// is on screen, when asked, and from the background when iOS lets it.
/// Pictures and PDFs move only on a connection that is not metered, unless
/// the person asked for the sync.
@MainActor
@Observable
final class CloudSync {
    enum Problem: Equatable, Sendable {
        /// Google wants the person to sign in again, or Bansho lost its access.
        case signIn
        /// No connection. Tried again later.
        case offline
        /// The person's Google storage is full.
        case full
        /// Another device synced with a newer Bansho, which this one must be updated to read.
        case update
        /// Something else failed. Tried again later.
        case failed
    }

    /// Why connecting an account did not work, until the person tries again.
    enum ConnectFailure: Equatable, Sendable {
        /// This copy of Bansho has no Google client id in its configuration: sync is not set up.
        case notSetUp
        /// Google does not know this copy of the app: its client id or bundle id is not registered.
        case notRegistered
        /// Google could not be reached.
        case offline
        /// Anything else Google refused.
        case refused
    }

    /// - account: the connected account, nil when none is.
    /// - waitingFiles: pictures and PDFs waiting for a connection that is not metered.
    /// - space: how full the account's storage is, when known.
    struct Status: Equatable, Sendable {
        var account: String?
        var syncing = false
        var progress: SyncProgress?
        /// When the last sync finished, in Unix milliseconds.
        var lastSync: Int64?
        var problem: Problem?
        var waitingFiles = 0
        var space: DriveSpace?

        var connected: Bool { account != nil }
    }

    private(set) var status = Status()
    /// True while the person is connecting an account.
    private(set) var connecting = false
    /// Why the last attempt to connect did not, until the person tries again.
    private(set) var connectFailure: ConnectFailure?

    /// The one the app runs.
    static let shared = CloudSync()

    init() {}

    /// A stand-in that only shows a status, for snapshot scenes and previews.
    init(preview status: Status, connecting: Bool = false, failure: ConnectFailure? = nil) {
        self.status = status
        self.connecting = connecting
        self.connectFailure = failure
    }

    /// Whether this copy of Bansho has a Google client id to sign in with.
    var isSetUp: Bool { false }

    /// Asks the person to sign in to Google and connects their Drive.
    func connect() {}

    /// Syncs now, pictures and PDFs included whatever the connection.
    func syncNow() {}

    /// Stops syncing. What is in the store stays there, and so does everything on this device.
    func disconnect() {}

    /// Forgets why the last attempt to connect failed.
    func dismissConnectFailure() {
        connectFailure = nil
    }
}
