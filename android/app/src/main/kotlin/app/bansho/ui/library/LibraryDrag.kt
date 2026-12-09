package app.bansho.ui.library

import android.graphics.BlurMaskFilter
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.PinnableContainer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.dp
import app.bansho.data.NotebookSummary
import app.bansho.model.Folder
import kotlin.math.max
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.pow

/*
 * Carrying notebooks and folders into folders.
 *
 * A card is picked up by holding it. It lifts off the shelf, a little larger,
 * tilted, with a shadow under it, and leaves a dashed outline where it stood.
 * It follows the finger and leans the way it is moved. Over a folder that can
 * take it, the folder opens its mouth and the card draws in; let go there and
 * the card dives into the folder, which gulps it, and the shelf closes up
 * behind it. Let go anywhere else and it flies back to its place. Held and let
 * go without moving, the card settles and its menu opens instead.
 *
 * Every folder card on the shelf takes things, and so does every folder named
 * in the trail at the head of the shelf, the top of the library included.
 */

/** What can be carried: a notebook or a folder, as it was when it was picked up. */
internal sealed interface Carried {
    /** Its key on the shelf. */
    val key: String

    /** The folder it is in now, or null at the top of the library. */
    val from: String?

    val name: String

    data class Notebook(val item: NotebookSummary) : Carried {
        override val key get() = "n-${item.notebook.id}"
        override val from get() = item.notebook.folderId
        override val name get() = item.notebook.title
    }

    data class Folder(val item: FolderItem) : Carried {
        override val key get() = "f-${item.folder.id}"
        override val from get() = item.folder.parentId
        override val name get() = item.folder.name
    }
}

/** Where a carried thing goes: a folder, or with a null [folderId] the top of the library. */
internal class DropTarget(val folderId: String?, val bounds: Rect)

private class Place(val folderId: String?, val coordinates: LayoutCoordinates)

/** The steps of one carry. */
internal sealed interface CarryPhase {
    data object Idle : CarryPhase

    data object Carrying : CarryPhase

    /** Let go over [target]: on its way in. */
    data class Landing(val target: String) : CarryPhase

    /** Let go over nothing that takes it: on its way back to its place. */
    data object Returning : CarryPhase
}

/**
 * The state of the shelf while something is carried. One lives with the
 * library screen; every card, every target and the layer that draws the card
 * in flight share it.
 *
 * @param onDrop called the moment a carried thing is let go over a place that
 *   takes it, with that place: a folder id, or null for the top of the library.
 */
