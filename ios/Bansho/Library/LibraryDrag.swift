import SwiftUI
import UIKit

// Carrying notebooks and folders into folders, as Android's
// ui/library/LibraryDrag.kt does it.
//
// A card is picked up by holding it. It lifts off the shelf, a little larger,
// tilted, with a shadow under it, and leaves a dashed outline where it stood.
// It follows the finger and leans the way it is moved. Over a folder that can
// take it, the folder opens its mouth and the card draws in; let go there and
// the card dives into the folder, which gulps it, and the shelf closes up
// behind it. Let go anywhere else and it flies back to its place. Held and let
// go without moving, the card settles and its menu opens instead.
//
// Every folder card on the shelf takes things, and so does every folder named
// in the trail at the head of the shelf, the top of the library included.

/// What can be carried: a notebook or a folder, as it was when it was picked up.
enum Carried: Equatable {
    case notebook(NotebookSummary)
    case folder(FolderItem)

    /// Its key on the shelf.
    var key: String {
        switch self {
        case .notebook(let item): "n-\(item.id)"
        case .folder(let item): "f-\(item.id)"
        }
    }

    /// The folder it is in now, or nil at the top of the library.
    var from: String? {
        switch self {
        case .notebook(let item): item.notebook.folderId
        case .folder(let item): item.folder.parentId
        }
    }
}

/// The steps of one carry.
enum CarryPhase: Equatable {
    case idle
    case carrying
    /// Let go over the target with this key: on its way in.
    case landing(String)
    /// Let go over nothing that takes it: on its way back to its place.
    case returning
}

/// How the card in flight stands at a moment.
struct CarryPose: Equatable {
    var topLeft: CGPoint
    var scale: CGFloat
    var tilt: CGFloat
    var shadow: CGFloat
    var alpha: CGFloat
}

/// The key of a folder card as a target.
func folderTargetKey(_ folderId: String) -> String { "folder:\(folderId)" }

/// The key of a place in the trail as a target: a folder in it, or the top of the library.
func trailTargetKey(_ folderId: String?) -> String { "trail:\(folderId ?? "top")" }

/// The state of the shelf while something is carried. One lives with the
/// library screen; every card, every target and the layer that draws the card
/// in flight share it.
@MainActor
@Observable
final class LibraryDrag {
    private(set) var carried: Carried?
    private(set) var phase: CarryPhase = .idle
    /// Where the finger is, in the library's space.
    private(set) var finger: CGPoint = .zero
    /// How far the finger has gone from where it picked the card up, at the most.
    private(set) var travelled: CGFloat = 0
    /// The target under the finger that takes what is carried, by its key, or nil.
    private(set) var over: String?
    /// Where on the card the finger took hold of it.
    private(set) var grip: CGSize = .zero
    /// The size of the card carried.
    private(set) var cardSize: CGSize = .zero
    /// Where the card's own place on the shelf is now: it moves if the shelf scrolls.
    var home: CGRect = .zero
    /// How many times something has landed in each target, so a folder can gulp when it does.
    private(set) var landings: [String: Int] = [:]

    /// How far the card is lifted, 0 to 1, how far it shrinks toward a folder it is over, and how far it leans.
    private(set) var lift: CGFloat = 0
    private(set) var aim: CGFloat = 0
    private(set) var lean: CGFloat = 0
    /// How far the card in flight has gone, 0 to 1, from `flightStart`.
    private(set) var fly: CGFloat = 0
    private(set) var flightStart: CarryPose?

    /// The part of the screen the shelf can be seen in, in the library's space.
    @ObservationIgnored var shelfArea: CGRect = .zero
    /// Where each card that can be carried stands, by its key.
    @ObservationIgnored var cardFrames: [String: CGRect] = [:]

