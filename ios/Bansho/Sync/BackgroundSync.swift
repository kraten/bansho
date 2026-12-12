import BackgroundTasks
import BanshoSync
import Foundation

/// Syncs while Bansho is not on screen, when iOS lets it: now and then what
/// other devices sent, so a notebook is already up to date when it is
/// opened. Android's `SyncWorker`. Scheduled only while an account is
/// connected; iOS decides when it actually runs.
@MainActor
enum BackgroundSync {
    static let identifier = "app.bansho.sync"

    /// Every few hours at the earliest, as Android's periodic work.
    private static let every: TimeInterval = 3 * 60 * 60

    private static var permitted: Bool {
        (Bundle.main.object(forInfoDictionaryKey: "BGTaskSchedulerPermittedIdentifiers") as? [String])?.contains(identifier) ?? false
    }

    /// Tells iOS what to run. Must be done before the app finishes launching.
    static func register() {
        guard permitted else { return }
        BGTaskScheduler.shared.register(forTaskWithIdentifier: identifier, using: nil) { task in
            guard let refresh = task as? BGAppRefreshTask else {
                task.setTaskCompleted(success: false)
                return
            }
            Task { @MainActor in run(refresh) }
        }
    }

    private static func run(_ task: BGAppRefreshTask) {
        schedule()
        let work = Task { @MainActor in
            let done = await CloudSync.shared.syncInBackground()
            task.setTaskCompleted(success: done)
        }
        task.expirationHandler = { work.cancel() }
    }

    static func schedule() {
        guard permitted else { return }
        let request = BGAppRefreshTaskRequest(identifier: identifier)
        request.earliestBeginDate = Date(timeIntervalSinceNow: every)
        try? BGTaskScheduler.shared.submit(request)
    }

    static func cancel() {
        guard permitted else { return }
        BGTaskScheduler.shared.cancel(taskRequestWithIdentifier: identifier)
    }
}

/// Google Drive, as the sync runner reaches it.
extension GoogleDrive: DriveConnector {
    func connect() async -> DriveConnection {
        switch await begin() {
        case let .connected(account): .connected(account: account)
        case .cancelled: .cancelled
        case let .failed(reason): .failed(reason)
        }
    }

    func store(account: String) -> RemoteStore {
        let drive: DriveStore = store(account: account)
        return drive
    }
}