@Stable
internal class LibraryDrag(
    private val onDrop: (Carried, String?) -> Unit,
    private val haptic: (HapticFeedbackType) -> Unit,
) {
    var carried: Carried? by mutableStateOf(null)
        private set

    var phase: CarryPhase by mutableStateOf(CarryPhase.Idle)
        private set

    /** Where the finger is, on the screen. */
    var finger: Offset by mutableStateOf(Offset.Zero)
        private set

    /** How far the finger has gone from where it picked the card up, at the most. */
    var travelled: Float by mutableFloatStateOf(0f)
        private set

    /** How far the card wants to lean, in degrees, from how it was last moved sideways. */
    var leanTarget: Float by mutableFloatStateOf(0f)
        private set

    /** Counts the moves of the finger, so the lean can follow each one and settle when they stop. */
    var moves: Int by mutableIntStateOf(0)
        private set

    private var start: Offset = Offset.Zero

    /** The target under the finger that takes what is carried, by its key, or null. */
    var over: String? by mutableStateOf(null)
        private set

    /** Where on the card the finger took hold of it. */
    var grip: Offset = Offset.Zero
        private set

    /** The size of the card carried. */
    var cardSize: Size = Size.Zero
        private set

    /** Where the card's own place on the shelf is now: it moves if the shelf scrolls. */
    var home: Rect by mutableStateOf(Rect.Zero)

    /** The picture of the carried card, drawn by the card into this layer and by the flight layer from it. */
    var picture: GraphicsLayer? = null

    /** The screen everything is measured against. */
    var screen: LayoutCoordinates? = null

    /** How many times something has landed in each target, so a folder can gulp when it does. */
    val landings = mutableStateMapOf<String, Int>()

    private val targets = LinkedHashMap<String, Place>()
    private var excluded: Set<String> = emptySet()

    /** A card may be picked up only while nothing else is carried or still in flight. */
    val free: Boolean get() = phase == CarryPhase.Idle

    fun register(key: String, folderId: String?, coordinates: LayoutCoordinates) {
        targets[key] = Place(folderId, coordinates)
    }

    fun unregister(key: String) {
        targets.remove(key)
    }

    /** A target as it stands on the screen now, or null if it has gone. */
    fun target(key: String): DropTarget? {
        val place = targets[key] ?: return null
        if (!place.coordinates.isAttached) return null
        return DropTarget(place.folderId, visibleBounds(place.coordinates))
    }

    /** A place on the screen, from a place in [coordinates]. */
    fun toScreen(coordinates: LayoutCoordinates, local: Offset): Offset {
        val on = screen?.takeIf { it.isAttached } ?: return coordinates.localToRoot(local)
        return on.localPositionOf(coordinates, local)
    }

    /** What of [coordinates] can be seen, on the screen. */
    fun visibleBounds(coordinates: LayoutCoordinates): Rect {
        val on = screen?.takeIf { it.isAttached } ?: return coordinates.boundsInRootOrZero(clip = true)
        return on.localBoundingBoxOf(coordinates, clipBounds = true)
    }

    /** All of [coordinates], seen or not, on the screen. */
    fun wholeBounds(coordinates: LayoutCoordinates): Rect {
        val on = screen?.takeIf { it.isAttached } ?: return coordinates.boundsInRootOrZero(clip = false)
        return on.localBoundingBoxOf(coordinates, clipBounds = false)
    }

    /**
     * Picks a card up.
     *
     * @param inside every folder the carried thing could not go into: for a
     *   folder, itself and every folder inside it.
     */
    fun pickUp(what: Carried, bounds: Rect, finger: Offset, inside: Set<String>) {
        carried = what
        excluded = inside
        cardSize = bounds.size
        home = bounds
        grip = finger - bounds.topLeft
        this.finger = finger
        start = finger
        travelled = 0f
        leanTarget = 0f
        over = null
        phase = CarryPhase.Carrying
        haptic(HapticFeedbackType.LongPress)
    }

    fun moveTo(finger: Offset) {
        if (phase != CarryPhase.Carrying) return
        leanTarget = ((finger.x - this.finger.x) * 0.5f).coerceIn(-9f, 9f)
        this.finger = finger
        travelled = max(travelled, (finger - start).getDistance())
        moves++
        refreshOver()
    }

    /** Looks again at what lies under the finger: the shelf may have moved under a finger held still. */
    fun refreshOver() {
        if (phase != CarryPhase.Carrying) return
        val now = targets.keys.firstOrNull { key ->
            val target = target(key)
            target != null && target.bounds.contains(finger) && takes(target.folderId)
        }
        if (now != over) {
            if (now != null) haptic(HapticFeedbackType.SegmentTick)
            over = now
        }
    }

    /** Whether the thing carried can go into a place. */
    fun takes(folderId: String?): Boolean {
        val what = carried ?: return false
        return folderId != what.from && (folderId == null || folderId !in excluded)
    }

    /**
     * Lets go of the card.
     *
     * @param dropped true when the finger was lifted, false when the touch was
     *   taken away (by the system, say), which never drops anything anywhere.
     * @param moved whether the card was carried anywhere at all.
     */
    fun release(dropped: Boolean, moved: Boolean) {
        val what = carried ?: return
        if (phase != CarryPhase.Carrying) return
        val key = over
        val target = key?.let(::target)
        if (dropped && moved && key != null && target != null && takes(target.folderId)) {
            phase = CarryPhase.Landing(key)
            haptic(HapticFeedbackType.Confirm)
            onDrop(what, target.folderId)
        } else {
            phase = CarryPhase.Returning
        }
        over = null
    }

    /** The card in flight has arrived: in its folder, or back in its place. */
    fun finish() {
        val landed = phase as? CarryPhase.Landing
        if (landed != null) landings[landed.target] = (landings[landed.target] ?: 0) + 1
        carried = null
        phase = CarryPhase.Idle
        over = null
        excluded = emptySet()
    }
}

/** The key of a folder card as a target. */
internal fun folderTargetKey(folderId: String) = "folder:$folderId"

/** The key of a place in the trail as a target: a folder in it, or the top of the library. */
internal fun trailTargetKey(folderId: String?) = "trail:${folderId ?: "top"}"