    @ObservationIgnored private var targets: [String: (folderId: String?, frame: CGRect, clipped: Bool)] = [:]
    @ObservationIgnored private var order: [String] = []
    @ObservationIgnored private var excluded: Set<String> = []
    @ObservationIgnored private var start: CGPoint = .zero
    @ObservationIgnored private var settle: Task<Void, Never>?
    @ObservationIgnored private var tapsSwallowedUntil = Date.distantPast
    /// Called the moment a carried thing is let go over a place that takes
    /// it, with that place: a folder id, or nil for the top of the library.
    @ObservationIgnored var onDrop: (Carried, String?) -> Void = { _, _ in }
    @ObservationIgnored private let haptics = UIImpactFeedbackGenerator(style: .medium)
    @ObservationIgnored private let ticks = UISelectionFeedbackGenerator()
    @ObservationIgnored private let confirms = UINotificationFeedbackGenerator()

    /// A card may be picked up only while nothing else is carried or still in flight.
    var free: Bool { phase == .idle }

    /// True for a moment after a card is let go, so the touch that carried it is not also taken as a tap.
    var swallowsTap: Bool { phase != .idle || Date() < tapsSwallowedUntil }

    /// Notes where a place things can be dropped on is. Folder cards on the
    /// shelf are `clipped`: only what of them the shelf shows takes a card.
    func register(_ key: String, folderId: String?, frame: CGRect, clipped: Bool) {
        if targets[key] == nil { order.append(key) }
        targets[key] = (folderId, frame, clipped)
        refreshOver()
    }

    func unregister(_ key: String) {
        targets[key] = nil
        order.removeAll { $0 == key }
    }

    /// A target as it stands on the screen now, or nil if it has gone.
    func target(_ key: String) -> (folderId: String?, frame: CGRect)? {
        guard let place = targets[key] else { return nil }
        let frame = place.clipped && !shelfArea.isEmpty ? place.frame.intersection(shelfArea) : place.frame
        return frame.isNull || frame.isEmpty ? nil : (place.folderId, frame)
    }

    /// Picks a card up.
    ///
    /// - Parameter inside: every folder the carried thing could not go into:
    ///   for a folder, itself and every folder inside it.
    func pickUp(_ what: Carried, bounds: CGRect, finger: CGPoint, inside: Set<String>) {
        settle?.cancel()
        carried = what
        excluded = inside
        cardSize = bounds.size
        home = bounds
        grip = CGSize(width: finger.x - bounds.minX, height: finger.y - bounds.minY)
        self.finger = finger
        start = finger
        travelled = 0
        over = nil
        aim = 0
        lean = 0
        fly = 0
        flightStart = nil
        phase = .carrying
        haptics.impactOccurred()
        withAnimation(composeSpring(0.55, 420)) { lift = 1 }
    }

