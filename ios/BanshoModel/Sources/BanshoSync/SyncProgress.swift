/// How far a sync has got, for whoever is watching. Android's `Progress`.
public struct SyncProgress: Equatable, Sendable {
    public enum Phase: Equatable, Sendable {
        case looking, bringingIn, fetchingFiles, sendingFiles, sending, tidying
    }

    public var phase: Phase
    public var done: Int
    public var total: Int

    public init(_ phase: Phase, done: Int = 0, total: Int = 0) {
        self.phase = phase
        self.done = done
        self.total = total
    }
}