/**
 * Makes what it is put on a place things can be dropped: a folder, or with a
 * null [folderId] the top of the library. It reports where it is on the screen
 * whenever that changes, and stops being a place when it leaves the screen.
 */
internal fun Modifier.dropTarget(drag: LibraryDrag, key: String, folderId: String?): Modifier =
    this then DropTargetElement(drag, key, folderId)

private data class DropTargetElement(
    val drag: LibraryDrag,
    val key: String,
    val folderId: String?,
) : ModifierNodeElement<DropTargetNode>() {
    override fun create() = DropTargetNode(drag, key, folderId)

    override fun update(node: DropTargetNode) {
        if (node.key != key) node.drag.unregister(node.key)
        node.drag = drag
        node.key = key
        node.folderId = folderId
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "dropTarget"
        properties["key"] = key
        properties["folderId"] = folderId
    }
}

private class DropTargetNode(
    var drag: LibraryDrag,
    var key: String,
    var folderId: String?,
) : Modifier.Node(), GlobalPositionAwareModifierNode {
    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        drag.register(key, folderId, coordinates)
        drag.refreshOver()
    }

    override fun onDetach() {
        drag.unregister(key)
    }
}

/**
 * The gesture that carries a card: hold it to pick it up, move, let go.
 * Lifted without having moved, [onHeldStill] is called instead of anything
 * being dropped.
 *
 * It must sit inside the card's own click handling, so that it hears the
 * finger first and can take the finger away from a click once it has carried
 * the card.
 */
internal suspend fun PointerInputScope.carryGesture(
    drag: LibraryDrag,
    what: () -> Carried,
    inside: () -> Set<String>,
    coordinates: () -> LayoutCoordinates?,
    pinnable: PinnableContainer?,
    onHeldStill: () -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val held = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
    val card = coordinates() ?: return@awaitEachGesture
    if (!drag.free) return@awaitEachGesture
    val start = drag.toScreen(card, held.position)
    // Kept alive while it is carried, even if the shelf scrolls it out of sight.
    val pin = pinnable?.pin()
    drag.pickUp(what(), drag.wholeBounds(card), start, inside())
    var farthest = 0f
    var lifted = false
    try {
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == held.id } ?: break
            val place = coordinates()?.let { drag.toScreen(it, change.position) } ?: break
            farthest = max(farthest, (place - start).getDistance())
            change.consume()
            if (change.changedToUpIgnoreConsumed()) {
                lifted = true
                break
            }
            drag.moveTo(place)
        }
    } finally {
        pin?.release()
        val moved = farthest > viewConfiguration.touchSlop
        drag.release(dropped = lifted, moved = moved)
        if (lifted && !moved) onHeldStill()
    }
}

/** How the card in flight stands at any moment. */
private class Pose(val topLeft: Offset, val scale: Float, val tilt: Float, val shadow: Float, val alpha: Float)

/**
 * The card in flight, drawn over everything on the library screen: from where
 * it was picked up, with the finger, and into a folder or back home.
 */
