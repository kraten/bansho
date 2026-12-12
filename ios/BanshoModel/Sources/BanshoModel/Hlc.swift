import Foundation

/// Hybrid logical clock. The same as Android's `HlcClock`.
///
/// Every change to a row is stamped with a value from this clock. When two
/// devices edit the same row, the larger stamp wins. Unlike a plain wall
/// clock, the stamps a device issues never go backwards (even if its clock is
/// adjusted) and they always move past any stamp the device has already seen
/// from another device, so "later" keeps meaning later across the whole account.
///
/// A stamp packs 48 bits of Unix milliseconds and a 16-bit counter into one
/// positive `Int64`, so it sorts correctly as a plain number. Safe to share
/// between threads.
public final class HlcClock: @unchecked Sendable {
    private let lock = NSLock()
    private var last: Int64
    private let wallClock: @Sendable () -> Int64

    /// - Parameters:
    ///   - initial: the latest stamp persisted from before, or 0.
    ///   - wallClock: Unix milliseconds now.
    public init(initial: Int64 = 0, wallClock: @escaping @Sendable () -> Int64 = HlcClock.systemMillis) {
        last = initial
        self.wallClock = wallClock
    }

    /// The system's clock in Unix milliseconds.
    public static let systemMillis: @Sendable () -> Int64 = { Int64(Date().timeIntervalSince1970 * 1000) }

    /// The most recent stamp issued or observed. Persist this across launches.
    public var latest: Int64 {
        lock.lock()
        defer { lock.unlock() }
        return last
    }

    /// A new stamp, strictly greater than every stamp issued or observed so far.
    public func tick() -> Int64 {
        lock.lock()
        defer { lock.unlock() }
        let wall = min(max(wallClock(), 0), Self.maxMillis)
        let next = wall > Self.millisOf(last) ? Self.pack(wall, 0) : last + 1
        last = next
        return next
    }

    /// Folds in a stamp received from another device.
    public func observe(_ remote: Int64) {
        lock.lock()
        defer { lock.unlock() }
        last = max(last, remote)
    }

    private static let counterBits: Int64 = 16
    private static let counterMask: Int64 = (1 << counterBits) - 1
    private static let maxMillis: Int64 = (1 << 47) - 1

    public static func pack(_ millis: Int64, _ counter: Int) -> Int64 {
        (millis << counterBits) | (Int64(counter) & counterMask)
    }

    public static func millisOf(_ stamp: Int64) -> Int64 { Int64(bitPattern: UInt64(bitPattern: stamp) >> UInt64(counterBits)) }

    public static func counterOf(_ stamp: Int64) -> Int { Int(stamp & counterMask) }
}
