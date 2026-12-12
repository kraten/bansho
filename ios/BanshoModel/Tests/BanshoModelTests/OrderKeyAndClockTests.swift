import Foundation
import Testing
@testable import BanshoModel

/// Android's `OrderKeyAndClockTest`, case for case.
@Suite("Order keys, clock, ids and undo")
struct OrderKeyAndClockTests {
    private func inOrder(_ keys: [String]) -> Bool {
        zip(keys, keys.dropFirst()).allSatisfy { $0.kCompare($1) <= 0 }
    }

    @Test("appending keeps keys short and ascending")
    func appending() throws {
        var key = OrderKey.first
        var keys = [key]
        for _ in 0..<2_000 {
            key = try OrderKey.after(key)
            keys.append(key)
        }
        #expect(inOrder(keys))
        #expect(Set(keys).count == keys.count)
        #expect(keys.map(\.count).max() == 4)
    }

    @Test("prepending keeps keys short and descending")
    func prepending() throws {
        var key = OrderKey.first
        var keys = [key]
        for _ in 0..<2_000 {
            key = try OrderKey.before(key)
            keys.append(key)
        }
        #expect(inOrder(keys.reversed()))
        #expect(keys.map(\.count).max() == 4)
    }

    @Test("between produces a key strictly inside the two neighbours")
    func betweenInside() throws {
        let a = OrderKey.first
        let b = try OrderKey.after(a)
        let mid = try OrderKey.between(a, b)
        #expect(OrderKey.compare(mid, a) > 0)
        #expect(OrderKey.compare(mid, b) < 0)
        #expect(OrderKey.isValid(mid))
    }

    @Test("repeated insertion at the same spot never runs out of room")
    func repeatedInsertion() throws {
        let low = OrderKey.first
        var high = try OrderKey.after(low)
        for _ in 0..<300 {
            let mid = try OrderKey.between(low, high)
            #expect(OrderKey.compare(mid, low) > 0)
            #expect(OrderKey.compare(mid, high) < 0)
            high = mid
        }
        var floor = low
        let ceiling = try OrderKey.after(low)
        for _ in 0..<300 {
            let mid = try OrderKey.between(floor, ceiling)
            #expect(OrderKey.compare(mid, floor) > 0)
            #expect(OrderKey.compare(mid, ceiling) < 0)
            floor = mid
        }
    }

    @Test("appending after an inserted key steps the counter instead of growing")
    func appendAfterInserted() throws {
        let a = OrderKey.first
        let inserted = try OrderKey.between(a, OrderKey.after(a))
        let next = try OrderKey.after(inserted)
        #expect(OrderKey.compare(next, inserted) > 0)
        #expect(next.count == 4)
    }

    @Test("open ended bounds work on both sides")
    func openEnded() throws {
        let first = try OrderKey.between(nil, nil)
        #expect(OrderKey.compare(try OrderKey.between(nil, first), first) < 0)
        #expect(OrderKey.compare(try OrderKey.between(first, nil), first) > 0)
        #expect(try OrderKey.after(nil) == OrderKey.first)
        #expect(try OrderKey.before(nil) == OrderKey.first)
    }

    @Test("between refuses bounds in the wrong order")
    func refusesWrongOrder() {
        #expect(throws: OrderKeyError.self) { try OrderKey.between("b", "a") }
        #expect(throws: OrderKeyError.self) { try OrderKey.between("a", "a") }
        #expect(throws: OrderKeyError.self) { try OrderKey.after("V0-0") }
    }

    @Test("validity only admits the key alphabet")
    func validity() {
        #expect(OrderKey.isValid("V000"))
        #expect(!OrderKey.isValid(""))
        #expect(!OrderKey.isValid("V0-0"))
    }

    @Test("the first key and its neighbours are Android's")
    func androidKeys() throws {
        #expect(OrderKey.first == "V000")
        #expect(try OrderKey.after(OrderKey.first) == "V001")
        #expect(try OrderKey.before(OrderKey.first) == "Uzzz")
        #expect(try OrderKey.between("V000", "V001") == "V000V")
        #expect(try OrderKey.after("zzzz") == "zzzzV")
        #expect(try OrderKey.before("0001") == "0000V")
    }