@Composable
internal fun CarriedCardLayer(drag: LibraryDrag) {
    val lift = remember { Animatable(0f) }
    val aim = remember { Animatable(0f) }
    val fly = remember { Animatable(0f) }
    val lean = remember { Animatable(0f) }
    // Where the flight began: the pose at the moment the card was let go.
    var from by remember { mutableStateOf<Pose?>(null) }

    fun carryingPose(): Pose {
        val scale = 1f + 0.05f * lift.value - 0.13f * aim.value
        val tilt = -1.6f * lift.value + lean.value
        return Pose(drag.finger - drag.grip, scale, tilt, lift.value, 1f)
    }

    val phase = drag.phase
    LaunchedEffect(phase) {
        when (phase) {
            CarryPhase.Idle -> {
                lift.snapTo(0f)
                aim.snapTo(0f)
                fly.snapTo(0f)
                lean.snapTo(0f)
                from = null
            }
            CarryPhase.Carrying -> {
                fly.snapTo(0f)
                from = null
                lift.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 420f))
            }
            is CarryPhase.Landing -> {
                from = carryingPose()
                fly.snapTo(0f)
                fly.animateTo(1f, tween(360, easing = FastOutSlowInEasing))
                drag.finish()
            }
            CarryPhase.Returning -> {
                from = carryingPose()
                fly.snapTo(0f)
                fly.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 380f))
                drag.finish()
            }
        }
    }
    val aiming = drag.over != null
    LaunchedEffect(aiming) { aim.animateTo(if (aiming) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = 500f)) }
    // The card leans the way it is moved, and comes upright again soon after the finger rests.
    LaunchedEffect(drag) {
        snapshotFlow { drag.moves }.collectLatest {
            if (drag.phase != CarryPhase.Carrying) {
                lean.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = 300f))
                return@collectLatest
            }
            lean.animateTo(drag.leanTarget, spring(dampingRatio = 0.8f, stiffness = 600f))
            delay(70)
            lean.animateTo(0f, spring(dampingRatio = 0.55f, stiffness = 220f))
        }
    }

    Spacer(
        Modifier.fillMaxSize().drawBehind {
            val picture = drag.picture ?: return@drawBehind
            if (drag.carried == null) return@drawBehind
            val pose = when (val now = drag.phase) {
                CarryPhase.Idle -> return@drawBehind
                CarryPhase.Carrying -> carryingPose()
                is CarryPhase.Landing -> {
                    val start = from ?: carryingPose()
                    val target = drag.target(now.target)?.bounds
                    val t = fly.value
                    // Into the folder's mouth: a little below the middle of its card.
                    val mouth = target?.let { Offset(it.center.x, it.top + it.height * 0.62f) }
                        ?: (start.topLeft + drag.cardSize.center)
                    val end = mouth - drag.cardSize.center
                    Pose(
                        topLeft = lerp(start.topLeft, end, t),
                        scale = start.scale + (0.16f - start.scale) * t,
                        tilt = start.tilt * (1f - t),
                        shadow = start.shadow * (1f - t),
                        alpha = 1f - t.pow(2.2f),
                    )
                }
                CarryPhase.Returning -> {
                    val start = from ?: carryingPose()
                    val t = fly.value
                    Pose(
                        topLeft = lerp(start.topLeft, drag.home.topLeft, t),
                        scale = start.scale + (1f - start.scale) * t,
                        tilt = start.tilt * (1f - t),
                        shadow = start.shadow * (1f - t).coerceAtLeast(0f),
                        alpha = 1f,
                    )
                }
            }
            drawCarried(picture, drag.cardSize, pose)
        },
    )
}

private val CardRadius = 16.dp

private fun DrawScope.drawCarried(picture: GraphicsLayer, size: Size, pose: Pose) {
    val middle = size.center
    translate(pose.topLeft.x, pose.topLeft.y) {
        rotate(pose.tilt, pivot = middle) {
            scale(pose.scale, pivot = middle) {
                if (pose.shadow > 0.01f) {
                    // One shadow, cast straight down and tight, deeper the higher the card is lifted.
                    drawIntoCanvas { canvas ->
                        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                        val strength = (0.22f * pose.shadow * pose.alpha).coerceIn(0f, 1f)
                        paint.color = android.graphics.Color.argb((strength * 255).toInt(), 16, 24, 40)
                        paint.maskFilter = BlurMaskFilter(
                            (8.dp.toPx() + 10.dp.toPx() * pose.shadow),
                            BlurMaskFilter.Blur.NORMAL,
                        )
                        val drop = 3.dp.toPx() + 9.dp.toPx() * pose.shadow
                        val radius = CardRadius.toPx()
                        canvas.nativeCanvas.drawRoundRect(
                            4.dp.toPx(),
                            drop,
                            size.width - 4.dp.toPx(),
                            size.height + drop,
                            radius,
                            radius,
                            paint,
                        )
                    }
                }
                picture.alpha = pose.alpha
                drawLayer(picture)
            }
        }
    }
}

private fun LayoutCoordinates.boundsInRootOrZero(clip: Boolean): Rect {
    if (!isAttached) return Rect.Zero
    if (clip) return boundsInRoot()
    val topLeft = localToRoot(Offset.Zero)
    return Rect(topLeft, Size(size.width.toFloat(), size.height.toFloat()))
}

/** Every folder a carried thing could not go into, worked out from the whole library's folders. */
internal fun foldersClosedTo(what: Carried, folders: List<Folder>): Set<String> = when (what) {
    is Carried.Notebook -> emptySet()
    is Carried.Folder -> folderAndInside(folders, what.item.folder.id)
}
