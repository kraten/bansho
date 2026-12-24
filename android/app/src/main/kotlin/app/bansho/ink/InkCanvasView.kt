package app.bansho.ink

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.text.LineBreaker
import android.text.InputFilter
import android.text.InputType
import android.text.Layout
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.OverScroller
import androidx.core.graphics.withRotation
import androidx.core.graphics.withTranslation
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.brush.InputToolType
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import androidx.input.motionprediction.MotionEventPredictor
import app.bansho.editor.EditorSession
import app.bansho.editor.EraserMode
import app.bansho.editor.Tool
import app.bansho.editor.ToolState
import app.bansho.editor.VectorDrafts
import app.bansho.editor.WordsEdit
import app.bansho.editor.edited
import app.bansho.model.Affine
import app.bansho.model.Bounds
import app.bansho.model.BrushSpec
import app.bansho.model.BrushKind
import app.bansho.model.Ids
import app.bansho.model.ImageElement
import app.bansho.model.LineHead
import app.bansho.model.LineType
import app.bansho.model.StickerElement
import app.bansho.model.StrokeElement
import app.bansho.model.StrokePoints
import app.bansho.model.TableElement
import app.bansho.model.TextAlign
import app.bansho.model.TextElement
import app.bansho.model.TextFonts
import app.bansho.model.TextLook
import app.bansho.model.VectorElement
import app.bansho.model.VectorKind
import app.bansho.model.VectorStyle
import app.bansho.model.WebElement
import app.bansho.model.WebKind
import app.bansho.model.geometry.Arrange
import app.bansho.model.geometry.Eraser
import app.bansho.model.geometry.Lasso
import app.bansho.model.geometry.Layers
import app.bansho.model.geometry.LineEdits
import app.bansho.model.geometry.Shapes
import app.bansho.model.geometry.PictureEraser
import app.bansho.model.geometry.Sketcher
import app.bansho.model.Page
import app.bansho.R
import app.bansho.editor.Defaults
import app.bansho.model.geometry.Snaps
import app.bansho.model.geometry.ShapeInk
import app.bansho.model.layout.Camera
import app.bansho.model.layout.PageLayout
import app.bansho.model.layout.turnAfterSwipe
import app.bansho.settings.PageFlow
import app.bansho.stickers.StickerArt
import app.bansho.stickers.StickerShelf
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** What the editor chrome needs to know about a live selection. */
data class SelectionInfo(
    /** Selection box in this view's pixel coordinates. */
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val count: Int,
    /** False when nothing selected takes a colour: stickers that are pictures, not ink or line art. */
    val canRecolour: Boolean = true,
    /** How the shapes and lines among the selection look, or null when there are none. */
    val look: SelectionLook? = null,
    /** Where the selection leads, when all of it leads to the same place; null otherwise. */
    val link: String? = null,
    /** The table, when a table alone is selected. */
    val table: TableElement? = null,
    /** How the boxes of words among the selection are set, or null when there are none. */
    val words: SelectionWords? = null,
    /** True when a picture alone is selected: its background can be taken out. */
    val picture: Boolean = false,
)

/**
 * How the boxes of words in a selection are set, for the bar's controls: as
 * the first of them is, except for the font, which is null when they differ.
 */
data class SelectionWords(val font: String?, val fontSize: Float, val look: TextLook)

/**
 * The look of the shapes and lines selected: the first one's style, and
 * which options apply. A value the selected ones do not share is null.
 */
data class SelectionLook(
    val style: VectorStyle,
    val lines: Boolean,
    val boxes: Boolean,
    val roundable: Boolean,
    /** The kind of shape, when every one selected is a shape of the same kind. */
    val kind: VectorKind?,
    /** The kind of line, when every one selected is a line of the same kind. */
    val lineType: LineType?,
    val startHead: LineHead?,
    val endHead: LineHead?,
) {
    companion object {
        fun of(shapes: List<VectorElement>): SelectionLook? {
            if (shapes.isEmpty()) return null
            val lines = shapes.filter { it.kind == VectorKind.LINE }
            val boxes = shapes.filter { it.kind.isBox }
            return SelectionLook(
                style = shapes.first().style,
                lines = lines.isNotEmpty(),
                boxes = boxes.isNotEmpty(),
                roundable = boxes.any { it.kind != VectorKind.ELLIPSE },
                kind = boxes.map { it.kind }.distinct().singleOrNull()?.takeIf { lines.isEmpty() },
                lineType = lines.map { it.lineType }.distinct().singleOrNull()?.takeIf { boxes.isEmpty() },
                startHead = lines.map { it.startHead }.distinct().singleOrNull(),
                endHead = lines.map { it.endHead }.distinct().singleOrNull(),
            )
        }
    }
}

/**
 * The writing surface: a scrolling, zoomable stack of pages that turns pen,
 * finger and mouse input into ink.
 *
 * Two layers are stacked. The lower one draws finished content from cached
 * recordings. The upper one is the ink engine's low-latency view, which shows a
 * stroke while it is being written and hands it down the moment it is done.
 */