    func moveTo(_ finger: CGPoint) {
        guard phase == .carrying else { return }
        // The card leans the way it is moved, and comes upright again soon after the finger rests.
        let leanTarget = min(max((finger.x - self.finger.x) * 0.5, -9), 9)
        self.finger = finger
        travelled = max(travelled, hypot(finger.x - start.x, finger.y - start.y))
        refreshOver()
        settle?.cancel()
        withAnimation(composeSpring(0.8, 600)) { lean = leanTarget }
        settle = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(70))
            guard !Task.isCancelled, let self else { return }
            withAnimation(composeSpring(0.55, 220)) { self.lean = 0 }
        }
    }

    /// Looks again at what lies under the finger: the shelf may have moved under a finger held still.
    func refreshOver() {
        guard phase == .carrying else { return }
        let now = order.first { key in
            guard let target = target(key) else { return false }
            return target.frame.contains(finger) && takes(target.folderId)
        }
        guard now != over else { return }
        if now != nil { ticks.selectionChanged() }
        over = now
        withAnimation(composeSpring(0.7, 500)) { aim = now == nil ? 0 : 1 }
    }

    /// Whether the thing carried can go into a place.
    func takes(_ folderId: String?) -> Bool {
        guard let what = carried else { return false }
        return folderId != what.from && (folderId.map { !excluded.contains($0) } ?? true)
    }

    /// The pose of the card while it is carried.
    var carryingPose: CarryPose {
        CarryPose(
            topLeft: CGPoint(x: finger.x - grip.width, y: finger.y - grip.height),
            scale: 1 + 0.05 * lift - 0.13 * aim,
            tilt: -1.6 * lift + lean,
            shadow: lift,
            alpha: 1
        )
    }

    /// Lets go of the card.
    ///
    /// - Parameters:
    ///   - dropped: true when the finger was lifted, false when the touch was
    ///     taken away (by the system, say), which never drops anything anywhere.
    ///   - moved: whether the card was carried anywhere at all.
    func release(dropped: Bool, moved: Bool) {
        guard let what = carried, phase == .carrying else { return }
        settle?.cancel()
        tapsSwallowedUntil = Date().addingTimeInterval(0.35)
        flightStart = carryingPose
        fly = 0
        if dropped, moved, let key = over, let target = target(key), takes(target.folderId) {
            phase = .landing(key)
            confirms.notificationOccurred(.success)
            onDrop(what, target.folderId)
            withAnimation(fastOutSlowIn(360), completionCriteria: .logicallyComplete) { fly = 1 } completion: { [weak self] in
                self?.finish()
            }
        } else {
            phase = .returning
            withAnimation(composeSpring(0.78, 380), completionCriteria: .logicallyComplete) { fly = 1 } completion: { [weak self] in
                self?.finish()
            }
        }
        over = nil
    }

    /// The card in flight has arrived: in its folder, or back in its place.
    func finish() {
        if case .landing(let key) = phase { landings[key, default: 0] += 1 }
        carried = nil
        phase = .idle
        over = nil
        excluded = []
        lift = 0
        aim = 0
        lean = 0
        fly = 0
        flightStart = nil
    }

    #if DEBUG
    /// Holds a card mid-carry for a picture of the screen: picked up at the
    /// middle of `bounds` and carried to `finger`, leaning as it goes.
    func hold(_ what: Carried, bounds: CGRect, at finger: CGPoint, lean: CGFloat) {
        carried = what
        cardSize = bounds.size
        home = bounds
        grip = CGSize(width: bounds.width / 2, height: bounds.height / 2)
        start = CGPoint(x: bounds.midX, y: bounds.midY)
        self.finger = finger
        travelled = hypot(finger.x - start.x, finger.y - start.y)
        phase = .carrying
        lift = 1
        self.lean = lean
        let now = order.first { key in
            guard let target = target(key) else { return false }
            return target.frame.contains(finger) && takes(target.folderId)
        }
        over = now
        aim = now == nil ? 0 : 1
    }
    #endif
}

/// The gesture that carries a card: hold it to pick it up, move, let go. A
/// UIKit long press, so the shelf still scrolls under a finger that moves
/// before the card is held, and stops once it is.
struct CarryGesture: UIGestureRecognizerRepresentable {
    let onBegin: (CGPoint) -> Void
    let onMove: (CGPoint) -> Void
    /// Called with true when the finger is lifted, false when the touch is taken away.
    let onEnd: (Bool) -> Void

    func makeUIGestureRecognizer(context: Context) -> UILongPressGestureRecognizer {
        let recognizer = UILongPressGestureRecognizer()
        // Android's long press: 400 milliseconds, and a finger that wanders less than its touch slop.
        recognizer.minimumPressDuration = 0.4
        recognizer.allowableMovement = 8
        return recognizer
    }

    func handleUIGestureRecognizerAction(_ recognizer: UILongPressGestureRecognizer, context: Context) {
        let point = context.converter.location(in: .named(librarySpace))
        switch recognizer.state {
        case .began: onBegin(point)
        case .changed: onMove(point)
        case .ended: onEnd(true)
        case .cancelled, .failed: onEnd(false)
        default: break
        }
    }
}