    @Test("clock stamps always increase even when time stands still")
    func clockStandsStill() {
        let clock = HlcClock(wallClock: { 1_000 })
        let stamps = (0..<1_000).map { _ in clock.tick() }
        #expect(zip(stamps, stamps.dropFirst()).allSatisfy { $0 < $1 })
        #expect(HlcClock.millisOf(stamps[0]) == 1_000)
    }

    @Test("clock survives the wall clock going backwards")
    func clockGoesBack() {
        final class Now: @unchecked Sendable { var value: Int64 = 5_000 }
        let now = Now()
        let clock = HlcClock(wallClock: { now.value })
        let before = clock.tick()
        now.value = 1_000
        let after = clock.tick()
        #expect(after > before)
    }

    @Test("clock moves past a stamp observed from another device")
    func clockObserves() {
        let clock = HlcClock(wallClock: { 1_000 })
        let remote = HlcClock.pack(9_000, 7)
        clock.observe(remote)
        #expect(clock.tick() > remote)
        #expect(clock.latest > remote)
    }

    @Test("clock resumes from a persisted stamp")
    func clockResumes() {
        let persisted = HlcClock.pack(50_000, 3)
        let clock = HlcClock(initial: persisted, wallClock: { 10 })
        #expect(clock.tick() > persisted)
    }

    @Test("stamp packing round trips and a full counter carries into time")
    func stampPacking() {
        let stamp = HlcClock.pack(123_456, 42)
        #expect(HlcClock.millisOf(stamp) == 123_456)
        #expect(HlcClock.counterOf(stamp) == 42)
        let clock = HlcClock(initial: HlcClock.pack(2_000, 0xFFFF), wallClock: { 0 })
        let next = clock.tick()
        #expect(HlcClock.millisOf(next) == 2_001)
        #expect(HlcClock.counterOf(next) == 0)
    }

    @Test("ids are version 7 uuids with the time up front")
    func idLayout() {
        let id = Ids.format(millis: 0x0123_4567_89AB, entropy: [UInt8](repeating: 0xFF, count: 16))
        #expect(id == "01234567-89ab-7fff-bfff-ffffffffffff")
        #expect(Ids.isValid(id))
    }

    @Test("generated ids are unique and sort by creation time")
    func idsUnique() {
        let early = Ids.next(nowMillis: 1_000_000)
        let late = Ids.next(nowMillis: 2_000_000)
        let many = (0..<5_000).map { _ in Ids.next() }
        #expect(early.kCompare(late) < 0)
        #expect(Set(many).count == many.count)
        #expect(many.allSatisfy(Ids.isValid))
    }

    @Test("id validation rejects malformed text")
    func idValidation() {
        #expect(!Ids.isValid("not-a-uuid"))
        #expect(!Ids.isValid("01234567-89AB-7fff-bfff-ffffffffffff"))
        #expect(!Ids.isValid("0123456789ab-7fff-bfff-ffffffffffff-ab"))
    }

    @Test("undo stack moves edits between the two sides")
    func undoMoves() {
        var stack = UndoStack<String>()
        stack.record("a")
        stack.record("b")
        #expect(stack.takeUndo() == "b")
        #expect(stack.canRedo)
        #expect(stack.takeRedo() == "b")
        #expect(stack.takeRedo() == nil)
        #expect(stack.takeUndo() == "b")
        #expect(stack.takeUndo() == "a")
        #expect(stack.takeUndo() == nil)
        #expect(!stack.canUndo)
    }

    @Test("recording a new edit discards the redo side")
    func recordDiscardsRedo() {
        var stack = UndoStack<String>()
        stack.record("a")
        _ = stack.takeUndo()
        stack.record("b")
        #expect(!stack.canRedo)
        #expect(stack.takeUndo() == "b")
    }

    @Test("undo stack forgets the oldest edits past its capacity")
    func undoCapacity() {
        var stack = UndoStack<Int>(capacity: 3)
        for i in 1...5 { stack.record(i) }
        #expect(stack.takeUndo() == 5)
        #expect(stack.takeUndo() == 4)
        #expect(stack.takeUndo() == 3)
        #expect(stack.takeUndo() == nil)
    }
}
