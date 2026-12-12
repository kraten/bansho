/// Where a selection goes in the stack of what is on a page. The same as Android's `Arrange`.
public enum Arrange: Sendable, CaseIterable {
    /// Above everything.
    case toFront
    /// Above the next thing above it that it overlaps.
    case forward
    /// Below the next thing below it that it overlaps.
    case backward
    /// Below everything.
    case toBack
}

/// Stacking on a page. Everything on a page has a stacking value,
/// ``PageElement/z``, and is drawn from the lowest up; ties go by id. Moving
/// things in the stack changes their values, and as few others as it can.
/// The same as Android's `Layers`.
public enum Layers {
    /// The gap left between stacking values that are made afresh: a millisecond's worth, as new ink gets.
    public static let step: Int64 = 1 << 16

    /// The new stacking values after `selected` is moved by `action`.
    ///
    /// The selection moves as one block, keeping its own order. Forward and
    /// backward step past the nearest thing that overlaps it, not past
    /// whatever happens to be next in the stack, so on a page of many strokes
    /// the step is always one that can be seen. With nothing overlapping in
    /// that direction, it goes all the way.
    ///
    /// - Parameter elements: everything on the page, lowest first.
    /// - Returns: the new value of each element whose value changes; empty when nothing moves.
    public static func arrange(_ elements: [PageElement], selected: Set<String>, action: Arrange) -> [String: Int64] {
        let chosen = elements.filter { selected.contains($0.id) }
        if chosen.isEmpty || chosen.count == elements.count { return [:] }
        let rest = elements.filter { !selected.contains($0.id) }
        var area = Bounds.empty
        for element in chosen { area = area.union(element.bounds) }

        // Where the block goes: before rest[at].
        let at: Int
        switch action {
        case .toFront:
            at = rest.count
        case .toBack:
            at = 0
        case .forward:
            let top = elements.lastIndex { selected.contains($0.id) }!
            let over = elements[(top + 1)...].first { $0.bounds.intersects(area) }
            at = over.flatMap { found in rest.firstIndex { $0 == found } }.map { $0 + 1 } ?? rest.count
        case .backward:
            let bottom = elements.firstIndex { selected.contains($0.id) }!
            let under = elements[..<bottom].last { $0.bounds.intersects(area) }
            at = under.flatMap { found in rest.firstIndex { $0 == found } } ?? 0
        }
        let order = Array(rest[..<at]) + chosen + Array(rest[at...])
        if order.indices.allSatisfy({ order[$0].id == elements[$0].id }) { return [:] }

        let k = Int64(chosen.count)
        let below = at - 1 >= 0 && at - 1 < rest.count ? rest[at - 1].z : nil
        let above = at < rest.count ? rest[at].z : nil
        var fresh: [Int64]?
        switch (below, above) {
        case (nil, nil):
            fresh = nil
        case let (below?, nil):
            fresh = (0..<k).map { below &+ step &* ($0 + 1) }
        case let (nil, above?):
            fresh = (0..<k).map { above &- step &* (k - $0) }
        case let (below?, above?):
            // Room between the two neighbours: spread the block evenly in it.
            if above &- below > k {
                let gap = (above &- below) / (k + 1)
                fresh = (0..<k).map { below &+ gap &* ($0 + 1) }
            }
        }
        if let fresh {
            var out: [String: Int64] = [:]
            for (i, element) in chosen.enumerated() { out[element.id] = fresh[i] }
            return out
        }

        // No room (neighbours that share a value, as the pieces of an erased stroke do): number the page afresh.
        let base = elements.map(\.z).min()!
        var out: [String: Int64] = [:]
        for (index, element) in order.enumerated() {
            let z = base &+ step &* Int64(index)
            if z != element.z { out[element.id] = z }
        }
        return out
    }
}