/// How a card can be carried: the library's shared carrying state, the card's
/// key on the shelf, and, asked for at the moment it is picked up, what it is
/// and the folders it could not go into.
struct CardCarry {
    let drag: LibraryDrag
    let what: () -> Carried
    let inside: () -> Set<String>
}

extension View {
    /// Makes this a place things can be dropped: a folder, or with a nil
    /// `folderId` the top of the library. It reports where it is whenever that
    /// changes, and stops being a place when it leaves the screen.
    func dropTarget(_ drag: LibraryDrag?, key: String, folderId: String?, clipped: Bool = false) -> some View {
        modifier(DropTargetModifier(drag: drag, key: key, folderId: folderId, clipped: clipped))
    }

    /// Lets a card be held and carried. `onHeldStill` is called when it is
    /// held and let go without being moved.
    func carriable(_ carry: CardCarry?, frame: CGRect, onHeldStill: @escaping () -> Void) -> some View {
        modifier(CarriableModifier(carry: carry, frame: frame, onHeldStill: onHeldStill))
    }
}

private struct DropTargetModifier: ViewModifier {
    let drag: LibraryDrag?
    let key: String
    let folderId: String?
    let clipped: Bool

    func body(content: Content) -> some View {
        if let drag {
            content
                .onGeometryChange(for: CGRect.self, of: { $0.frame(in: .named(librarySpace)) }) { frame in
                    drag.register(key, folderId: folderId, frame: frame, clipped: clipped)
                }
                .onDisappear { drag.unregister(key) }
        } else {
            content
        }
    }
}

private struct CarriableModifier: ViewModifier {
    let carry: CardCarry?
    let frame: CGRect
    let onHeldStill: () -> Void

    func body(content: Content) -> some View {
        if let carry {
            content.gesture(CarryGesture(
                onBegin: { point in
                    guard carry.drag.free, !frame.isEmpty else { return }
                    carry.drag.pickUp(carry.what(), bounds: frame, finger: point, inside: carry.inside())
                },
                onMove: { point in carry.drag.moveTo(point) },
                onEnd: { lifted in
                    let drag = carry.drag
                    guard drag.phase == .carrying else { return }
                    // Moved no further than a touch's slop: held still.
                    let moved = drag.travelled > 8
                    drag.release(dropped: lifted, moved: moved)
                    if lifted && !moved { onHeldStill() }
                }
            ))
        } else {
            content
        }
    }
}

/// The card in flight, drawn over everything on the library screen: from
/// where it was picked up, with the finger, and into a folder or back home.
struct CarriedCardLayer<Face: View>: View {
    let drag: LibraryDrag
    /// The card as it looks on the shelf, for what is carried.
    @ViewBuilder let face: (Carried) -> Face