@SuppressLint("ViewConstructor")
internal class InkCanvasView(
    context: Context,
    private val session: EditorSession,
    private val pdfPages: PdfPageCache,
    private val stickers: StickerShelf,
) : FrameLayout(context), EditorSession.Listener {

    interface Callbacks {
        /** A stylus touched the page. Used to switch fingers to navigation. */
        fun onStylusUsed()

        /** The first visible page or the zoom changed. Zoom is relative to fit-width. */
        fun onViewportChanged(firstVisiblePage: Int, zoomPercent: Int)

        fun onSelectionChanged(selection: SelectionInfo?)

        fun onUndoGesture()

        fun onRedoGesture()

        /** A box of typed words opened, or closed. */
        fun onTextEditing(editing: Boolean) {}

        /**
         * A single tap that did nothing on the page: no ink, no selection, no
         * words. [onPage] says whether it landed on a page or beside the pages.
         */
        fun onTap(onPage: Boolean) {}

        /** Something that leads somewhere was tapped: a web address, or a page as `bansho://page/<id>`. */
        fun onOpenLink(link: String) {}

        /** A video card's play was tapped. */
        fun onPlayVideo(card: WebElement) {}

        /** The pen wrote beside a box of words while writing to type is off and was never offered: offer it. */
        fun onWriteToTypeOffered() {}
    }

    var callbacks: Callbacks? = null

    /**
     * True while everything but the pages is put away. A finger then never
     * writes, so a tap of it anywhere can bring the controls back; the pen
     * still writes on the page.
     */
    var focused: Boolean = false

    /** Draws the wall behind the pages, and their shadows, for the dark palette. */
    var darkChrome: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            surface.invalidate()
        }

    /**
     * Which way pages follow each other: down the screen, or across it, where
     * a swipe turns to the next page and panning and zooming keep to the page
     * in view.
     */
    var pageFlow: PageFlow = PageFlow.VERTICAL
        set(value) {
            if (field == value) return
            val page = reportedPage.coerceAtLeast(0)
            field = value
            abortGesture()
            commitText()
            scroller.forceFinished(true)
            turning = false
            turnedPage = page
            rebuildLayout(keepPosition = false)
            scrollToPage(page, animate = false)
        }

    private val horizontal: Boolean get() = pageFlow == PageFlow.HORIZONTAL

    /** Across, the page in view. Panning and zooming keep to it until a swipe turns to another. */
    private var turnedPage = 0

    /** Across, a page is being turned, or sprung back: the view is between pages and is not held to one. */
    private var turning = false
    private var turnTarget = Camera(1f, 0f, 0f)

    // Where a pan began, so a pan across can follow the finger past the page's edge without drift.
    private var panStartCamera = Camera(1f, 0f, 0f)
    private var panStartX = 0f
    private var panStartY = 0f

    /**
     * Locked for reading: every touch, of pen or finger, turns and zooms the
     * pages, and nothing on them can be drawn, rubbed out or picked up.
     */
    var locked: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (value) {
                abortGesture()
                commitText()
                clearSelection()
                cursor.hide()
            }
        }

    var tools: ToolState = ToolState()
        set(value) {
            val toolChanged = field.tool != value.tool
            field = value
            if (toolChanged) commitText()
            if (toolChanged && value.tool != Tool.LASSO) clearSelection()
            surface.invalidate()
        }

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val maxFling = ViewConfiguration.get(context).scaledMaximumFlingVelocity.toFloat()
    private val minFling = ViewConfiguration.get(context).scaledMinimumFlingVelocity.toFloat()

    private val surface = Surface(context)
    private val wet = InProgressStrokesView(context)
    private val cursor = CursorView(context)
    private val painter = PagePainter()
    private val layers = HashMap<String, PageLayer>()
    private val predictor: MotionEventPredictor = MotionEventPredictor.newInstance(this)
    private val scroller = OverScroller(context)
    private var velocity: VelocityTracker? = null

    private var layout = PageLayout(emptyList())
    private var camera = Camera(1f, 0f, 0f)
    private var fitScale = 1f
    private var cameraReady = false
    private var settled = true
    private var reportedPage = -1
    private var reportedZoom = -1
    private var focusRange: IntRange = IntRange.EMPTY

    private val edgeInset = 16f * density

    // ---- Gesture state ---------------------------------------------------------------

    private enum class Mode { NONE, INK, SCRIBBLE, OFFER, ERASE, LASSO, SHAPE, TEXT, MOVE_SELECTION, SCALE_SELECTION, ROTATE_SELECTION, EDIT_POINT, ACTIVATE, PAN, PINCH, TEXT_WIDTH }

    private var mode = Mode.NONE
    private var activePointer = MotionEvent.INVALID_POINTER_ID
    private var gesturePage = -1
    private var gestureIsFinger = false
    private var gestureStartTime = 0L
    private var gestureMoved = false
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var maxPointers = 0

    // Ink
    /** A stroke being written. A scribble is writing to be read into a box of words, not kept as ink. */
    private class Pending(val pageId: String, val brush: BrushSpec, val scribble: Boolean = false)

    /** Strokes the wet layer has just handed over, by page, gathered so one touch is one undo step. */
    private val finished = LinkedHashMap<PageEntry, MutableList<PageItem>>()

    /** The eraser's sweeps waiting for the next frame, and the page they are on. */
    private val queuedSweeps = ArrayList<Eraser.Sweep>()
    private var queuedPage = -1
    private var sweepsPosted = false
    private val flushQueuedSweeps = Runnable { flushSweeps() }

    private val pending = HashMap<InProgressStrokeId, Pending>()
    private var strokeId: InProgressStrokeId? = null
    private var strokeStart = 0L
    private var strokeTool: InputToolType = InputToolType.UNKNOWN
    private var strokeHasPressure = false
    private var inkLastX = Float.NaN
    private var inkLastY = Float.NaN
    private var inkLastT = -1L
    private val realBatch = MutableStrokeInputBatch()

    private val predictedBatch = MutableStrokeInputBatch()
    private val scratchInput = StrokeInput()
    private val pageToView = Matrix()
    private var pageOriginX = 0f
    private var pageOriginY = 0f

    // Eraser
    private var erasePage = -1
    private var eraseLastX = 0f
    private var eraseLastY = 0f

    // Lasso and shapes (page coordinates of gesturePage)
    private val lassoX = FloatBuffer()
    private val lassoY = FloatBuffer()
    private var shapeStartX = 0f
    private var shapeStartY = 0f
    private var shapeEndX = 0f
    private var shapeEndY = 0f
    private var shapeSeed = 1

    // Selection
    private class Selection(val pageIndex: Int, var elements: List<PageItem>, var frame: SelectionFrame)

    private var selection: Selection? = null
    private var selectionDelta = Affine.IDENTITY

    /** Where the finger stood round the selection's centre when a turn began, in radians. */
    private var turnStart = 0f

    /** Which handle of a lone line is being dragged: 0 its start, 1 its middle, 2 its end. */
    private var pointIndex = -1

    /** The line as it was before its handle was taken. */
    private var pointOriginal: VectorItem? = null
    private var ownEdit = false

    /** True while the touch in progress began by putting a selection away. */
    private var dismissedSelection = false

    /**
     * The thing under a pen that came down on it, picked up if the pen is held
     * there still: a pen in hand selects by a short press, and a quick tap still
     * writes a dot, so a full stop inside a box stays a full stop.
     */
    private var holdTarget: PageItem? = null
    private val holdToSelect = Runnable { pickUpHeld() }

    /**
     * Reads writing beside a box of words into it, when writing to type is on
     * and its reader is ready; null leaves the pen to end the typing as before.
     */
    var handwriting: HandwritingReader? = null

    /** True while writing to type is off and this device has not been asked: the first writing beside a box asks. */
    var offerHandwriting: Boolean = false

    /** Writing beside the box being typed in, shown faintly until it is read. */
    private class Scribbled(val pageIndex: Int, val stroke: Stroke, val points: Scribble)

    private val scribbles = ArrayList<Scribbled>()
    private val readScribbles = Runnable { readScribbled(then = null) }

    /**
     * While a selection is resized: what it can settle on (worked out once per
     * drag), and the guides showing where it settled, in page points.
     */
    private var snapTargets: Snaps.Targets? = null
    private var snapGuideX: Float? = null
    private var snapGuideY: Float? = null
    private var snapSameAs: Bounds? = null
    private var snapLabel: String? = null
    private var snapLabelX = 0f
    private var snapLabelY = 0f

    /** Whether the touch in progress began on a page, rather than beside the pages. */
    private var tapOnPage = false

    // Where the touch in progress began, in page points of its page.
    private var tapPage = -1
    private var tapPageX = 0f
    private var tapPageY = 0f

    /** What the touch in progress will open or play when it ends as a tap. */
    private var activateTarget: PageItem? = null

    // Pinch
    private var pinchA = MotionEvent.INVALID_POINTER_ID
    private var pinchB = MotionEvent.INVALID_POINTER_ID
    private var pinchStartSpan = 1f
    private var pinchStartFocusX = 0f
    private var pinchStartFocusY = 0f
    private var pinchStartCamera = camera

    init {
        FontFaces.attach(context)
        setWillNotDraw(true)
        addView(surface, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(wet, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(cursor, LayoutParams(0, 0))
        wet.addFinishedStrokesListener(object : InProgressStrokesFinishedListener {
            override fun onStrokesFinished(strokes: Map<InProgressStrokeId, Stroke>) = handOff(strokes)
        })
        wet.eagerInit()
        isFocusable = true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        session.addListener(this)
        rebuildLayout(keepPosition = cameraReady)
    }

    override fun onDetachedFromWindow() {
        // Words being typed are kept: leaving the notebook ends the typing as a tap elsewhere would.
        commitText()
        session.removeListener(this)
        abortGesture()
        layers.values.forEach { it.release() }
        layers.clear()
        velocity?.recycle()
        velocity = null
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        val oldFit = fitScale
        val ratio = if (cameraReady && oldFit > 0f) camera.scale / oldFit else 1f
        val anchorDocX = if (cameraReady && oldw > 0) camera.toDocX(oldw / 2f) else Float.NaN
        val anchorDocY = if (cameraReady) camera.toDocY(0f) else 0f
        fitScale = fitScaleFor(w.toFloat(), h.toFloat())
        val scale = (fitScale * ratio).coerceIn(minScale(), maxScale())
        if (horizontal) {
            cameraReady = layout.pageCount > 0
            if (cameraReady) camera = pageCamera(turnedPage, scale)
            surface.invalidate()
            return
        }
        // What was at the top stays at the top, and what was in the middle across stays in the middle.
        val offsetX = if (anchorDocX.isNaN()) 0f else w / 2f - anchorDocX * scale
        camera = Camera(scale, offsetX, if (cameraReady) -anchorDocY * scale else topInset)
        cameraReady = layout.pageCount > 0
        clampCamera()
        revealTyping()
        surface.invalidate()
    }

    /**
     * Keeps the box being typed in clear of the keyboard: when the view
     * shrinks to make room for one, the page moves up until the box shows.
     */
    private fun revealTyping() {
        val now = typing ?: return
        placeTyping()
        val box = typingBox(now, TYPING_REVEAL * density)
        val floor = height - edgeInset
        if (box.bottom > floor) {
            camera = camera.panned(0f, floor - box.bottom)
            placeTyping()
        }
    }

    // ---- Session events --------------------------------------------------------------

    override fun onPagesChanged() {
        clearSelection()
        rebuildLayout(keepPosition = true)
    }

    override fun onInkChanged(entry: PageEntry) {
        val selected = selection
        if (!ownEdit && selected != null && session.pages.getOrNull(selected.pageIndex) === entry) {
            // Undo or another edit changed the page under the selection.
            dropSelection()
        }
        surface.invalidate()
    }

    override fun onBackgroundChanged(entry: PageEntry) {
        surface.invalidate()
    }

    override fun onFilesArrived(entry: PageEntry) {
        // Nothing the person did changed, so a selection stays, and so does a stroke being written.
        surface.invalidate()
    }

    override fun onUnloaded(entry: PageEntry) {
        layers.remove(entry.id)?.release()
    }

    private fun rebuildLayout(keepPosition: Boolean) {
        layout = PageLayout(session.pages.map { it.page.size }, horizontal = horizontal)
        turnedPage = turnedPage.coerceIn(0, (layout.pageCount - 1).coerceAtLeast(0))
        val live = session.pages.mapTo(HashSet()) { it.id }
        layers.keys.filter { it !in live }.forEach { layers.remove(it)?.release() }
        if (width > 0 && height > 0) {
            val oldFit = fitScale
            fitScale = fitScaleFor(width.toFloat(), height.toFloat())
            camera = if (horizontal && layout.pageCount > 0) {
                val ratio = if (keepPosition && cameraReady && oldFit > 0f) camera.scale / oldFit else 1f
                pageCamera(turnedPage, (fitScale * ratio).coerceIn(minScale(), maxScale()))
            } else if (keepPosition && cameraReady && oldFit > 0f) {
                camera.copy(scale = (camera.scale / oldFit * fitScale).coerceIn(minScale(), maxScale()))
            } else {
                Camera(fitScale, 0f, topInset)
            }
            cameraReady = layout.pageCount > 0
            clampCamera()
        }
        focusRange = IntRange.EMPTY
        surface.invalidate()
    }

    // ---- Camera ----------------------------------------------------------------------

    /**
     * Height in pixels at the foot of the view that something floats over, the
     * tool tray for one. The last page can be scrolled up clear of it.
     */
    var bottomReserve: Float = 0f
        set(value) {
            if (field == value) return
            field = value
            refitAcross()
            clampCamera()
            surface.invalidate()
        }

    /**
     * Height in pixels at the head of the view that bars float over. The first
     * page rests below it; pages being scrolled pass underneath.
     */
    var topReserve: Float = 0f
        set(value) {
            if (field == value) return
            val atTop = cameraReady && camera.offsetY >= topInset - 1f
            field = value
            // A notebook still resting at its top moves down with the bars; one scrolled away keeps its place.
            if (atTop && !horizontal) camera = camera.copy(offsetY = topInset)
            refitAcross()
            clampCamera()
            surface.invalidate()
        }

    /** Where the top of the first page rests. */
    private val topInset: Float get() = edgeInset + topReserve

    /** Room left clear at the foot when a whole page is shown across: over the tray. */
    private val bottomInset: Float get() = edgeInset + bottomReserve

    /**
     * The zoom called 100%: down the page, the widest page fills the width;
     * across, the largest page fits whole between the bars and the tray.
     */
    private fun fitScaleFor(viewWidth: Float, viewHeight: Float): Float {
        val acrossTheWidth = Camera.fitWidthScale(layout.maxWidth, viewWidth, edgeInset)
        if (!horizontal || layout.maxHeight <= 0f) return acrossTheWidth
        val room = viewHeight - topInset - bottomInset
        return if (room > 0f) min(acrossTheWidth, room / layout.maxHeight) else acrossTheWidth
    }

    /** Across, the bars or the tray changed size: the page is fitted again, at the same zoom. */
    private fun refitAcross() {
        if (!horizontal || !cameraReady || width <= 0 || height <= 0) return
        val ratio = camera.scale / fitScale
        fitScale = fitScaleFor(width.toFloat(), height.toFloat())
        camera = pageCamera(turnedPage, (fitScale * ratio).coerceIn(minScale(), maxScale()))
    }

    /**
     * Across, the view that shows a page at a zoom: centred where it fits,
     * otherwise from its leading edge, the left one when turning forward.
     */
    private fun pageCamera(index: Int, scale: Float, forward: Boolean = true): Camera {
        val page = index.coerceIn(0, layout.pageCount - 1)
        val left = layout.left(page)
        val top = layout.top(page)
        val pageWidth = layout.width(page) * scale
        val x = when {
            pageWidth <= width - edgeInset * 2f -> width / 2f - (left + layout.width(page) / 2f) * scale
            forward -> edgeInset - left * scale
            else -> width - edgeInset - (left + layout.width(page)) * scale
        }
        val pageHeight = layout.height(page) * scale
        val room = height - topInset - bottomInset
        val y = if (pageHeight <= room) topInset + (room - pageHeight) / 2f - top * scale else topInset - top * scale
        return Camera(scale, x, y)
    }

    /** Across, a view held to the page in view: no further than its edges, and centred where it is smaller. */
    private fun clampedToPage(view: Camera): Camera {
        val bounds = layout.pageBounds(turnedPage.coerceIn(0, layout.pageCount - 1))
        val held = view.clamped(
            bounds,
            width.toFloat(),
            height.toFloat(),
            insetTop = topInset,
            insetBottom = bottomInset,
            insetSide = edgeInset,
        )
        val pageHeight = bounds.height * held.scale
        val room = height - topInset - bottomInset
        return if (pageHeight <= room) {
            held.copy(offsetY = topInset + (room - pageHeight) / 2f - bounds.top * held.scale)
        } else {
            held
        }
    }

    private fun minScale(): Float = if (horizontal) fitScale else fitScale * 0.4f

    private fun maxScale(): Float = fitScale * 8f

    private fun clampCamera() {
        if (!cameraReady) return
        if (horizontal) {
            if (!turning) camera = clampedToPage(camera)
            return
        }
        camera = camera.clamped(
            layout.bounds,
            width.toFloat(),
            height.toFloat(),
            insetTop = topInset,
            insetBottom = edgeInset * 2f + bottomReserve,
            insetSide = edgeInset,
        )
    }

    /** Scrolls so the given page starts at the top of the view. */
    fun scrollToPage(index: Int, animate: Boolean = true) {
        if (!cameraReady || index !in 0 until layout.pageCount) return
        if (horizontal) {
            // Across, a page asked for is shown whole.
            val target = pageCamera(index, fitScale, forward = index >= turnedPage)
            turnedPage = index
            if (animate && camera.scale == fitScale) {
                animateAcross(target)
            } else {
                scroller.forceFinished(true)
                turning = false
                camera = target
                surface.invalidate()
            }
            return
        }
        val before = camera
        camera = camera.copy(offsetY = topInset - layout.top(index) * camera.scale)
        clampCamera()
        val target = camera
        if (!animate) {
            surface.invalidate()
            return
        }
        camera = before
        scroller.forceFinished(true)
        scroller.startScroll(
            before.offsetX.roundToInt(),
            before.offsetY.roundToInt(),
            (target.offsetX - before.offsetX).roundToInt(),
            (target.offsetY - before.offsetY).roundToInt(),
            SCROLL_TO_PAGE_MILLIS,
        )
        surface.postInvalidateOnAnimation()
    }

    /** Returns to the zoom at which a page fills the width. */
    fun fitWidth() {
        if (!cameraReady) return
        if (horizontal) {
            scroller.forceFinished(true)
            turning = false
            camera = pageCamera(turnedPage, fitScale)
            surface.invalidate()
            return
        }
        camera = camera.zoomedTo(fitScale, width / 2f, 0f)
        clampCamera()
        surface.invalidate()
    }

    // ---- Touch -----------------------------------------------------------------------

    /**
     * Every touch is the page's, except one that lands on the box being typed
     * in: that one goes to the box, to place the cursor or pick words.
     */
    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            typingTouch = typing?.let { inTypingBox(it, event.x, event.y) } == true
        }
        return !typingTouch
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!cameraReady) return true
        if (event.flags and MotionEvent.FLAG_CANCELED != 0) {
            // The system decided this touch was unintended (a resting palm).
            abortGesture()
            return true
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> onDown(event)
            MotionEvent.ACTION_POINTER_DOWN -> onPointerDown(event)
            MotionEvent.ACTION_MOVE -> onMove(event)
            MotionEvent.ACTION_POINTER_UP -> onPointerUp(event)
            MotionEvent.ACTION_UP -> onUp(event)
            MotionEvent.ACTION_CANCEL -> abortGesture()
        }
        return true
    }

    private fun onDown(event: MotionEvent) {
        // A page still turning is put where it was going: a new touch starts from a page at rest.
        if (turning) {
            camera = turnTarget
            turning = false
        }
        scroller.forceFinished(true)
        parent?.requestDisallowInterceptTouchEvent(true)
        velocity?.recycle()
        velocity = VelocityTracker.obtain().also { it.addMovement(event) }

        val toolType = event.getToolType(0)
        val isStylus = toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER
        val isMouse = toolType == MotionEvent.TOOL_TYPE_MOUSE
        if (isStylus) callbacks?.onStylusUsed()

        activePointer = event.getPointerId(0)
        gestureIsFinger = !isStylus && !isMouse
        gestureStartTime = event.eventTime
        gestureMoved = false
        maxPointers = 1
        downX = event.x
        downY = event.y
        lastX = downX
        lastY = downY
        cursor.hide()

        // A touch anywhere but the box being typed in ends the typing, and does nothing else;
        // with writing to type on, the pen writing beside the box is read into it instead.
        if (typing != null) {
            if (isStylus && !locked && handwriting != null && beginScribble(event)) return
            // Writing to type never offered on this device: a pen that writes beside the box asks; a tap still closes it.
            if (isStylus && !locked && handwriting == null && offerHandwriting) {
                mode = Mode.OFFER
                return
            }
            closeTyping()
            mode = Mode.NONE
            return
        }

        // Typing is not drawing: a finger can open a box of words whatever fingers otherwise do.
        val draws = !locked && (isStylus || isMouse || (!focused && (tools.fingerDraws || tools.tool == Tool.TEXT)))
        val docX = camera.toDocX(downX)
        val docY = camera.toDocY(downY)
        val pageIndex = layout.pageAt(docX, docY)
        tapOnPage = pageIndex >= 0
        tapPage = pageIndex
        if (pageIndex >= 0) {
            tapPageX = docX - layout.left(pageIndex)
            tapPageY = docY - layout.top(pageIndex)
        }

        // A live selection gets first refusal: drag it, resize it, or dismiss it.
        dismissedSelection = false
        val selected = selection
        if (selected != null && draws) {
            val frame = selectionViewFrame(selected)
            val point = lineHandleAt(selected, downX, downY)
            val side = if (loneWords(selected) != null) SelectionChrome.onSide(frame, downX, downY, density) else 0
            when {
                side != 0 -> {
                    mode = Mode.TEXT_WIDTH
                    widthSide = side
                    widthOriginal = loneWords(selected)
                    liftSelection(selected, true)
                    return
                }
                point >= 0 -> {
                    mode = Mode.EDIT_POINT
                    pointIndex = point
                    pointOriginal = selected.elements.single() as VectorItem
                    liftSelection(selected, true)
                    return
                }
                SelectionChrome.onKnob(frame, downX, downY, density) -> {
                    liftSelection(selected, true)
                    mode = Mode.ROTATE_SELECTION
                    turnStart = atan2(downY - frame.cy, downX - frame.cx)
                    return
                }
                loneLine(selected) == null && SelectionChrome.onHandle(frame, downX, downY, density) -> {
                    liftSelection(selected, true)
                    mode = Mode.SCALE_SELECTION
                    return
                }
                frame.contains(downX, downY) -> {
                    liftSelection(selected, true)
                    mode = Mode.MOVE_SELECTION
                    return
                }
                else -> {
                    clearSelection()
                    dismissedSelection = true
                }
            }
        }

        // Beside the pages, locked, or nothing in hand: whatever touches the page moves it.
        if (!draws || pageIndex < 0 || tools.tool == Tool.HAND) {
            startPan(downX, downY)
            return
        }

        val erasing = toolType == MotionEvent.TOOL_TYPE_ERASER ||
            (isStylus && event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0) ||
            tools.tool == Tool.ERASER
        // Writing wants every sample the pen gives, as it comes; erasing is done a frame at a time and does not.
        if (!erasing) requestUnbufferedDispatch(event)
        bindPage(pageIndex)
        // A web card, or the mark of something that leads somewhere, answers a tap instead of being written on.
        if (!erasing && tools.tool != Tool.LASSO) {
            val target = targetAt(pageIndex, tapPageX, tapPageY, wholeLinked = false)
            if (target != null) {
                mode = Mode.ACTIVATE
                activateTarget = target
                return
            }
        }
        when {
            erasing -> beginErase(event)
            tools.tool == Tool.LASSO -> beginLasso(event)
            tools.tool.drawsVectors -> beginShape(event)
            tools.tool == Tool.TEXT -> {
                mode = Mode.TEXT
                textTapX = toPageX(downX)
                textTapY = toPageY(downY)
            }
            else -> {
                val brush = tools.brush()
                if (brush == null) {
                    startPan(downX, downY)
                } else {
                    beginInk(event, brush)
                    holdTarget = objectAt(pageIndex, toPageX(downX), toPageY(downY))
                    if (holdTarget != null) postDelayed(holdToSelect, HOLD_TO_SELECT_MILLIS)
                }
            }
        }
    }

    private fun onPointerDown(event: MotionEvent) {
        maxPointers = max(maxPointers, event.pointerCount)
        // A second finger on a tap of the text tool makes it a pinch.
        if (mode == Mode.TEXT) mode = Mode.NONE
        val drawing = mode == Mode.INK || mode == Mode.SCRIBBLE || mode == Mode.ERASE || mode == Mode.LASSO || mode == Mode.SHAPE
        if (drawing) {
            // A pen in use ignores every other touch. A finger that has only
            // just started drawing gives way to a two-finger gesture.
            val young = event.eventTime - gestureStartTime < FINGER_GRACE_MILLIS
            if (!gestureIsFinger || !young) return
            abortGesture(keepPointers = true)
        }
        if (mode == Mode.MOVE_SELECTION || mode == Mode.SCALE_SELECTION || mode == Mode.ROTATE_SELECTION || mode == Mode.EDIT_POINT || mode == Mode.TEXT_WIDTH) return
        if (event.pointerCount >= 2 && allFingers(event)) beginPinch(event)
    }

    private fun onMove(event: MotionEvent) {
        velocity?.addMovement(event)
        val index = event.findPointerIndex(activePointer)
        if (index >= 0 && !gestureMoved) {
            gestureMoved = hypot(event.getX(index) - downX, event.getY(index) - downY) > touchSlop
            if (gestureMoved) cancelHold()
        }
        when (mode) {
            Mode.INK, Mode.SCRIBBLE -> if (index >= 0) continueInk(event, index)
            Mode.OFFER -> if (gestureMoved) {
                offerHandwriting = false
                mode = Mode.NONE
                callbacks?.onWriteToTypeOffered()
            }
            Mode.ERASE -> if (index >= 0) continueErase(event, index)
            Mode.LASSO -> if (index >= 0) continueLasso(event, index)
            Mode.SHAPE -> if (index >= 0) {
                shapeEndX = toPageX(event.getX(index))
                shapeEndY = toPageY(event.getY(index))
                surface.invalidate()
            }
            Mode.MOVE_SELECTION -> if (index >= 0) {
                val dx = (event.getX(index) - downX) / camera.scale
                val dy = (event.getY(index) - downY) / camera.scale
                selectionDelta = Affine.translation(dx, dy)
                surface.invalidate()
            }
            Mode.SCALE_SELECTION -> if (index >= 0) continueScale(event.getX(index), event.getY(index))
            Mode.ROTATE_SELECTION -> if (index >= 0) continueTurn(event.getX(index), event.getY(index))
            Mode.EDIT_POINT -> if (index >= 0) continuePoint(event.getX(index), event.getY(index))
            Mode.TEXT_WIDTH -> if (index >= 0) continueWidth(event.getX(index), event.getY(index))
            // A finger dragged from a card moves the page; a pen dragged from one does nothing.
            Mode.ACTIVATE -> if (index >= 0 && gestureMoved && gestureIsFinger) {
                activateTarget = null
                startPan(downX, downY)
                onMove(event)
                return
            }
            // The text tool opens a box on a tap. Dragged instead, it moves the page.
            Mode.TEXT -> if (index >= 0 && gestureMoved) {
                startPan(downX, downY)
                onMove(event)
                return
            }
            Mode.PAN -> if (index >= 0) {
                val x = event.getX(index)
                val y = event.getY(index)
                if (horizontal) {
                    panAcross(x, y)
                } else {
                    camera = camera.panned(x - lastX, y - lastY)
                    clampCamera()
                }
                lastX = x
                lastY = y
                surface.invalidate()
            }
            Mode.PINCH -> continuePinch(event)
            Mode.NONE -> Unit
        }
    }

    private fun onPointerUp(event: MotionEvent) {
        val liftedId = event.getPointerId(event.actionIndex)
        if (mode == Mode.PINCH && (liftedId == pinchA || liftedId == pinchB)) {
            // Carry on as a one-finger pan with whichever finger is left.
            val remaining = (0 until event.pointerCount).firstOrNull { it != event.actionIndex }
            settle()
            if (remaining != null) {
                activePointer = event.getPointerId(remaining)
                lastX = event.getX(remaining)
                lastY = event.getY(remaining)
                // Movement is measured from here on, for this finger.
                downX = lastX
                downY = lastY
                startPan(lastX, lastY)
            } else {
                mode = Mode.NONE
            }
            return
        }
        if (liftedId == activePointer) {
            // The drawing pointer left while another is still down: finish as if it were an up.
            finishGesture(event, event.actionIndex)
            mode = Mode.NONE
        }
    }

    private fun onUp(event: MotionEvent) {
        val index = max(0, event.findPointerIndex(activePointer))
        finishGesture(event, index)
        mode = Mode.NONE
        activePointer = MotionEvent.INVALID_POINTER_ID
        velocity?.recycle()
        velocity = null
    }

    private fun finishGesture(event: MotionEvent, index: Int) {
        cancelHold()
        val quick = event.eventTime - gestureStartTime < TAP_MILLIS
        // A tap that only put a selection away must leave nothing behind it: no dot of ink,
        // nothing rubbed out. A real stroke begun the same way is kept.
        val onlyDismissed = dismissedSelection && !gestureMoved && quick
        when (mode) {
            Mode.INK -> if (onlyDismissed) {
                strokeId?.let { id ->
                    wet.cancelStroke(id)
                    pending.remove(id)
                    strokeId = null
                }
            } else {
                finishInk(event, index)
            }
            Mode.OFFER -> closeTyping()
            // A tap beside the box ends the typing, as it always has; writing is read into it after a pause.
            Mode.SCRIBBLE -> if (!gestureMoved && quick) {
                cancelStroke()
                closeTyping()
            } else {
                finishInk(event, index)
                postDelayed(readScribbles, SCRIBBLE_PAUSE_MILLIS)
            }
            Mode.ERASE -> {
                if (onlyDismissed) {
                    dropSweeps()
                } else {
                    continueErase(event, index)
                    flushSweeps()
                }
                session.endLive(commit = !onlyDismissed)
                cursor.hide()
            }
            Mode.LASSO -> finishLasso()
            // With a shape or a line in hand, a tap on a thing picks it up: a tap draws nothing.
            Mode.SHAPE -> if (!pickUpTapped(quick)) finishShape()
            Mode.TEXT -> if (!gestureMoved && !onlyDismissed) openText(gesturePage, textTapX, textTapY)
            Mode.MOVE_SELECTION, Mode.SCALE_SELECTION, Mode.ROTATE_SELECTION -> commitSelectionTransform()
            Mode.EDIT_POINT -> commitPoint()
            Mode.TEXT_WIDTH -> commitWidth()
            Mode.ACTIVATE -> {
                if (!gestureMoved && !onlyDismissed) activateTarget?.let(::activate)
                activateTarget = null
            }
            Mode.PAN -> {
                if (maxPointers >= 2 && !gestureMoved && quick && !locked) {
                    // Two fingers tapped: undo. Three: redo.
                    if (maxPointers == 2) callbacks?.onUndoGesture() else callbacks?.onRedoGesture()
                } else if (maxPointers == 1 && !gestureMoved && quick && !dismissedSelection) {
                    // One finger, or a pen beside the pages or with nothing in hand, tapped and did nothing
                    // else. On something that leads somewhere, the tap follows it: reading a locked
                    // notebook, links work like links.
                    val target = if (tapPage >= 0) targetAt(tapPage, tapPageX, tapPageY, wholeLinked = true) else null
                    if (target != null) activate(target) else callbacks?.onTap(tapOnPage)
                } else if (horizontal) {
                    settleAcross()
                } else if (event.getToolType(index) != MotionEvent.TOOL_TYPE_MOUSE) {
                    // A finger and a pen send the page gliding on; a mouse leaves it where it was let go.
                    fling()
                }
            }
            Mode.PINCH -> settle()
            Mode.NONE -> Unit
        }
        surface.invalidate()
    }

    /** Stops whatever is in progress and undoes its uncommitted effects. */
    private fun abortGesture(keepPointers: Boolean = false) {
        cancelHold()
        endSnapping()
        when (mode) {
            Mode.INK, Mode.SCRIBBLE -> cancelStroke()
            Mode.ERASE -> {
                dropSweeps()
                session.endLive(commit = false)
                cursor.hide()
            }
            Mode.LASSO -> {
                lassoX.clear()
                lassoY.clear()
            }
            Mode.MOVE_SELECTION, Mode.SCALE_SELECTION, Mode.ROTATE_SELECTION -> {
                selectionDelta = Affine.IDENTITY
                selection?.let { liftSelection(it, false) }
            }
            Mode.EDIT_POINT -> {
                // Put the line back as it was.
                val selected = selection
                val original = pointOriginal
                if (selected != null && original != null) {
                    selected.elements = listOf(original)
                    liftSelection(selected, false)
                }
                pointOriginal = null
            }
            Mode.PINCH -> settle()
            Mode.ACTIVATE -> activateTarget = null
            Mode.TEXT_WIDTH -> abortWidth()
            Mode.SHAPE, Mode.TEXT, Mode.PAN, Mode.OFFER, Mode.NONE -> Unit
        }
        mode = Mode.NONE
        if (!keepPointers) activePointer = MotionEvent.INVALID_POINTER_ID
        surface.invalidate()
    }

    private fun allFingers(event: MotionEvent): Boolean =
        (0 until event.pointerCount).all { event.getToolType(it) == MotionEvent.TOOL_TYPE_FINGER }

    // ---- Page binding ----------------------------------------------------------------

    /** Fixes the page the current gesture writes on and the maths to reach its coordinates. */
    private fun bindPage(index: Int) {
        gesturePage = index
        pageOriginX = layout.left(index)
        pageOriginY = layout.top(index)
        pageToView.setScale(camera.scale, camera.scale)
        pageToView.postTranslate(camera.toViewX(pageOriginX), camera.toViewY(pageOriginY))
    }

    private fun toPageX(viewX: Float): Float = camera.toDocX(viewX) - pageOriginX

    private fun toPageY(viewY: Float): Float = camera.toDocY(viewY) - pageOriginY

    // ---- Ink -------------------------------------------------------------------------

    private fun beginInk(event: MotionEvent, brush: BrushSpec) {
        val entry = session.pages.getOrNull(gesturePage) ?: return
        mode = Mode.INK
        strokeStart = event.eventTime
        val toolType = event.getToolType(0)
        strokeTool = when (toolType) {
            MotionEvent.TOOL_TYPE_MOUSE -> InputToolType.MOUSE
            MotionEvent.TOOL_TYPE_STYLUS, MotionEvent.TOOL_TYPE_ERASER -> InputToolType.STYLUS
            else -> InputToolType.TOUCH
        }
        strokeHasPressure = toolType == MotionEvent.TOOL_TYPE_STYLUS
        inkLastX = Float.NaN
        inkLastY = Float.NaN
        inkLastT = -1L

        // Wet ink is only visible inside the page being written on.
        wet.maskPath = outsidePage(gesturePage)
        predictor.record(event)
        val first = sample(event, 0, event.historySize, 0L)
        inkLastX = first.x
        inkLastY = first.y
        inkLastT = first.elapsedTimeMillis
        val wetBrush = InkBrushes.brush(brush, InkBrushes.wetColor(brush))
        val id = wet.startStroke(first, wetBrush, pageToView)
        strokeId = id
        pending[id] = Pending(entry.id, brush)
    }

    private fun continueInk(event: MotionEvent, index: Int) {
        val id = strokeId ?: return
        realBatch.clear()
        for (h in 0..event.historySize) addSample(realBatch, event, index, h, real = true)

        predictor.record(event)
        predictedBatch.clear()
        val predicted = predictor.predict()
        if (predicted != null) {
            try {
                val predictedIndex = predicted.findPointerIndex(event.getPointerId(index)).coerceAtLeast(0)
                var px = inkLastX
                var py = inkLastY
                var pt = inkLastT
                for (h in 0..predicted.historySize) {
                    val input = sample(predicted, predictedIndex, h, pt, scratchInput)
                    if (input.x == px && input.y == py && input.elapsedTimeMillis == pt) continue
                    if (tryAdd(predictedBatch, input)) {
                        px = input.x
                        py = input.y
                        pt = input.elapsedTimeMillis
                    }
                }
            } finally {
                predicted.recycle()
            }
        }
        if (!realBatch.isEmpty() || !predictedBatch.isEmpty()) {
            wet.addToStroke(realBatch, id, predictedBatch)
        }
    }

    private fun finishInk(event: MotionEvent, index: Int) {
        val id = strokeId ?: return
        strokeId = null
        var last = sample(event, index, event.historySize, inkLastT)
        if (last.x == inkLastX && last.y == inkLastY && last.elapsedTimeMillis == inkLastT) {
            // The engine refuses an exact repeat of the previous sample.
            last = copyWithTime(last, inkLastT + 1)
        }
        wet.finishStroke(last, id)
    }

    /** Adds one sample of [event] to [batch] unless it repeats or precedes the last one. */
    private fun addSample(
        batch: MutableStrokeInputBatch,
        event: MotionEvent,
        index: Int,
        history: Int,
        real: Boolean,
    ) {
        val input = sample(event, index, history, inkLastT, scratchInput)
        if (input.x == inkLastX && input.y == inkLastY && input.elapsedTimeMillis == inkLastT) return
        if (tryAdd(batch, input) && real) {
            inkLastX = input.x
            inkLastY = input.y
            inkLastT = input.elapsedTimeMillis
        }
    }

    private fun tryAdd(batch: MutableStrokeInputBatch, input: StrokeInput): Boolean = try {
        batch.add(input)
        true
    } catch (rejected: IllegalArgumentException) {
        false
    }

    /**
     * Converts one sample of a touch event into an engine input in page
     * coordinates. [history] equal to the event's history size means the
     * current sample. Time never runs backwards past [notBefore].
     */
    private fun sample(
        event: MotionEvent,
        index: Int,
        history: Int,
        notBefore: Long,
        out: StrokeInput = StrokeInput(),
    ): StrokeInput {
        val current = history >= event.historySize
        val viewX = if (current) event.getX(index) else event.getHistoricalX(index, history)
        val viewY = if (current) event.getY(index) else event.getHistoricalY(index, history)
        val time = if (current) event.eventTime else event.getHistoricalEventTime(history)
        val elapsed = max(time - strokeStart, max(notBefore, 0L))

        var pressure = StrokeInput.NO_PRESSURE
        var tilt = StrokeInput.NO_TILT
        var orientation = StrokeInput.NO_ORIENTATION
        if (strokeHasPressure) {
            fun axis(axis: Int): Float =
                if (current) event.getAxisValue(axis, index) else event.getHistoricalAxisValue(axis, index, history)
            pressure = axis(MotionEvent.AXIS_PRESSURE).let { if (it.isFinite()) it.coerceIn(0f, 1f) else 0.5f }
            tilt = axis(MotionEvent.AXIS_TILT).let { if (it.isFinite()) it.coerceIn(0f, HALF_PI) else 0f }
            // Android reports 0 for a pen pointing up; the engine wants 0 for
            // a pen pointing left, increasing clockwise, in [0, 2 pi).
            val raw = axis(MotionEvent.AXIS_ORIENTATION).let { if (it.isFinite()) it else 0f }
            orientation = ((raw + 2.5f * PI.toFloat()) % TWO_PI).let { if (it < 0f) it + TWO_PI else it }
                .coerceIn(0f, Math.nextDown(TWO_PI))
        }
        out.update(
            x = toPageX(viewX),
            y = toPageY(viewY),
            elapsedTimeMillis = elapsed,
            toolType = strokeTool,
            strokeUnitLengthCm = InkBrushes.UNIT_LENGTH_CM,
            pressure = pressure,
            tiltRadians = tilt,
            orientationRadians = orientation,
        )
        return out
    }

    private fun copyWithTime(input: StrokeInput, time: Long): StrokeInput = StrokeInput().apply {
        update(
            x = input.x,
            y = input.y,
            elapsedTimeMillis = time,
            toolType = input.toolType,
            strokeUnitLengthCm = input.strokeUnitLengthCm,
            pressure = input.pressure,
            tiltRadians = input.tiltRadians,
            orientationRadians = input.orientationRadians,
        )
    }

    /** Everything except the page's own rectangle, in view coordinates. */
    private fun outsidePage(index: Int): Path {
        val left = camera.toViewX(layout.left(index))
        val top = camera.toViewY(layout.top(index))
        val right = left + layout.width(index) * camera.scale
        val bottom = top + layout.height(index) * camera.scale
        return Path().apply {
            fillType = Path.FillType.EVEN_ODD
            addRect(-FAR, -FAR, FAR, FAR, Path.Direction.CW)
            addRect(left, top, right, bottom, Path.Direction.CW)
        }
    }

    /** Finished strokes arrive here from the low-latency layer and become page content. */
    private fun handOff(strokes: Map<InProgressStrokeId, Stroke>) {
        for ((id, stroke) in strokes) {
            val info = pending.remove(id) ?: continue
            if (info.scribble) {
                keepScribble(info.pageId, stroke)
                continue
            }
            val entry = session.pages.firstOrNull { it.id == info.pageId } ?: continue
            val element = InkElement.fromFinished(Ids.next(), entry.id, session.nextZ(), info.brush, stroke)
                ?: continue
            finished.getOrPut(entry) { ArrayList() } += element
        }
        // What one touch drew is one undo step.
        for ((entry, elements) in finished) session.addInk(entry, elements)
        finished.clear()
        // Same frame: the page now draws them, so the wet layer must stop.
        wet.removeFinishedStrokes(strokes.keys)
        surface.invalidate()
    }

    // ---- Eraser ----------------------------------------------------------------------

    private fun beginErase(event: MotionEvent) {
        mode = Mode.ERASE
        session.beginLive()
        erasePage = gesturePage
        eraseLastX = toPageX(event.x)
        eraseLastY = toPageY(event.y)
        showCursor(event.x, event.y, eraser = true)
        eraseSweeps(erasePage, listOf(Eraser.Sweep(eraseLastX, eraseLastY, eraseLastX, eraseLastY, tools.eraserRadius)))
    }

    /**
     * Erases along everything the pen reported since the last event: one pass
     * over the page for the whole run of samples, so a stroke cut many times
     * in one frame has its ink rebuilt once, not once a sample.
     */
    private fun continueErase(event: MotionEvent, index: Int) {
        val run = ArrayList<Eraser.Sweep>()
        var runPage = erasePage
        for (h in 0..event.historySize) {
            val current = h >= event.historySize
            val viewX = if (current) event.getX(index) else event.getHistoricalX(index, h)
            val viewY = if (current) event.getY(index) else event.getHistoricalY(index, h)
            val page = layout.pageAt(camera.toDocX(viewX), camera.toDocY(viewY))
            if (current) showCursor(viewX, viewY, eraser = true)
            if (page < 0) {
                erasePage = -1
                continue
            }
            if (page != erasePage) {
                // Crossed onto another page: erase what was gathered on the last one, and start afresh here.
                if (run.isNotEmpty()) queueSweeps(runPage, run.toList())
                run.clear()
                bindPage(page)
                erasePage = page
                eraseLastX = toPageX(viewX)
                eraseLastY = toPageY(viewY)
            }
            runPage = page
            val x = toPageX(viewX)
            val y = toPageY(viewY)
            run += Eraser.Sweep(eraseLastX, eraseLastY, x, y, tools.eraserRadius)
            eraseLastX = x
            eraseLastY = y
        }
        if (run.isNotEmpty()) queueSweeps(runPage, run)
        surface.invalidate()
    }

    /**
     * Gathers the eraser's sweeps until the next frame and erases them in one
     * pass: the pen reports far more often than the screen is drawn, and each
     * pass cuts ink and redraws the page.
     */
    private fun queueSweeps(pageIndex: Int, sweeps: List<Eraser.Sweep>) {
        if (sweeps.isEmpty()) return
        if (pageIndex != queuedPage && queuedSweeps.isNotEmpty()) flushSweeps()
        queuedPage = pageIndex
        queuedSweeps += sweeps
        if (!sweepsPosted) {
            sweepsPosted = true
            postOnAnimation(flushQueuedSweeps)
        }
    }

    /** Erases what was gathered now. */
    private fun flushSweeps() {
        removeCallbacks(flushQueuedSweeps)
        sweepsPosted = false
        if (queuedSweeps.isEmpty()) return
        val run = queuedSweeps.toList()
        queuedSweeps.clear()
        eraseSweeps(queuedPage, run)
    }

    /** Lets go of what was gathered without erasing it. */
    private fun dropSweeps() {
        removeCallbacks(flushQueuedSweeps)
        sweepsPosted = false
        queuedSweeps.clear()
    }

    private fun eraseSweeps(pageIndex: Int, sweeps: List<Eraser.Sweep>) {
        val entry = session.pages.getOrNull(pageIndex) ?: return
        if (entry.elements.isEmpty() || sweeps.isEmpty()) return
        var area = sweeps[0].bounds
        for (i in 1 until sweeps.size) area = area.union(sweeps[i].bounds)
        val removed = ArrayList<PageItem>()
        val added = ArrayList<PageItem>()
        val whole = tools.eraserMode == EraserMode.STROKE
        for (element in entry.elements) {
            // Nothing the eraser's run cannot reach is looked at further.
            if (!element.model.bounds.intersects(area)) continue
            when (element) {
                // The eraser rubs out ink. A sticker is not ink: the eraser passes over it, and it is
                // taken off a page by selecting it. A drawn shape or line, in either mode, turns into ink
                // where the eraser crosses its lines, and that ink is cut: the eraser takes only what it touches.
                is VectorItem -> if (ShapeInk.hasLines(element.model) &&
                    sweeps.any { Sketcher.touchesLines(element.model, it.x0, it.y0, it.x1, it.y1, it.radius) }
                ) {
                    removed += element
                    added += cutShape(element.model, sweeps)
                }
                // A highlight is long, so the eraser always takes only the part it passes over.
                // A picture is cleared where the eraser passes, in either mode; its file is never changed.
                is ImageItem -> PictureEraser.erase(element.model, sweeps)?.let { erased ->
                    removed += element
                    added += element.erased(erased)
                }
                is InkElement -> if (whole && !element.isHighlighter) {
                    if (sweeps.any { Eraser.touches(element.model, it) }) removed += element
                } else {
                    val pieces = cutAll(element.model, sweeps) ?: continue
                    removed += element
                    for (piece in pieces) {
                        // Pieces keep the stacking position of the stroke they came from.
                        val model = element.model.copy(id = Ids.next(), points = piece, shape = null)
                        InkElement.create(model)?.let(added::add)
                    }
                }
                else -> Unit
            }
        }
        if (removed.isNotEmpty()) session.applyLive(entry, removed, added)
    }

    /**
     * A shape cut by the precise eraser: its solid fill, if it has one, kept
     * whole beneath, then its lines as ink in its own colour and width, cut
     * where the run crossed them. All keep the shape's place in the stack.
     */
    private fun cutShape(shape: VectorElement, sweeps: List<Eraser.Sweep>): List<PageItem> {
        val ink = ShapeInk.of(shape)
        val left = ArrayList<PageItem>()
        ink.fill?.let { left += VectorItem(it.copy(id = Ids.next())) }
        for (line in ink.lines) {
            val stroke = StrokeElement(
                id = Ids.next(),
                pageId = shape.pageId,
                z = shape.z,
                brush = line.brush,
                points = line.points,
                transform = shape.transform,
            )
            val pieces = cutAll(stroke, sweeps)
            if (pieces == null) {
                InkElement.create(stroke)?.let(left::add)
            } else {
                for (piece in pieces) InkElement.create(stroke.copy(id = Ids.next(), points = piece))?.let(left::add)
            }
        }
        return left
    }

    /**
     * What is left of a stroke after every sweep of the run has cut it, or null
     * when none reached it. The cutting is geometry only; the ink of what is
     * left is built once, by the caller.
     */
    private fun cutAll(stroke: StrokeElement, sweeps: List<Eraser.Sweep>): List<StrokePoints>? {
        var pieces = listOf(stroke.points)
        var touched = false
        for (sweep in sweeps) {
            val next = ArrayList<StrokePoints>(pieces.size + 1)
            for (piece in pieces) {
                val cut = Eraser.cut(if (piece === stroke.points) stroke else stroke.copy(points = piece), sweep)
                if (cut == null) {
                    next += piece
                } else {
                    touched = true
                    next += cut
                }
            }
            pieces = next
            if (pieces.isEmpty()) break
        }
        return if (touched) pieces else null
    }

    // ---- Lasso and selection ---------------------------------------------------------

    private fun beginLasso(event: MotionEvent) {
        mode = Mode.LASSO
        lassoX.clear()
        lassoY.clear()
        lassoX.add(toPageX(event.x))
        lassoY.add(toPageY(event.y))
    }

    private fun continueLasso(event: MotionEvent, index: Int) {
        for (h in 0..event.historySize) {
            val current = h >= event.historySize
            lassoX.add(toPageX(if (current) event.getX(index) else event.getHistoricalX(index, h)))
            lassoY.add(toPageY(if (current) event.getY(index) else event.getHistoricalY(index, h)))
        }
        surface.invalidate()
    }

    private fun finishLasso() {
        val xs = lassoX.toArray()
        val ys = lassoY.toArray()
        val lasso = Lasso(xs, ys)
        lassoX.clear()
        lassoY.clear()
        val entry = session.pages.getOrNull(gesturePage) ?: return
        if (!lasso.isUsable) {
            // Too small to be a loop: a tap. A tap picks up the thing under it: a stroke of ink by its
            // ink, a line by itself, anything else by its box. A drag draws a loop instead.
            if (!gestureMoved && xs.isNotEmpty()) {
                val slop = TAP_SLOP * density / camera.scale
                val tapped = entry.elements.lastOrNull { it.id !in entry.hidden && hits(it, xs[0], ys[0], slop) }
                if (tapped != null) select(gesturePage, listOf(tapped))
            }
            return
        }
        val chosen = entry.elements.filter { element ->
            when (element) {
                is InkElement -> lasso.selects(element.model)
                // A sticker, a box of words or a picture is taken when the loop goes round its middle.
                is StickerItem, is TextItem, is ImageItem, is VectorItem, is WebItem, is TableItem ->
                    element.model.bounds.let { lasso.contains(it.centerX, it.centerY) }
            }
        }
        if (chosen.isEmpty()) return
        select(gesturePage, chosen)
    }

    /**
     * Puts a sticker in the middle of what is on screen and selects it, so it
     * can be moved and sized straight away. Placing it is one undo step.
     *
     * @param boxWidth the sticker's size in page points. It is made smaller
     *   when the page is too small to hold it.
     * @param tint the colour [art] was drawn in, or [StickerElement.NO_TINT].
     * @return false when no page is in view to take the sticker.
     */
    fun placeSticker(
        key: String,
        art: StickerArt,
        boxWidth: Float,
        boxHeight: Float,
        tint: Int = StickerElement.NO_TINT,
    ): Boolean {
        clearSelection()
        // The middle of the part of the view that the bars and the tray leave clear.
        val viewX = width / 2f
        val viewY = (topInset + height - bottomReserve) / 2f
        var pageIndex = layout.pageAt(camera.toDocX(viewX), camera.toDocY(viewY))
        if (pageIndex < 0) pageIndex = reportedPage
        val entry = session.pages.getOrNull(pageIndex) ?: return false
        bindPage(pageIndex)
        val page = entry.page.size
        val fit = min(1f, min(page.width * STICKER_PAGE_SHARE / boxWidth, page.height * STICKER_PAGE_SHARE / boxHeight))
        val stickerWidth = (boxWidth * fit).coerceIn(StickerElement.MIN_SIDE, StickerElement.MAX_SIDE)
        val stickerHeight = (boxHeight * fit).coerceIn(StickerElement.MIN_SIDE, StickerElement.MAX_SIDE)
        val left = (toPageX(viewX) - stickerWidth / 2f).coerceIn(0f, max(0f, page.width - stickerWidth))
        val top = (toPageY(viewY) - stickerHeight / 2f).coerceIn(0f, max(0f, page.height - stickerHeight))
        val model = StickerElement(
            id = Ids.next(),
            pageId = entry.id,
            z = session.nextZ(),
            sticker = key,
            width = stickerWidth,
            height = stickerHeight,
            transform = Affine.translation(left, top),
            tint = tint,
        )
        val item = StickerItem(model, art)
        editSelection(entry, emptyList(), listOf(item))
        select(pageIndex, listOf(item))
        return true
    }

    /**
     * Puts a picture in the middle of what is on screen, at most a little over
     * half the page across, and selects it, so it can be moved and sized
     * straight away. Placing it is one undo step.
     *
     * @param pixelWidth the picture's own width in pixels, as it stands upright; with [pixelHeight], its shape.
     * @return false when no page is in view to take the picture.
     */
    fun placePicture(hash: String, bitmap: Bitmap?, pixelWidth: Int, pixelHeight: Int): Boolean {
        if (pixelWidth <= 0 || pixelHeight <= 0) return false
        commitText()
        clearSelection()
        val viewX = width / 2f
        val viewY = (topInset + height - bottomReserve) / 2f
        var pageIndex = layout.pageAt(camera.toDocX(viewX), camera.toDocY(viewY))
        if (pageIndex < 0) pageIndex = reportedPage
        val entry = session.pages.getOrNull(pageIndex) ?: return false
        bindPage(pageIndex)
        val page = entry.page.size
        val fit = min(page.width * PICTURE_PAGE_SHARE / pixelWidth, page.height * PICTURE_PAGE_SHARE / pixelHeight)
        val boxWidth = (pixelWidth * fit).coerceIn(ImageElement.MIN_SIDE, ImageElement.MAX_SIDE)
        val boxHeight = (pixelHeight * fit).coerceIn(ImageElement.MIN_SIDE, ImageElement.MAX_SIDE)
        val left = (toPageX(viewX) - boxWidth / 2f).coerceIn(0f, max(0f, page.width - boxWidth))
        val top = (toPageY(viewY) - boxHeight / 2f).coerceIn(0f, max(0f, page.height - boxHeight))
        val model = ImageElement(
            id = Ids.next(),
            pageId = entry.id,
            z = session.nextZ(),
            blob = hash,
            width = boxWidth,
            height = boxHeight,
            transform = Affine.translation(left, top),
        )
        val item = ImageItem(model, bitmap)
        editSelection(entry, emptyList(), listOf(item))
        select(pageIndex, listOf(item))
        return true
    }

    // ---- Typing ----------------------------------------------------------------------

    /**
     * A box of words being typed on a page: a real text field, laid out at the
     * size of the page and scaled with it, standing exactly where the words
     * will stand once typing ends.
     *
     * @property original the stored words being changed, hidden while they are typed over, or null for new words.
     * @property origin where the box stands on its page: its place and how much it was enlarged.
     */
    private inner class Typing(
        val pageIndex: Int,
        val original: TextItem?,
        val origin: Affine,
        val boxWidth: Float,
        val fontSize: Float,
        val color: Int,
        val field: EditText,
        /** The table cell being typed in, when it is one rather than a box of words. */
        val cell: CellEdit? = null,
        /** The font the words are set in. */
        val font: String = TextFonts.DEFAULT,
        /** Bold, italic, underline, strike-through and alignment. */
        val look: TextLook = TextLook.PLAIN,
        /** True while the box grows with its words, up to [maxWidth], instead of wrapping at [boxWidth]. */
        val autoWidth: Boolean = false,
        /** How wide a box that grows with its words may grow: to the page's margin. */
        val maxWidth: Float = boxWidth,
    )

    /** A cell of a table, being typed in. */
    private class CellEdit(val item: TableItem, val row: Int, val column: Int)

    private var typing: Typing? = null

    /** True while the touch in progress belongs to the box being typed in. */
    private var typingTouch = false

    // Where a tap of the text tool landed, in page points of the page under it.
    private var textTapX = 0f
    private var textTapY = 0f

    /** Opens words for typing where the text tool tapped: the words already there, or a new box. */
    private fun openText(pageIndex: Int, x: Float, y: Float) {
        val entry = session.pages.getOrNull(pageIndex) ?: return
        clearSelection()
        // A tap in a table types in the cell under it.
        val table = entry.elements.lastOrNull { it is TableItem && it.model.bounds.contains(x, y) } as TableItem?
        if (table != null) {
            val inverse = table.model.transform.inverse()
            val spot = inverse?.let { table.model.cellAt(it.mapX(x, y), it.mapY(x, y)) }
            if (spot != null) {
                val (row, column) = spot
                val model = table.model
                val origin = Affine.translation(
                    model.columnLeft(column) + TableElement.PADDING,
                    model.rowTop(row) + TableElement.PADDING,
                ).then(model.transform)
                startTyping(
                    pageIndex, null, origin, model.columnWidths[column] - TableElement.PADDING * 2f,
                    model.fontSize, model.color, model.cell(row, column), CellEdit(table, row, column),
                )
                return
            }
        }
        val hit = entry.elements.lastOrNull {
            it is TextItem && it.model.bounds.inflate(TEXT_HIT_SLOP).contains(x, y)
        } as TextItem?
        if (hit != null) {
            val model = hit.model
            // A box that grows with its words may grow to the page's margin, measured in its own units.
            val room = (entry.page.size.width - TEXT_MARGIN - model.bounds.left) / model.transform.scaleFactor
            startTyping(
                pageIndex, hit, model.transform, model.width, model.fontSize, model.color, model.text,
                font = model.font,
                look = model.look,
                autoWidth = model.autoWidth,
                maxWidth = max(model.width, room),
            )
            return
        }
        val page = entry.page.size
        val preset = tools.text
        // A new box starts as narrow as a letter and grows as words are typed, to the page's margin,
        // where they wrap. Its width is set by hand afterwards, from the sides of its frame.
        val least = preset.size * 2f
        val left = min(x, page.width - TEXT_MARGIN - least).coerceAtLeast(0f)
        val room = max(least, page.width - TEXT_MARGIN - left)
        // The first line stands on the tap, as a line of writing would.
        val top = (y - preset.size * 0.9f).coerceIn(0f, max(0f, page.height - preset.size))
        startTyping(
            pageIndex, null, Affine.translation(left, top), room, preset.size, preset.color, "",
            font = tools.textFont,
            autoWidth = true,
            maxWidth = room,
        )
    }

    private fun startTyping(
        pageIndex: Int,
        original: TextItem?,
        origin: Affine,
        boxWidth: Float,
        fontSize: Float,
        color: Int,
        text: String,
        cell: CellEdit? = null,
        font: String = TextFonts.DEFAULT,
        look: TextLook = TextLook.PLAIN,
        autoWidth: Boolean = false,
        maxWidth: Float = boxWidth,
    ) {
        val entry = session.pages.getOrNull(pageIndex) ?: return
        val field = EditText(context).apply {
            background = null
            setPadding(0, 0, 0, 0)
            includeFontPadding = false
            setLineSpacing(0f, TextLayouts.LINE_SPACING)
            typeface = TextLayouts.typeface(font, look)
            paintFlags = paintFlags or
                (if (look.underline) Paint.UNDERLINE_TEXT_FLAG else 0) or
                (if (look.strike) Paint.STRIKE_THRU_TEXT_FLAG else 0)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, fontSize)
            setTextColor(color)
            highlightColor = SELECTED_WORDS
            breakStrategy = LineBreaker.BREAK_STRATEGY_SIMPLE
            hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
            gravity = Gravity.TOP or when (look.align) {
                TextAlign.START -> Gravity.START
                TextAlign.CENTER -> Gravity.CENTER_HORIZONTAL
                TextAlign.END -> Gravity.END
            }
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
            filters = arrayOf(InputFilter.LengthFilter(MAX_TYPED_CHARS))
            setText(text)
            setSelection(text.length)
            pivotX = 0f
            pivotY = 0f
        }
        if (autoWidth) {
            // As wide as the words, from about a letter to the room the box has.
            field.minWidth = ceil(fontSize * 0.6f).toInt()
            field.maxWidth = ceil(maxWidth).toInt().coerceAtLeast(1)
            addView(field, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        } else {
            addView(field, LayoutParams(ceil(boxWidth).toInt().coerceAtLeast(1), LayoutParams.WRAP_CONTENT))
        }
        original?.let { entry.hidden = entry.hidden + it.id }
        // A table being typed in is drawn over the page without the words of that cell, which the field shows.
        cell?.let {
            entry.hidden = entry.hidden + it.item.id
            if (it.item.model.header && it.row == 0) field.typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        typing = Typing(pageIndex, original, origin, boxWidth, fontSize, color, field, cell, font, look, autoWidth, maxWidth)
        placeTyping()
        field.requestFocus()
        field.post {
            context.getSystemService(InputMethodManager::class.java)?.showSoftInput(field, 0)
            revealTyping()
        }
        callbacks?.onTextEditing(true)
        surface.invalidate()
    }

    /** Keeps the box being typed in on its words' place as the page is moved or zoomed. */
    private fun placeTyping() {
        val now = typing ?: return
        val scale = camera.scale * now.origin.scaleFactor
        now.field.scaleX = scale
        now.field.scaleY = scale
        now.field.rotation = Math.toDegrees(atan2(now.origin.b, now.origin.a).toDouble()).toFloat()
        now.field.translationX = camera.toViewX(layout.left(now.pageIndex) + now.origin.e)
        now.field.translationY = camera.toViewY(layout.top(now.pageIndex) + now.origin.f)
    }

    /** The box being typed in, as it stands in the view, with a little room round it. */
    private fun typingBox(now: Typing, room: Float = 0f): RectF {
        val field = now.field
        val height = max(field.height.toFloat(), now.fontSize * TextLayouts.LINE_SPACING)
        // The box turns about its top-left corner with the words it holds; this is the upright box round it.
        val turn = Math.toRadians(field.rotation.toDouble()).toFloat()
        val w = field.width * field.scaleX
        val h = height * field.scaleY
        var left = Float.MAX_VALUE
        var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        for ((sx, sy) in SelectionFrame.CORNERS) {
            val lx = (sx + 1f) / 2f * w
            val ly = (sy + 1f) / 2f * h
            val x = field.translationX + lx * cos(turn) - ly * sin(turn)
            val y = field.translationY + lx * sin(turn) + ly * cos(turn)
            left = min(left, x)
            top = min(top, y)
            right = max(right, x)
            bottom = max(bottom, y)
        }
        return RectF(left - room, top - room, right + room, bottom + room)
    }

    private fun inTypingBox(now: Typing, x: Float, y: Float): Boolean = typingBox(now, TYPING_REACH * density).contains(x, y)

    /**
     * Ends the typing. The words become one undo step: new words are added,
     * changed words replace the old, and a box emptied is taken away.
     */
    fun commitText() {
        removeCallbacks(readScribbles)
        if (scribbles.isNotEmpty()) {
            scribbles.clear()
            surface.invalidate()
        }
        val now = typing ?: return
        typing = null
        typingTouch = false
        val field = now.field
        val text = field.text.toString().trimEnd()
        context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(field.windowToken, 0)
        field.clearFocus()
        removeView(field)
        callbacks?.onTextEditing(false)
        val entry = session.pages.getOrNull(now.pageIndex)
        if (entry == null) {
            surface.invalidate()
            return
        }
        val cell = now.cell
        if (cell != null) {
            entry.hidden = entry.hidden - cell.item.id
            val current = entry.elements.firstOrNull { it.id == cell.item.id } as? TableItem ?: cell.item
            if (current.model.cell(cell.row, cell.column) != text) {
                val updated = TableItem(Tables.fitted(current.model.withCell(cell.row, cell.column, text)))
                editSelection(entry, listOf(current), listOf(updated))
            }
            surface.invalidate()
            return
        }
        val before = now.original
        before?.let { entry.hidden = entry.hidden - it.id }
        if (before != null && before.model.text == text) {
            surface.invalidate()
            return
        }
        val after = if (text.isBlank()) {
            null
        } else {
            TextItem(
                TextLayouts.fitted(
                    TextElement(
                        id = Ids.next(),
                        pageId = entry.id,
                        z = before?.model?.z ?: session.nextZ(),
                        text = text,
                        width = now.boxWidth,
                        height = now.fontSize,
                        fontSize = now.fontSize,
                        color = now.color,
                        transform = now.origin,
                        link = before?.model?.link,
                        font = now.font,
                        look = now.look,
                        autoWidth = now.autoWidth,
                    ),
                    maxWidth = now.maxWidth,
                ),
            )
        }
        if (before != null || after != null) editSelection(entry, listOfNotNull(before), listOfNotNull(after))
        surface.invalidate()
    }

    /** Whether words are being typed. */
    val isTyping: Boolean get() = typing != null

    /**
     * Selects [elements]. A new selection gets an upright box round them; one
     * that was moved, turned or recoloured keeps the [frame] it had.
     */
    private fun select(pageIndex: Int, elements: List<PageItem>, frame: SelectionFrame? = null) {
        val entry = session.pages.getOrNull(pageIndex) ?: return
        var bounds = Bounds.EMPTY
        for (element in elements) bounds = bounds.union(element.model.bounds)
        val lone = elements.singleOrNull() as? VectorItem
        val loneWords = elements.singleOrNull() as? TextItem
        val fitted = frame ?: if (lone != null && lone.model.kind.isBox) {
            SelectionFrame.hugging(lone.model.width, lone.model.height, lone.model.transform)
        } else if (loneWords != null) {
            // A box of words is framed round its own outline, so its sides can be pulled to set its width.
            SelectionFrame.hugging(loneWords.model.width, loneWords.model.height, loneWords.model.transform)
        } else {
            SelectionFrame.around(bounds)
        }
        selection = Selection(pageIndex, elements, fitted)
        selectionDelta = Affine.IDENTITY
        // At rest a selection is drawn in its place in the stack, so moving it back and forth shows.
        entry.hidden = emptySet()
        reportSelection()
        surface.invalidate()
    }

    // ---- Things that lead somewhere ------------------------------------------------

    /**
     * What a tap at ([x], [y]) on a page would open or play: a web card, or
     * the mark of something that leads somewhere. With [wholeLinked], a tap
     * anywhere on such a thing counts, not only on its mark: as when reading.
     */
    private fun targetAt(pageIndex: Int, x: Float, y: Float, wholeLinked: Boolean): PageItem? {
        val entry = session.pages.getOrNull(pageIndex) ?: return null
        if (entry.load != PageEntry.Load.LOADED) return null
        val slop = TAP_SLOP * density / camera.scale
        return entry.elements.lastOrNull { item ->
            when {
                item.id in entry.hidden -> false
                item is WebItem -> {
                    val inverse = item.model.transform.inverse()
                    val lx = inverse?.mapX(x, y) ?: return@lastOrNull false
                    val ly = inverse.mapY(x, y)
                    lx in 0f..item.model.width && ly in 0f..item.model.height
                }
                item.model.link != null -> {
                    val badge = WebCards.badge(item.model.bounds)
                    badge.inset(-slop, -slop)
                    badge.contains(x, y) || (wholeLinked && hits(item, x, y, slop))
                }
                else -> false
            }
        }
    }

    /** True when ([x], [y]) lies on the item itself: on its ink or outline, or in its box. */
    private fun hits(item: PageItem, x: Float, y: Float, slop: Float): Boolean = when (item) {
        is InkElement -> Eraser.touches(item.model, Eraser.Sweep(x, y, x, y, slop))
        is VectorItem -> Sketcher.hit(item.model, x, y, slop)
        else -> item.model.bounds.contains(x, y)
    }

    private fun activate(item: PageItem) {
        val card = (item as? WebItem)?.model
        when {
            card != null && card.kind == WebKind.VIDEO -> callbacks?.onPlayVideo(card)
            card != null -> callbacks?.onOpenLink(card.url)
            else -> item.model.link?.let { callbacks?.onOpenLink(it) }
        }
    }

    /** Where something new goes: the middle of what is on screen, on the page there or the one in view. */
    private fun placeAt(): Pair<Int, Pair<Float, Float>>? {
        val viewX = width / 2f
        val viewY = (topInset + height - bottomReserve) / 2f
        var pageIndex = layout.pageAt(camera.toDocX(viewX), camera.toDocY(viewY))
        if (pageIndex < 0) pageIndex = reportedPage
        if (session.pages.getOrNull(pageIndex) == null) return null
        bindPage(pageIndex)
        return pageIndex to (toPageX(viewX) to toPageY(viewY))
    }

    /**
     * Puts a web card in the middle of what is on screen and selects it, so it
     * can be moved and sized straight away. One undo step.
     */
    fun placeWeb(
        kind: WebKind,
        url: String,
        title: String,
        description: String,
        site: String,
        image: String?,
        bitmap: Bitmap?,
    ): Boolean {
        commitText()
        clearSelection()
        val (pageIndex, middle) = placeAt() ?: return false
        val entry = session.pages[pageIndex]
        val page = entry.page.size
        val (w, h) = WebCards.defaultSize(kind, title.ifEmpty { url })
        val fit = min(1f, (page.width - TEXT_MARGIN * 2f) / w)
        val boxWidth = w * fit
        val boxHeight = h * fit
        val left = (middle.first - boxWidth / 2f).coerceIn(0f, max(0f, page.width - boxWidth))
        val top = (middle.second - boxHeight / 2f).coerceIn(0f, max(0f, page.height - boxHeight))
        val model = WebElement(
            id = Ids.next(),
            pageId = entry.id,
            z = session.nextZ(),
            kind = kind,
            url = url,
            title = title,
            description = description,
            site = site,
            image = image,
            width = boxWidth,
            height = boxHeight,
            transform = Affine.translation(left, top),
        )
        val item = WebItem(model, bitmap)
        editSelection(entry, emptyList(), listOf(item))
        select(pageIndex, listOf(item))
        return true
    }

    /** Puts an empty table of [rows] by [columns] in the middle of what is on screen, selected. One undo step. */
    fun placeTable(rows: Int, columns: Int): Boolean {
        commitText()
        clearSelection()
        val (pageIndex, middle) = placeAt() ?: return false
        val entry = session.pages[pageIndex]
        val page = entry.page.size
        var table = TableElement.blank(Ids.next(), entry.id, session.nextZ(), rows, columns, tools.text.size, tools.text.color, Affine.IDENTITY)
        // Wider than the page allows, the columns narrow to fit.
        val room = page.width - TEXT_MARGIN * 2f
        if (table.width > room) {
            val narrow = (room / columns).coerceAtLeast(TableElement.MIN_COLUMN)
            table = table.copy(columnWidths = FloatArray(columns) { narrow })
        }
        val left = (middle.first - table.width / 2f).coerceIn(0f, max(0f, page.width - table.width))
        val top = (middle.second - table.height / 2f).coerceIn(0f, max(0f, page.height - table.height))
        val item = TableItem(table.copy(transform = Affine.translation(left, top)))
        editSelection(entry, emptyList(), listOf(item))
        select(pageIndex, listOf(item))
        return true
    }

    /** Makes everything selected lead to [link], or to nowhere when null. One undo step; it stays selected. */
    fun linkSelection(link: String?) {
        val selected = selection ?: return
        val entry = session.pages.getOrNull(selected.pageIndex) ?: return
        val before = selected.elements.filter { it.model.link != link }
        if (before.isEmpty()) return
        val after = before.map { it.withLink(link) }
        editSelection(entry, before, after)
        val replaced = after.associateBy { it.id }
        select(selected.pageIndex, selected.elements.map { replaced[it.id] ?: it }, selected.frame)
    }

    /** Changes the table selected alone: its rows, its columns, its heading. One undo step; it stays selected. */
    fun editTable(change: (TableElement) -> TableElement) {
        val selected = selection ?: return
        val table = selected.elements.singleOrNull() as? TableItem ?: return
        val entry = session.pages.getOrNull(selected.pageIndex) ?: return
        val changed = Tables.fitted(change(table.model))
        if (changed == table.model) return
        val item = TableItem(changed)
        editSelection(entry, listOf(table), listOf(item))
        select(selected.pageIndex, listOf(item))
    }

    /** Takes the selection off its page to be drawn over everything while dragged, or puts it back in its place. */
    private fun liftSelection(selected: Selection, lift: Boolean) {
        val entry = session.pages.getOrNull(selected.pageIndex) ?: return
        entry.hidden = if (lift) selected.elements.mapTo(HashSet()) { it.id } else emptySet()
        surface.invalidate()
    }

    /**
     * Moves the selection back or forth in the stack of what is on its page.
     * One undo step; the selection stays selected.
     */
    fun arrangeSelection(action: Arrange) {
        val selected = selection ?: return
        val entry = session.pages.getOrNull(selected.pageIndex) ?: return
        if (entry.load != PageEntry.Load.LOADED) return
        val ids = selected.elements.mapTo(HashSet()) { it.id }
        val changes = Layers.arrange(entry.elements.map { it.model }, ids, action)
        if (changes.isEmpty()) return
        val before = entry.elements.filter { it.id in changes }
        val after = before.map { it.duplicated(it.id, it.model.pageId, changes.getValue(it.id), it.model.transform) }
        editSelection(entry, before, after)
        val restacked = after.associateBy { it.id }
        select(selected.pageIndex, selected.elements.map { restacked[it.id] ?: it }, selected.frame)
    }

    /**
     * Changes the look of the shapes and lines selected, as one undo step; the
     * rest of the selection is left as it is, and stays selected.
     */
    fun restyleSelection(change: (VectorElement) -> VectorElement) {
        val selected = selection ?: return
        val entry = session.pages.getOrNull(selected.pageIndex) ?: return
        val before = ArrayList<PageItem>()
        val after = ArrayList<PageItem>()
        for (item in selected.elements) {
            if (item !is VectorItem) continue
            val changed = change(item.model)
            if (changed == item.model) continue
            before += item
            after += VectorItem(changed)
        }
        if (before.isEmpty()) return
        editSelection(entry, before, after)
        val replaced = after.associateBy { it.id }
        // A line may change its course (a curve bows, an elbow turns), so its box is found afresh.
        val reshaped = after.any { (it.model as VectorElement).kind == VectorKind.LINE }
        select(selected.pageIndex, selected.elements.map { replaced[it.id] ?: it }, if (reshaped) null else selected.frame)
    }

    /** Ends the selection, leaving the ink where it is. */
    fun clearSelection() {
        if (selection == null) return
        dropSelection()
        surface.invalidate()
    }

    private fun dropSelection() {
        val selected = selection ?: return
        session.pages.getOrNull(selected.pageIndex)?.hidden = emptySet()
        selection = null
        selectionDelta = Affine.IDENTITY
        reportedBox = null
        callbacks?.onSelectionChanged(null)
    }

    private fun continueScale(viewX: Float, viewY: Float) {
        val selected = selection ?: return
        bindPage(selected.pageIndex)
        val frame = selected.frame
        val lone = selected.elements.singleOrNull() as? VectorItem
        if (lone != null && lone.model.kind.isBox) {
            // A lone shape is stretched by its corner to any width and height, its other corner staying put.
            selectionDelta = frame.stretchTo(toPageX(viewX), toPageY(viewY), VectorElement.MIN_SIDE * 4f)
            surface.invalidate()
            return
        }
        // The corner across from the handle stays where it is.
        val anchorX = frame.pointX(-frame.halfW, -frame.halfH)
        val anchorY = frame.pointY(-frame.halfW, -frame.halfH)
        val startDiagonal = (2f * hypot(frame.halfW, frame.halfH)).coerceAtLeast(1f)
        val diagonal = hypot(toPageX(viewX) - anchorX, toPageY(viewY) - anchorY)
        val factor = settleScale(selected, anchorX, anchorY, diagonal / startDiagonal)
            .coerceIn(MIN_SELECTION_SCALE, MAX_SELECTION_SCALE)
        selectionDelta = Affine.scale(factor, factor, anchorX, anchorY)
        surface.invalidate()
    }

    /**
     * A resize settled where it is worth settling. A lone box of words lands
     * on the letter sizes the text tool offers, its size shown as it goes;
     * anything else upright lands its far edges on the page's edges and
     * margins and on the edges of what is around it, or takes the width or
     * height of something there. A guide shows what it landed on.
     */
    private fun settleScale(selected: Selection, anchorX: Float, anchorY: Float, factor: Float): Float {
        clearSnapGuides()
        val words = loneWords(selected)
        if (words != null) {
            val transform = words.model.transform
            val size = words.model.fontSize * hypot(transform.a, transform.b)
            if (size <= 0f) return factor
            val settled = Snaps.letterSize(size * factor, Defaults.TEXT.sizes, LETTER_SIZE_SHARE)
            snapLabel = context.getString(R.string.text_size_points, settled.roundToInt())
            val frame = selected.frame
            snapLabelX = anchorX + (frame.pointX(frame.halfW, frame.halfH) - anchorX) * (settled / size)
            snapLabelY = anchorY + (frame.pointY(frame.halfW, frame.halfH) - anchorY) * (settled / size)
            return settled / size
        }
        if (abs(selected.frame.angle) > UPRIGHT) return factor
        var content = Bounds.EMPTY
        for (element in selected.elements) content = content.union(element.model.bounds)
        val settled = Snaps.scale(anchorX, anchorY, content, factor, snapTargetsFor(selected), SNAP_REACH * density / camera.scale)
        snapGuideX = settled.guideX
        snapGuideY = settled.guideY
        snapSameAs = settled.sameAs
        return settled.value
    }

    /** What a resize of [selected] can settle on: the page, and the things on it other than handwriting. */
    private fun snapTargetsFor(selected: Selection): Snaps.Targets {
        snapTargets?.let { return it }
        val entry = session.pages[selected.pageIndex]
        val ids = selected.elements.mapTo(HashSet()) { it.id }
        val others = entry.elements
            .filter { it.id !in ids && !(it is InkElement && it.model.shape == null) }
            .map { it.model.bounds }
        return Snaps.targets(entry.page.size.width, entry.page.size.height, others).also { snapTargets = it }
    }

    private fun clearSnapGuides() {
        snapGuideX = null
        snapGuideY = null
        snapSameAs = null
        snapLabel = null
    }

    /** The resize is over: nothing more to settle on until the next. */
    private fun endSnapping() {
        clearSnapGuides()
        snapTargets = null
    }

    /**
     * Turns the selection about its centre as the finger goes round it. Near
     * upright, square or any eighth of a turn, it settles there, so a slight
     * tilt never has to be fought.
     */
    private fun continueTurn(viewX: Float, viewY: Float) {
        val selected = selection ?: return
        val frame = selected.frame
        val centreX = camera.toViewX(layout.left(selected.pageIndex) + frame.cx)
        val centreY = camera.toViewY(layout.top(selected.pageIndex) + frame.cy)
        val turn = SelectionFrame.snapped(frame.angle + atan2(viewY - centreY, viewX - centreX) - turnStart) - frame.angle
        selectionDelta = Affine.rotation(turn, frame.cx, frame.cy)
        surface.invalidate()
    }

    private fun commitSelectionTransform() {
        endSnapping()
        val selected = selection ?: return
        val delta = selectionDelta
        selectionDelta = Affine.IDENTITY
        if (delta.isIdentity) {
            liftSelection(selected, false)
            return
        }
        val entry = session.pages.getOrNull(selected.pageIndex) ?: return
        val moved = selected.elements.map { it.withTransform(it.model.transform.then(delta)) }
        editSelection(entry, selected.elements, moved)
        select(selected.pageIndex, moved, selected.frame.after(delta))
    }

    fun deleteSelection() {
        val selected = selection ?: return
        val entry = session.pages.getOrNull(selected.pageIndex) ?: return
        val elements = selected.elements
        dropSelection()
        editSelection(entry, elements, emptyList())
        surface.invalidate()
    }

    fun duplicateSelection() {
        val selected = selection ?: return
        val entry = session.pages.getOrNull(selected.pageIndex) ?: return
        val offset = Affine.translation(DUPLICATE_OFFSET, DUPLICATE_OFFSET)
        val copies = selected.elements.map {
            it.duplicated(Ids.next(), entry.id, session.nextZ(), it.model.transform.then(offset))
        }
        dropSelection()
        editSelection(entry, emptyList(), copies)
        select(selected.pageIndex, copies, selected.frame.after(offset))
    }

    fun recolorSelection(colorArgb: Int) {
        val selected = selection ?: return
        val entry = session.pages.getOrNull(selected.pageIndex) ?: return
        // Ink takes the colour, and so does line art (an arrow). A sticker that is a picture
        // stays as it is, and stays selected.
        val recoloured = selected.elements.map { item ->
            when (item) {
                is InkElement -> item.withColor(colorArgb)
                is StickerItem -> recolouredSticker(item, colorArgb) ?: item
                is TextItem -> if (item.model.color == colorArgb) item else item.withColor(colorArgb)
                is ImageItem -> item
                is VectorItem -> if (item.model.style.strokeColor == colorArgb) item else item.withColor(colorArgb)
                is TableItem -> if (item.model.color == colorArgb) item else item.withColor(colorArgb)
                is WebItem -> item
            }
        }
        val before = selected.elements.filterIndexed { index, item -> recoloured[index] !== item }
        if (before.isEmpty()) return
        editSelection(entry, before, recoloured.filterIndexed { index, item -> selected.elements[index] !== item })
        select(selected.pageIndex, recoloured, selected.frame)
    }

    /** Changes how the boxes of words in the selection are set, as one undo step; the rest is left as it is. */
    fun restyleWords(edit: WordsEdit) {
        val selected = selection ?: return
        val entry = session.pages.getOrNull(selected.pageIndex) ?: return
        val changed = selected.elements.map { item ->
            if (item is TextItem && item.model.edited(edit) != item.model) item.restyled { it.edited(edit) } else item
        }
        val before = selected.elements.filterIndexed { index, item -> changed[index] !== item }
        if (before.isEmpty()) return
        editSelection(entry, before, changed.filterIndexed { index, item -> selected.elements[index] !== item })
        // The boxes may have grown or shrunk with their words, so the frame is fitted round them again.
        select(selected.pageIndex, changed)
    }

    /** The same sticker drawn in [colorArgb], or null when its art does not take a colour. */
    private fun recolouredSticker(item: StickerItem, colorArgb: Int): StickerItem? {
        val key = item.model.sticker
        if (!stickers.isTintable(key) || item.model.tint == colorArgb) return null
        // One small drawing, read from the app's own assets and kept from then on.
        val art = stickers.art(key, colorArgb) ?: return null
        return StickerItem(item.model.copy(tint = colorArgb), art)
    }

    /** The picture selected alone, or null. */
    fun selectedPicture(): ImageElement? = (selection?.elements?.singleOrNull() as? ImageItem)?.model

    /**
     * Puts another file in a selected picture's place, as one undo step: the
     * same box, the same erasing, its pixels [bitmap]. Used for a picture with
     * its background taken out. Nothing happens when that picture is no longer
     * selected.
     */
    fun replacePicture(pictureId: String, hash: String, bitmap: Bitmap?) {
        val selected = selection ?: return
        val old = selected.elements.singleOrNull() as? ImageItem ?: return
        if (old.id != pictureId) return
        val entry = session.pages.getOrNull(selected.pageIndex) ?: return
        val replaced = ImageItem(old.model.copy(blob = hash), bitmap)
        editSelection(entry, listOf(old), listOf(replaced))
        select(selected.pageIndex, listOf(replaced), selected.frame)
    }

    private fun editSelection(entry: PageEntry, removed: List<PageItem>, added: List<PageItem>) {
        ownEdit = true
        try {
            session.replaceInk(entry, removed, added)
        } finally {
            ownEdit = false
        }
    }

    /** The selection's box as it stands in the view now, a little bigger than what it holds. */
    private fun selectionViewFrame(selected: Selection): SelectionFrame {
        val frame = selected.frame.after(selectionDelta)
        val pad = SELECTION_PADDING * density
        return SelectionFrame(
            camera.toViewX(layout.left(selected.pageIndex) + frame.cx),
            camera.toViewY(layout.top(selected.pageIndex) + frame.cy),
            frame.halfW * camera.scale + pad,
            frame.halfH * camera.scale + pad,
            frame.angle,
        )
    }

    // ---- A lone line's handles ------------------------------------------------------

    /** The lone line selected, if a single line is all that is selected. */
    private fun loneLine(selected: Selection): VectorItem? =
        (selected.elements.singleOrNull() as? VectorItem)?.takeIf { it.model.kind == VectorKind.LINE }

    private fun loneWords(selected: Selection): TextItem? = selected.elements.singleOrNull() as? TextItem

    // A box of words whose width is being set by a side handle: the box as it was, and which side.
    private var widthOriginal: TextItem? = null
    private var widthSide = 0

    /**
     * Sets the width of the box of words being pulled by a side, so its far
     * side stays where it is and its words wrap within it. The width is then
     * the box's own: it no longer follows its words.
     */
    private fun continueWidth(viewX: Float, viewY: Float) {
        val selected = selection ?: return
        val original = widthOriginal ?: return
        val model = original.model
        val inverse = model.transform.inverse() ?: return
        val px = toPageX(viewX)
        val py = toPageY(viewY)
        val along = inverse.mapX(px, py)
        val least = max(model.fontSize * 1.5f, TextElement.MIN_SIDE)
        val settledAlong = settleSide(selected, model, along)
        val (width, origin) = if (widthSide > 0) {
            settledAlong.coerceIn(least, TextElement.MAX_SIDE) to model.transform
        } else {
            val left = settledAlong.coerceIn(model.width - TextElement.MAX_SIDE, model.width - least)
            (model.width - left) to Affine.translation(left, 0f).then(model.transform)
        }
        val resized = original.restyled { it.copy(width = width, transform = origin, autoWidth = false) }
        selected.elements = listOf(resized)
        selected.frame = SelectionFrame.hugging(resized.model.width, resized.model.height, resized.model.transform)
        surface.invalidate()
    }

    /**
     * Where the dragged side of an upright box of words settles, along its own
     * width: on the page's edges and margins and the edges of what is around
     * it, or, dragged by its right side, at the width of something there.
     */
    private fun settleSide(selected: Selection, model: TextElement, along: Float): Float {
        clearSnapGuides()
        val t = model.transform
        val scale = hypot(t.a, t.b)
        if (scale <= 0f || abs(t.b) > UPRIGHT * scale || t.a <= 0f) return along
        val reach = SNAP_REACH * density / camera.scale
        val targets = snapTargetsFor(selected)
        return if (widthSide > 0) {
            val settled = Snaps.width(t.e, along * scale, targets, reach)
            snapGuideX = settled.guideX
            snapSameAs = settled.sameAs
            settled.value / scale
        } else {
            val settled = Snaps.edge(t.e + along * scale, targets, reach)
            snapGuideX = settled.guideX
            (settled.value - t.e) / scale
        }
    }

    private fun commitWidth() {
        endSnapping()
        val selected = selection
        val original = widthOriginal
        widthOriginal = null
        if (selected == null || original == null) return
        val resized = selected.elements.single() as? TextItem ?: return
        val entry = session.pages.getOrNull(selected.pageIndex) ?: return
        if (resized === original) {
            liftSelection(selected, false)
            return
        }
        editSelection(entry, listOf(original), listOf(resized))
        select(selected.pageIndex, listOf(resized))
    }

    private fun abortWidth() {
        endSnapping()
        val selected = selection
        val original = widthOriginal
        widthOriginal = null
        if (selected == null || original == null) return
        selected.elements = listOf(original)
        selected.frame = SelectionFrame.hugging(original.model.width, original.model.height, original.model.transform)
        liftSelection(selected, false)
    }

    /**
     * Where a line's handles stand on its page: its start, its middle and its
     * end. The middle of a line of two points is halfway along it, ready to be
     * pulled into a bend; an elbow's middle is the middle of its middle run.
     */
    private fun lineHandles(item: VectorItem): List<PointF> {
        val e = item.model
        val p = e.points
        val n = e.pointCount
        val (mx, my) = when {
            e.lineType == LineType.ELBOW -> {
                val route = Sketcher.route(e)
                val a = route[route.size / 2 - 1]
                val b = route[route.size / 2]
                ((a.first + b.first) / 2f) to ((a.second + b.second) / 2f)
            }
            n >= 3 -> p[2 * (n / 2)] to p[2 * (n / 2) + 1]
            else -> ((p[0] + p[2]) / 2f) to ((p[1] + p[3]) / 2f)
        }
        val t = e.transform
        return listOf(p[0] to p[1], mx to my, p[2 * n - 2] to p[2 * n - 1]).map { (x, y) -> PointF(t.mapX(x, y), t.mapY(x, y)) }
    }

    /** The handles of the lone line selected, in the view; empty when the selection is anything else. */
    private fun lineHandlesInView(selected: Selection): List<PointF> {
        val line = loneLine(selected) ?: return emptyList()
        val originX = layout.left(selected.pageIndex)
        val originY = layout.top(selected.pageIndex)
        return lineHandles(line).map { PointF(camera.toViewX(originX + it.x), camera.toViewY(originY + it.y)) }
    }

    /** Which of the lone line's handles is under ([x], [y]) in the view, or -1. The ends come before the middle. */
    private fun lineHandleAt(selected: Selection, x: Float, y: Float): Int {
        val handles = lineHandlesInView(selected)
        if (handles.isEmpty()) return -1
        val reach = SelectionChrome.HANDLE_REACH * density
        for (index in intArrayOf(0, 2, 1)) {
            if (hypot(x - handles[index].x, y - handles[index].y) <= reach) return index
        }
        return -1
    }

    /** Moves the handle being dragged: an end goes where the finger is; the middle bends the line. */
    private fun continuePoint(viewX: Float, viewY: Float) {
        val selected = selection ?: return
        val original = pointOriginal ?: return
        bindPage(selected.pageIndex)
        val e = original.model
        val inverse = e.transform.inverse() ?: return
        val px = toPageX(viewX)
        val py = toPageY(viewY)
        val x = inverse.mapX(px, py)
        val y = inverse.mapY(px, py)
        // Pulled by its middle, a straight line bends into a curve, not a corner.
        selected.elements = listOf(VectorItem(LineEdits.moveHandle(e, pointIndex, x, y)))
        surface.invalidate()
    }

    private fun commitPoint() {
        val selected = selection ?: return
        val original = pointOriginal ?: return
        pointOriginal = null
        val changed = selected.elements.single()
        if (changed === original) {
            liftSelection(selected, false)
            return
        }
        val entry = session.pages.getOrNull(selected.pageIndex) ?: return
        editSelection(entry, listOf(original), listOf(changed))
        select(selected.pageIndex, listOf(changed))
    }

    /** The upright box in the view that holds the selection's box and its turning knob. */
    /**
     * What the editor's bar keeps clear of, in view pixels: the frame with its
     * handle and knob, and what is selected as it is drawn. A sketched outline
     * can wobble past the frame that hugs a shape's box, more so zoomed in.
     */
    private fun selectionViewBox(selected: Selection): RectF {
        val box = SelectionChrome.reach(selectionViewFrame(selected), density)
        var drawn = Bounds.EMPTY
        for (element in selected.elements) drawn = drawn.union(element.model.bounds)
        if (drawn.isEmpty) return box
        drawn = drawn.transformed(selectionDelta)
        val left = layout.left(selected.pageIndex)
        val top = layout.top(selected.pageIndex)
        box.union(
            camera.toViewX(left + drawn.left),
            camera.toViewY(top + drawn.top),
            camera.toViewX(left + drawn.right),
            camera.toViewY(top + drawn.bottom),
        )
        return box
    }

    /** Where the selection was last said to be, so the bar is told again only when that changes. */
    private var reportedBox: RectF? = null

    private fun reportSelection() {
        val selected = selection
        if (selected == null) {
            reportedBox = null
            callbacks?.onSelectionChanged(null)
            return
        }
        val box = selectionViewBox(selected)
        reportedBox = box
        callbacks?.onSelectionChanged(
            SelectionInfo(
                box.left, box.top, box.right, box.bottom, selected.elements.size,
                canRecolour = selected.elements.any {
                    it is InkElement || it is TextItem || it is VectorItem ||
                        (it is StickerItem && stickers.isTintable(it.model.sticker))
                },
                look = SelectionLook.of(selected.elements.filterIsInstance<VectorItem>().map { it.model }),
                link = selected.elements.map { it.model.link }.distinct().singleOrNull(),
                table = (selected.elements.singleOrNull() as? TableItem)?.model,
                picture = selected.elements.singleOrNull() is ImageItem,
                words = selected.elements.filterIsInstance<TextItem>().takeIf { it.isNotEmpty() }?.let { boxes ->
                    SelectionWords(
                        font = boxes.map { it.model.font }.distinct().singleOrNull(),
                        fontSize = boxes.first().model.fontSize,
                        look = boxes.first().model.look,
                    )
                },
            ),
        )
    }

    // ---- Shapes ----------------------------------------------------------------------

    private fun beginShape(event: MotionEvent) {
        mode = Mode.SHAPE
        shapeStartX = toPageX(event.x)
        shapeStartY = toPageY(event.y)
        shapeEndX = shapeStartX
        shapeEndY = shapeStartY
        // One wobble for the whole drag, so the outline does not shimmer while it is drawn.
        shapeSeed = Random.nextInt(1, Int.MAX_VALUE)
    }

    /** The shape or line the drag so far would make, or null while it is too small to be one. */
    private fun shapeDraft(pageId: String, id: String, z: Long): VectorElement? {
        if (hypot(shapeEndX - shapeStartX, shapeEndY - shapeStartY) < MIN_SHAPE_EXTENT) return null
        return VectorDrafts.drag(tools, tools.tool, id, pageId, z, shapeSeed, shapeStartX, shapeStartY, shapeEndX, shapeEndY)
    }

    private fun finishShape() {
        val entry = session.pages.getOrNull(gesturePage) ?: return
        val model = shapeDraft(entry.id, Ids.next(), session.nextZ()) ?: return
        session.addInk(entry, listOf(VectorItem(model)))
    }

    // ---- Picking things up with any tool ---------------------------------------------

    /**
     * The thing on a page at ([x], [y]), the topmost: a shape, a line, a
     * sticker, a box of words, a picture, a table or a card. Handwriting is
     * left to the lasso, so writing over words never picks them up.
     */
    private fun objectAt(pageIndex: Int, x: Float, y: Float): PageItem? {
        val entry = session.pages.getOrNull(pageIndex) ?: return null
        if (entry.load != PageEntry.Load.LOADED) return null
        val slop = TAP_SLOP * density / camera.scale
        return entry.elements.lastOrNull { item ->
            item.id !in entry.hidden &&
                !(item is InkElement && item.model.shape == null) &&
                hits(item, x, y, slop)
        }
    }

    /** A quick tap on a thing selects it, as the lasso's would. True when it did. */
    private fun pickUpTapped(quick: Boolean): Boolean {
        if (gestureMoved || !quick || dismissedSelection) return false
        val target = objectAt(gesturePage, toPageX(downX), toPageY(downY)) ?: return false
        select(gesturePage, listOf(target))
        return true
    }

    /**
     * The pen has been held still on a thing: the wet dot it was starting goes,
     * the thing is selected, and, still held, it is carried with the pen.
     */
    private fun pickUpHeld() {
        val target = holdTarget ?: return
        holdTarget = null
        if (mode != Mode.INK || gestureMoved) return
        strokeId?.let { id ->
            wet.cancelStroke(id)
            pending.remove(id)
            strokeId = null
        }
        select(gesturePage, listOf(target))
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        selection?.let { liftSelection(it, true) }
        mode = Mode.MOVE_SELECTION
    }

    private fun cancelHold() {
        if (holdTarget == null) return
        holdTarget = null
        removeCallbacks(holdToSelect)
    }

    private fun cancelStroke() {
        val id = strokeId ?: return
        wet.cancelStroke(id)
        pending.remove(id)
        strokeId = null
    }

    // ---- Writing to type -------------------------------------------------------------

    /**
     * The pen came down beside the box being typed in, with writing to type
     * on: what it writes is shown faintly and read into the box. False when
     * it came down beside the pages, where there is nothing to write on.
     */
    private fun beginScribble(event: MotionEvent): Boolean {
        val pageIndex = layout.pageAt(camera.toDocX(downX), camera.toDocY(downY))
        if (pageIndex < 0) return false
        val entry = session.pages.getOrNull(pageIndex) ?: return false
        // More writing: what came before waits for it, to be read together.
        removeCallbacks(readScribbles)
        requestUnbufferedDispatch(event)
        bindPage(pageIndex)
        beginInk(event, SCRIBBLE_BRUSH)
        strokeId?.let { pending[it] = Pending(entry.id, SCRIBBLE_BRUSH, scribble = true) }
        mode = Mode.SCRIBBLE
        return true
    }

    private fun keepScribble(pageId: String, stroke: Stroke) {
        val pageIndex = session.pages.indexOfFirst { it.id == pageId }
        if (pageIndex < 0) return
        val inputs = stroke.inputs
        val count = inputs.size
        if (count == 0) return
        val x = FloatArray(count)
        val y = FloatArray(count)
        val t = LongArray(count)
        val input = StrokeInput()
        for (i in 0 until count) {
            inputs.populate(i, input)
            x[i] = input.x
            y[i] = input.y
            t[i] = input.elapsedTimeMillis
        }
        scribbles += Scribbled(pageIndex, stroke, Scribble(x, y, t))
    }

    /**
     * Reads the writing beside the box into it, at the cursor, and lets the
     * faint writing go; [then] runs once it is in.
     */
    private fun readScribbled(then: (() -> Unit)?) {
        removeCallbacks(readScribbles)
        val reader = handwriting
        val now = typing
        val batch = scribbles.toList()
        if (batch.isEmpty() || reader == null || now == null) {
            scribbles.removeAll(batch)
            surface.invalidate()
            then?.invoke()
            return
        }
        var left = Float.MAX_VALUE
        var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        for (scribbled in batch) {
            for (i in scribbled.points.x.indices) {
                left = min(left, scribbled.points.x[i])
                right = max(right, scribbled.points.x[i])
                top = min(top, scribbled.points.y[i])
                bottom = max(bottom, scribbled.points.y[i])
            }
        }
        val field = now.field
        val at = field.selectionStart.coerceIn(0, field.length())
        val before = field.text.subSequence(0, at).toString()
        reader.read(batch.map { it.points }, before, right - left, bottom - top) { reading ->
            scribbles.removeAll(batch)
            surface.invalidate()
            if (reading != null && typing === now) {
                val text = spacedReading(before, reading)
                if (text.isNotEmpty()) {
                    val cursor = field.selectionStart.coerceIn(0, field.length())
                    field.text.insert(cursor, text)
                }
            }
            then?.invoke()
        }
    }

    /** Ends the typing, after reading in any writing still waiting beside the box. */
    private fun closeTyping() {
        if (scribbles.isEmpty()) commitText() else readScribbled { commitText() }
    }

    // ---- Pan, zoom, fling ------------------------------------------------------------

    private fun startPan(x: Float, y: Float) {
        mode = Mode.PAN
        panStartCamera = camera
        panStartX = x
        panStartY = y
    }

    /**
     * Across, the view follows the finger within the page, and past its side
     * edge the next page or the one before comes in after it. Past the first
     * or the last page there is nothing to come, and the page gives only a
     * little.
     */
    private fun panAcross(x: Float, y: Float) {
        val wanted = panStartCamera.panned(x - panStartX, y - panStartY)
        val held = clampedToPage(wanted)
        val over = wanted.offsetX - held.offsetX
        val another = (over > 0f && turnedPage > 0) || (over < 0f && turnedPage < layout.pageCount - 1)
        camera = held.copy(offsetX = held.offsetX + if (another) over else over * EDGE_GIVE)
    }

    /**
     * Across, the finger let go: far enough past the page's edge, or flicked
     * that way, the page turns. Otherwise it springs back, or, zoomed in and
     * flicked within the page, glides on inside it.
     */
    private fun settleAcross() {
        val tracker = velocity
        val vx = if (tracker != null) {
            tracker.computeCurrentVelocity(1000, maxFling)
            tracker.getXVelocity(activePointer)
        } else {
            0f
        }
        val held = clampedToPage(camera)
        val over = camera.offsetX - held.offsetX
        val target = turnAfterSwipe(
            page = turnedPage,
            pageCount = layout.pageCount,
            over = over,
            far = width * TURN_SHARE,
            slop = touchSlop.toFloat(),
            velocity = vx,
            flick = TURN_VELOCITY_DP * density,
        )
        when {
            target != turnedPage -> {
                val forward = target > turnedPage
                turnedPage = target
                animateAcross(pageCamera(target, camera.scale, forward))
            }
            abs(over) > 0.5f -> animateAcross(held)
            else -> fling()
        }
    }

    /** Across, moves the view to [target] smoothly, between pages if need be. */
    private fun animateAcross(target: Camera) {
        scroller.forceFinished(true)
        turning = true
        turnTarget = target
        scroller.startScroll(
            camera.offsetX.roundToInt(),
            camera.offsetY.roundToInt(),
            (target.offsetX - camera.offsetX).roundToInt(),
            (target.offsetY - camera.offsetY).roundToInt(),
            TURN_MILLIS,
        )
        surface.postInvalidateOnAnimation()
    }

    private fun beginPinch(event: MotionEvent) {
        mode = Mode.PINCH
        settled = false
        gestureMoved = false
        pinchA = event.getPointerId(0)
        pinchB = event.getPointerId(1)
        pinchStartSpan = spanOf(event).coerceAtLeast(1f)
        pinchStartFocusX = (event.getX(0) + event.getX(1)) / 2f
        pinchStartFocusY = (event.getY(0) + event.getY(1)) / 2f
        pinchStartCamera = camera
    }

    private fun continuePinch(event: MotionEvent) {
        val a = event.findPointerIndex(pinchA)
        val b = event.findPointerIndex(pinchB)
        if (a < 0 || b < 0) return
        val span = hypot(event.getX(a) - event.getX(b), event.getY(a) - event.getY(b)).coerceAtLeast(1f)
        val focusX = (event.getX(a) + event.getX(b)) / 2f
        val focusY = (event.getY(a) + event.getY(b)) / 2f
        if (abs(span - pinchStartSpan) > touchSlop ||
            hypot(focusX - pinchStartFocusX, focusY - pinchStartFocusY) > touchSlop
        ) {
            gestureMoved = true
        }
        if (!gestureMoved) return
        val scale = (pinchStartCamera.scale * span / pinchStartSpan).coerceIn(minScale(), maxScale())
        camera = pinchStartCamera
            .zoomedTo(scale, pinchStartFocusX, pinchStartFocusY)
            .panned(focusX - pinchStartFocusX, focusY - pinchStartFocusY)
        clampCamera()
        surface.invalidate()
    }

    private fun spanOf(event: MotionEvent): Float =
        hypot(event.getX(0) - event.getX(1), event.getY(0) - event.getY(1))

    /** A zoom gesture ended: recordings may be redone at the final zoom. */
    private fun settle() {
        if (!settled) {
            settled = true
            surface.invalidate()
        }
    }

    private fun fling() {
        val tracker = velocity ?: return
        tracker.computeCurrentVelocity(1000, maxFling)
        val vx = tracker.getXVelocity(activePointer)
        val vy = tracker.getYVelocity(activePointer)
        if (hypot(vx, vy) < minFling) return
        scroller.fling(
            camera.offsetX.roundToInt(),
            camera.offsetY.roundToInt(),
            vx.roundToInt(),
            vy.roundToInt(),
            Int.MIN_VALUE / 2,
            Int.MAX_VALUE / 2,
            Int.MIN_VALUE / 2,
            Int.MAX_VALUE / 2,
        )
        surface.postInvalidateOnAnimation()
    }

    private fun stepScroller() {
        if (!scroller.computeScrollOffset()) {
            if (turning) {
                turning = false
                camera = turnTarget
                clampCamera()
            }
            return
        }
        val wanted = camera.copy(offsetX = scroller.currX.toFloat(), offsetY = scroller.currY.toFloat())
        if (turning) {
            camera = wanted
            if (scroller.isFinished) {
                turning = false
                camera = turnTarget
                clampCamera()
            } else {
                surface.postInvalidateOnAnimation()
            }
            return
        }
        camera = wanted
        clampCamera()
        // An axis is done when it reached its target or ran into the edge of
        // the document. The scroll ends when both are.
        val doneX = camera.offsetX != wanted.offsetX || scroller.currX == scroller.finalX
        val doneY = camera.offsetY != wanted.offsetY || scroller.currY == scroller.finalY
        if (doneX && doneY) scroller.forceFinished(true) else surface.postInvalidateOnAnimation()
    }

    // ---- Mouse, trackpad and pen hover -----------------------------------------------

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (!cameraReady) return super.onGenericMotionEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_SCROLL &&
            event.isFromSource(InputDevice.SOURCE_CLASS_POINTER)
        ) {
            val vertical = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
            val horizontal = event.getAxisValue(MotionEvent.AXIS_HSCROLL)
            if (pageFlow == PageFlow.HORIZONTAL && event.metaState and android.view.KeyEvent.META_CTRL_ON == 0) {
                // Across, a turn of the wheel turns the page.
                val step = if (vertical != 0f) -vertical else horizontal
                val next = (turnedPage + if (step > 0f) 1 else -1).coerceIn(0, layout.pageCount - 1)
                if (step != 0f && next != turnedPage && !turning) {
                    val forward = next > turnedPage
                    turnedPage = next
                    animateAcross(pageCamera(next, camera.scale, forward))
                }
                return true
            }
            scroller.forceFinished(true)
            if (event.metaState and android.view.KeyEvent.META_CTRL_ON != 0) {
                val scale = (camera.scale * WHEEL_ZOOM_STEP.pow(vertical)).coerceIn(minScale(), maxScale())
                camera = camera.zoomedTo(scale, event.x, event.y)
            } else {
                val step = WHEEL_SCROLL_DP * density
                camera = camera.panned(-horizontal * step, vertical * step)
            }
            clampCamera()
            surface.invalidate()
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        if (locked || tools.tool == Tool.HAND) return super.onHoverEvent(event)
        if (event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS ||
            event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER
        ) {
            when (event.actionMasked) {
                MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> showCursor(
                    event.x,
                    event.y,
                    eraser = tools.tool == Tool.ERASER ||
                        event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER ||
                        event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY != 0,
                )
                MotionEvent.ACTION_HOVER_EXIT -> cursor.hide()
            }
        }
        return super.onHoverEvent(event)
    }

    /** Puts the ring that follows the pen at a point of the view, sized for the tool it stands for. */
    private fun showCursor(x: Float, y: Float, eraser: Boolean) {
        val radius = if (eraser) {
            tools.eraserRadius * camera.scale
        } else {
            val brush = tools.brush()
            if (brush == null) {
                cursor.hide()
                return
            }
            max(1.5f * density, brush.size * camera.scale / 2f)
        }
        val page = layout.pageAt(camera.toDocX(x), camera.toDocY(y))
        val onDark = page < 0 || session.pages.getOrNull(page)?.page?.paper?.tone?.dark == true
        cursor.show(x, y, radius, if (onDark) OVERLAY_ON_DARK else OVERLAY_ON_LIGHT, filled = eraser)
    }

    /**
     * The ring that follows a hovering pen or shows the reach of the eraser.
     *
     * It is a small view of its own, moved about by translation, so that a pen
     * hovering over a full page repaints this ring and nothing else. Drawn on
     * the page itself it would have every stroke redrawn on every frame.
     */
    private inner class CursorView(context: Context) : View(context) {
        private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.25f * density
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private var radius = 0f
        private var ink = 0
        private var filled = false

        init {
            isInvisible = true
        }

        fun show(x: Float, y: Float, radius: Float, color: Int, filled: Boolean) {
            val half = ceil(radius + outline.strokeWidth).toInt() + 1
            if (layoutParams.width != half * 2) layoutParams = LayoutParams(half * 2, half * 2)
            if (this.radius != radius || ink != color || this.filled != filled) {
                this.radius = radius
                ink = color
                this.filled = filled
                invalidate()
            }
            translationX = x - half
            translationY = y - half
            if (!isVisible) isVisible = true
        }

        fun hide() {
            // Invisible, not gone: the ring keeps its place in the layout and nothing is measured again.
            if (isVisible) isInvisible = true
        }

        override fun onDraw(canvas: Canvas) {
            val middle = width / 2f
            if (filled) {
                fill.color = (ink and 0x00FFFFFF) or 0x1F000000
                canvas.drawCircle(middle, middle, radius, fill)
            }
            outline.color = ink
            canvas.drawCircle(middle, middle, radius, outline)
        }
    }

    // ---- Drawing ---------------------------------------------------------------------

    private inner class Surface(context: Context) : View(context) {
        private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
        private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val dashes = DashPathEffect(floatArrayOf(7f * density, 5f * density), 0f)
        private val path = Path()
        private val chrome = SelectionChrome(density)
        private val scribbleRenderer = CanvasStrokeRenderer.create()
        private val scribbleMatrix = Matrix()
        private val guide = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val labelBack = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6202124.toInt() }
        private val labelText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = 12f * density
            isFakeBoldText = false
        }
        private val vectors = VectorPainter()
        private val scaleMatrix = Matrix()
        private val overlayMatrix = Matrix()

        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(if (darkChrome) SURROUND_DARK else SURROUND)
            if (!cameraReady) return
            stepScroller()

            val scale = camera.scale
            val range = if (horizontal) {
                layout.visiblePages(camera.toDocX(0f), camera.toDocX(width.toFloat()))
            } else {
                layout.visiblePages(camera.toDocY(0f), camera.toDocY(height.toFloat()))
            }
            if (range != focusRange) {
                focusRange = range
                if (!range.isEmpty()) session.setFocus(range.first, range.last)
                releaseFarLayers(range)
            }
            reportViewport(range)

            val hardware = canvas.isHardwareAccelerated
            for (index in range) {
                val entry = session.pages.getOrNull(index) ?: continue
                val page = entry.page
                val left = camera.toViewX(layout.left(index))
                val top = camera.toViewY(layout.top(index))
                val right = left + page.size.width * scale
                val bottom = top + page.size.height * scale

                // One tight shadow, cast downward, tinted to the surround.
                shadow.color = page.paper.tone.argb
                shadow.setShadowLayer(5f * density, 0f, 2f * density, if (darkChrome) PAGE_SHADOW_DARK else PAGE_SHADOW)
                canvas.drawRect(left, top, right, bottom, shadow)

                val pdfBitmap = page.pdf?.let { ref ->
                    pdfPages.get(ref, page.size.width * scale) { invalidate() }
                }
                canvas.withTranslation(left, top) {
                    scale(scale, scale)
                    if (hardware) {
                        layers.getOrPut(entry.id, ::PageLayer).draw(this, entry, painter, scale, settled, pdfBitmap)
                    } else {
                        scaleMatrix.setScale(scale, scale)
                        clipRect(0f, 0f, page.size.width, page.size.height)
                        painter.drawBackground(this, page, pdfBitmap, max(PagePainter.RULE_WIDTH, 1f / scale))
                        painter.drawInk(this, page, entry.elements, 0, entry.elements.size, scaleMatrix, entry.hidden)
                    }
                }
            }
            drawSelection(canvas)
            drawScribbles(canvas)
            placeTyping()
            drawTypingTable(canvas)
            drawTypingFrame(canvas)
            drawLasso(canvas)
            drawShapePreview(canvas)
        }

        private fun releaseFarLayers(range: IntRange) {
            if (range.isEmpty() || layers.size <= KEPT_LAYERS) return
            val keep = HashSet<String>()
            for (index in (range.first - 2)..(range.last + 2)) {
                session.pages.getOrNull(index)?.let { keep += it.id }
            }
            layers.keys.filter { it !in keep }.forEach { layers.remove(it)?.release() }
        }

        private fun reportViewport(range: IntRange) {
            val page = if (range.isEmpty()) 0 else {
                // The page that covers the middle of the screen; across, the page turned to once it is at rest.
                val middle = if (horizontal && !turning) {
                    turnedPage
                } else {
                    layout.nearestPageAt(camera.toDocX(width / 2f), camera.toDocY(height / 2f))
                }
                middle.coerceIn(range.first, range.last)
            }
            val zoom = (camera.scale / fitScale * 100f).roundToInt()
            if (page != reportedPage || zoom != reportedZoom) {
                reportedPage = page
                reportedZoom = zoom
                callbacks?.onViewportChanged(page, zoom)
            }
        }

        private fun overlayColor(pageIndex: Int): Int {
            val dark = session.pages.getOrNull(pageIndex)?.page?.paper?.tone?.dark ?: false
            return if (dark) OVERLAY_ON_DARK else OVERLAY_ON_LIGHT
        }

        /** A dashed frame round the box being typed in, a little away from the words. */
        /** While a table's cell is typed in, the table itself, its other words in place and that cell's left to the field. */
        private fun drawTypingTable(canvas: Canvas) {
            val now = typing ?: return
            val cell = now.cell ?: return
            val entry = session.pages.getOrNull(now.pageIndex) ?: return
            val current = entry.elements.firstOrNull { it.id == cell.item.id } as? TableItem ?: cell.item
            val shown = TableItem(current.model.withCell(cell.row, cell.column, ""))
            canvas.withTranslation(camera.toViewX(layout.left(now.pageIndex)), camera.toViewY(layout.top(now.pageIndex))) {
                scale(camera.scale, camera.scale)
                shown.matrix?.let { concat(it) }
                Tables.draw(this, shown, entry.page.paper.tone.dark)
            }
        }

        private fun drawTypingFrame(canvas: Canvas) {
            val now = typing ?: return
            val field = now.field
            val room = TYPING_FRAME * density
            val height = max(field.height.toFloat(), now.fontSize * TextLayouts.LINE_SPACING)
            outline.color = overlayColor(now.pageIndex)
            outline.strokeWidth = 1.5f * density
            outline.pathEffect = dashes
            // Drawn turned with the words, about the box's top-left corner, as the field itself is.
            canvas.withRotation(field.rotation, field.translationX, field.translationY) {
                drawRoundRect(
                    field.translationX - room,
                    field.translationY - room,
                    field.translationX + field.width * field.scaleX + room,
                    field.translationY + height * field.scaleY + room,
                    4f * density,
                    4f * density,
                    outline,
                )
            }
            outline.pathEffect = null
        }

        private fun drawSelection(canvas: Canvas) {
            val selected = selection ?: return
            val entry = session.pages.getOrNull(selected.pageIndex) ?: return
            val page = entry.page
            val scale = camera.scale
            val originX = camera.toViewX(layout.left(selected.pageIndex))
            val originY = camera.toViewY(layout.top(selected.pageIndex))
            // While it is dragged, the selection is lifted off the page and drawn here, over everything.
            if (entry.hidden.isNotEmpty()) canvas.withTranslation(originX, originY) {
                scale(scale, scale)
                clipRect(0f, 0f, page.size.width, page.size.height)
                val delta = selectionDelta
                overlayMatrix.setValues(
                    floatArrayOf(delta.a, delta.c, delta.e, delta.b, delta.d, delta.f, 0f, 0f, 1f),
                )
                concat(overlayMatrix)
                overlayMatrix.postScale(scale, scale)
                painter.drawInk(this, page, selected.elements, 0, selected.elements.size, overlayMatrix)
            }

            chrome.draw(
                canvas,
                selectionViewFrame(selected),
                overlayColor(selected.pageIndex),
                darkPaper = page.paper.tone.dark,
                turning = mode == Mode.ROTATE_SELECTION,
                resizable = loneLine(selected) == null,
                sides = loneWords(selected) != null && mode != Mode.ROTATE_SELECTION,
            )
            if (mode == Mode.SCALE_SELECTION || mode == Mode.TEXT_WIDTH) drawSnapGuides(canvas, selected.pageIndex, page)
            // A lone line also shows its ends and its middle, to stretch it and bend it by.
            val handles = lineHandlesInView(selected)
            if (handles.isNotEmpty() && mode != Mode.MOVE_SELECTION && mode != Mode.ROTATE_SELECTION && mode != Mode.SCALE_SELECTION) {
                chrome.drawPoints(canvas, handles, overlayColor(selected.pageIndex), page.paper.tone.dark)
            }
            // The bar follows the selection wherever it goes on screen: dragged, turned, or carried
            // along as the pages scroll and zoom.
            if (selectionViewBox(selected) != reportedBox) reportSelection()
        }

        /** Writing beside the box being typed in, faint, until it is read into the box. */
        private fun drawScribbles(canvas: Canvas) {
            if (scribbles.isEmpty()) return
            val scale = camera.scale
            scribbleMatrix.setScale(scale, scale)
            for (scribbled in scribbles) {
                val originX = camera.toViewX(layout.left(scribbled.pageIndex))
                val originY = camera.toViewY(layout.top(scribbled.pageIndex))
                canvas.withTranslation(originX, originY) {
                    scale(scale, scale)
                    scribbleRenderer.draw(this, scribbled.stroke, scribbleMatrix)
                }
            }
        }

        /**
         * Where a resize has settled: a line across the page at the edge or
         * margin it landed on, a dashed frame round the thing whose size it
         * took, or the letter size a box of words now has.
         */
        private fun drawSnapGuides(canvas: Canvas, pageIndex: Int, page: Page) {
            val colour = overlayColor(pageIndex)
            val left = layout.left(pageIndex)
            val top = layout.top(pageIndex)
            guide.color = colour
            guide.strokeWidth = 1f * density
            snapGuideX?.let { x ->
                val vx = camera.toViewX(left + x)
                canvas.drawLine(vx, camera.toViewY(top), vx, camera.toViewY(top + page.size.height), guide)
            }
            snapGuideY?.let { y ->
                val vy = camera.toViewY(top + y)
                canvas.drawLine(camera.toViewX(left), vy, camera.toViewX(left + page.size.width), vy, guide)
            }
            snapSameAs?.let { box ->
                guide.pathEffect = dashes
                canvas.drawRoundRect(
                    camera.toViewX(left + box.left),
                    camera.toViewY(top + box.top),
                    camera.toViewX(left + box.right),
                    camera.toViewY(top + box.bottom),
                    4f * density,
                    4f * density,
                    guide,
                )
                guide.pathEffect = null
            }
            snapLabel?.let { text ->
                // The size just past the corner being dragged, in a small dark tag.
                val x = camera.toViewX(left + snapLabelX) + 14f * density
                val y = camera.toViewY(top + snapLabelY) + 14f * density
                val padX = 8f * density
                val height = 24f * density
                val width = labelText.measureText(text) + padX * 2f
                canvas.drawRoundRect(x, y, x + width, y + height, height / 2f, height / 2f, labelBack)
                val baseline = y + height / 2f - (labelText.descent() + labelText.ascent()) / 2f
                canvas.drawText(text, x + padX, baseline, labelText)
            }
        }

        private fun drawLasso(canvas: Canvas) {
            if (mode != Mode.LASSO || lassoX.size < 2) return
            path.rewind()
            for (i in 0 until lassoX.size) {
                val x = camera.toViewX(pageOriginX + lassoX[i])
                val y = camera.toViewY(pageOriginY + lassoY[i])
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            outline.color = overlayColor(gesturePage)
            outline.strokeWidth = 1.5f * density
            outline.pathEffect = dashes
            outline.strokeCap = Paint.Cap.ROUND
            outline.strokeJoin = Paint.Join.ROUND
            canvas.drawPath(path, outline)
            outline.pathEffect = null
        }

        /** The shape or line being dragged out, drawn as it will be. */
        private fun drawShapePreview(canvas: Canvas) {
            if (mode != Mode.SHAPE) return
            val entry = session.pages.getOrNull(gesturePage) ?: return
            val draft = shapeDraft(entry.id, "draft", 0L) ?: return
            val item = VectorItem(draft)
            canvas.withTranslation(camera.toViewX(pageOriginX), camera.toViewY(pageOriginY)) {
                scale(camera.scale, camera.scale)
                item.matrix?.let { concat(it) }
                vectors.draw(this, item)
            }
        }
    }

    /** A growable float array, to keep lasso points without boxing. */
    private class FloatBuffer {
        private var data = FloatArray(128)
        var size = 0
            private set

        operator fun get(index: Int): Float = data[index]

        fun add(value: Float) {
            if (size == data.size) data = data.copyOf(size * 2)
            data[size++] = value
        }

        fun clear() {
            size = 0
        }

        fun toArray(): FloatArray = data.copyOf(size)
    }

    private companion object {
        /** A sticker is never placed larger than this share of the page it goes on. */
        const val STICKER_PAGE_SHARE = 0.9f

        /** A picture arrives at most this share of the page across, or down. */
        const val PICTURE_PAGE_SHARE = 0.6f

        /** How far, in page points, a box of words keeps from the page's right edge as it grows. */
        const val TEXT_MARGIN = 24f

        /** A tap this close to words, in page points, opens them. */
        const val TEXT_HIT_SLOP = 6f

        /** A touch this close to the box being typed in, in dp, still belongs to it. */
        const val TYPING_REACH = 14f

        /** Some ten pages of prose; three bytes a character at most keeps it within what one box stores. */
        const val MAX_TYPED_CHARS = 6000

        /** How far the frame round the box being typed in stands from the words, in dp. */
        const val TYPING_FRAME = 6f

        /** Room kept below the box being typed in when the keyboard pushes the page up, in dp. */
        const val TYPING_REVEAL = 28f
        const val SELECTED_WORDS = 0x553B82F6

        const val SURROUND = 0xFFF1F1F3.toInt()
        const val PAGE_SHADOW = 0x24101828
        const val SURROUND_DARK = 0xFF141413.toInt()
        const val PAGE_SHADOW_DARK = 0x8C000000.toInt()
        const val OVERLAY_ON_LIGHT = 0xFF1B1C20.toInt()
        const val OVERLAY_ON_DARK = 0xFFF4F4F6.toInt()

        const val FAR = 1e6f
        const val HALF_PI = (PI / 2).toFloat()
        const val TWO_PI = (2 * PI).toFloat()

        /** A finger stroke younger than this gives way to a second finger. */
        const val FINGER_GRACE_MILLIS = 180L
        const val TAP_MILLIS = 300L

        /** How long a pen must rest on a thing to pick it up instead of writing. */
        const val HOLD_TO_SELECT_MILLIS = 450L

        /** How long the pen must rest after writing beside a box of words before the writing is read. */
        const val SCRIBBLE_PAUSE_MILLIS = 650L

        /** Writing to be read is shown in a quiet blue, so it is plainly not ink on the page. */
        val SCRIBBLE_BRUSH = BrushSpec(BrushKind.BALLPOINT, 0xFF6F8FD0.toInt(), 1.8f)

        /** How near, in dp on screen, a resize must come to a line or a size to settle on it. */
        const val SNAP_REACH = 8f

        /** How near, as a share, a letter size must come to one on offer to settle on it. */
        const val LETTER_SIZE_SHARE = 0.06f

        /** Turned less than this, in radians, a selection counts as upright. */
        const val UPRIGHT = 0.002f
        const val SCROLL_TO_PAGE_MILLIS = 260

        const val SELECTION_PADDING = 8f

        /** How near a tap must land to a line to pick it up, in dp. */
        const val TAP_SLOP = 10f
        const val MIN_SELECTION_SCALE = 0.2f
        const val MAX_SELECTION_SCALE = 6f
        const val DUPLICATE_OFFSET = 14f
        const val MIN_SHAPE_EXTENT = 3f

        /** Across, how much of the view's width a page must be pulled past its edge to turn. */
        const val TURN_SHARE = 0.18f

        /** Across, a flick at least this fast turns the page whatever the distance, in dp a second. */
        const val TURN_VELOCITY_DP = 420f
        const val TURN_MILLIS = 320

        /** Past the first or the last page, the share of the finger's travel the page follows. */
        const val EDGE_GIVE = 0.3f

        const val WHEEL_ZOOM_STEP = 1.12f
        const val WHEEL_SCROLL_DP = 64f
        const val KEPT_LAYERS = 8
    }
}