    var body: some View {
        ZStack(alignment: .topLeading) {
            if let carried = drag.carried {
                face(carried)
                    .frame(width: drag.cardSize.width, height: drag.cardSize.height)
                    .modifier(CarriedPoseModifier(
                        drag: drag,
                        values: AnimatablePair(drag.fly, AnimatablePair(drag.lift, AnimatablePair(drag.aim, drag.lean)))
                    ))
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .allowsHitTesting(false)
    }
}

/// Stands the card in flight where it is at this moment of its carry or its flight.
private struct CarriedPoseModifier: ViewModifier, Animatable {
    let drag: LibraryDrag
    var values: AnimatablePair<CGFloat, AnimatablePair<CGFloat, AnimatablePair<CGFloat, CGFloat>>>

    nonisolated var animatableData: AnimatablePair<CGFloat, AnimatablePair<CGFloat, AnimatablePair<CGFloat, CGFloat>>> {
        get { values }
        set { values = newValue }
    }

    private var pose: CarryPose {
        let t = values.first
        let lift = values.second.first
        let aim = values.second.second.first
        let lean = values.second.second.second
        let carrying = CarryPose(
            topLeft: CGPoint(x: drag.finger.x - drag.grip.width, y: drag.finger.y - drag.grip.height),
            scale: 1 + 0.05 * lift - 0.13 * aim,
            tilt: -1.6 * lift + lean,
            shadow: lift,
            alpha: 1
        )
        let start = drag.flightStart ?? carrying
        let size = drag.cardSize
        switch drag.phase {
        case .idle, .carrying:
            return carrying
        case .landing(let key):
            // Into the folder's mouth: a little below the middle of its card.
            let mouth = drag.target(key).map { CGPoint(x: $0.frame.midX, y: $0.frame.minY + $0.frame.height * 0.62) }
                ?? CGPoint(x: start.topLeft.x + size.width / 2, y: start.topLeft.y + size.height / 2)
            let end = CGPoint(x: mouth.x - size.width / 2, y: mouth.y - size.height / 2)
            return CarryPose(
                topLeft: CGPoint(x: start.topLeft.x + (end.x - start.topLeft.x) * t, y: start.topLeft.y + (end.y - start.topLeft.y) * t),
                scale: start.scale + (0.16 - start.scale) * t,
                tilt: start.tilt * (1 - t),
                shadow: start.shadow * (1 - t),
                alpha: 1 - pow(max(0, t), 2.2)
            )
        case .returning:
            let home = drag.home.origin
            return CarryPose(
                topLeft: CGPoint(x: start.topLeft.x + (home.x - start.topLeft.x) * t, y: start.topLeft.y + (home.y - start.topLeft.y) * t),
                scale: start.scale + (1 - start.scale) * t,
                tilt: start.tilt * (1 - t),
                shadow: max(0, start.shadow * (1 - t)),
                alpha: 1
            )
        }
    }

    func body(content: Content) -> some View {
        let pose = pose
        content
            .opacity(pose.alpha)
            .background {
                if pose.shadow > 0.01 {
                    // One shadow, cast straight down and tight, deeper the higher the card is lifted.
                    RoundedRectangle(cornerRadius: Corners.card)
                        .fill(Color(.sRGB, red: 16 / 255, green: 24 / 255, blue: 40 / 255, opacity: min(1, 0.22 * pose.shadow * pose.alpha)))
                        .padding(.horizontal, 4)
                        .offset(y: 3 + 9 * pose.shadow)
                        .blur(radius: androidBlur(8 + 10 * pose.shadow))
                }
            }
            .scaleEffect(pose.scale)
            .rotationEffect(.degrees(pose.tilt))
            .offset(x: pose.topLeft.x, y: pose.topLeft.y)
    }
}

/// While a card is carried near the top or the foot of the shelf, the shelf
/// scrolls that way, faster the nearer the edge, so a card can be carried to a
/// folder out of sight. A card picked up near an edge has to be carried a
/// little way first, so the shelf never runs off on its own at the first touch.
struct ShelfAutoScroll: ViewModifier {
    let drag: LibraryDrag
    @Binding var position: ScrollPosition
    let offset: CGFloat
    let maxOffset: CGFloat

    func body(content: Content) -> some View {
        content.task(id: drag.phase == .carrying) {
            guard drag.phase == .carrying else { return }
            var at = offset
            while !Task.isCancelled, drag.phase == .carrying {
                try? await Task.sleep(for: .milliseconds(16))
                let view = drag.shelfArea
                let y = drag.finger.y
                let edge: CGFloat = 96
                let fastest: CGFloat = 18
                var speed: CGFloat = 0
                if view.isEmpty || drag.travelled < 24 {
                    speed = 0
                } else if y < view.minY + edge {
                    speed = -fastest * min(max((view.minY + edge - y) / edge, 0), 1)
                } else if y > view.maxY - edge {
                    speed = fastest * min(max((y - (view.maxY - edge)) / edge, 0), 1)
                }
                // Only this scrolls the shelf while a card is carried, so where it stands is known here.
                guard speed != 0 else { continue }
                let next = min(max(at + speed, 0), max(0, maxOffset))
                if next == at { continue }
                at = next
                position.scrollTo(y: next)
                drag.refreshOver()
            }
        }
    }
}
