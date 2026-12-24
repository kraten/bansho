package app.bansho.ui

import app.bansho.ui.editor.tray.WriteToTypeControl
import app.bansho.ui.editor.tray.CutoutNotice
import app.bansho.ui.editor.tray.WriteToTypeOffer
import kotlinx.coroutines.flow.MutableStateFlow
import app.bansho.ui.editor.tray.LocalWriteToType
import app.bansho.handwriting.WriteToType
import androidx.compose.runtime.CompositionLocalProvider
import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.bansho.cutout.Cutouts
import app.bansho.data.PictureImporter
import app.bansho.editor.Defaults
import app.bansho.editor.EditorSession
import app.bansho.editor.EraserMode
import app.bansho.editor.FingerMode
import app.bansho.editor.Tool
import app.bansho.editor.ToolState
import app.bansho.ink.SelectionInfo
import app.bansho.ink.SelectionLook
import app.bansho.ink.SelectionWords
import app.bansho.model.Affine
import app.bansho.model.FillStyle
import app.bansho.model.LineHead
import app.bansho.model.LineType
import app.bansho.model.PageSize
import app.bansho.model.Paper
import app.bansho.model.PaperTemplate
import app.bansho.model.PaperTone
import app.bansho.model.ShapeKind
import app.bansho.model.StrokeStyle
import app.bansho.model.TableElement
import app.bansho.model.TextLook
import app.bansho.model.VectorKind
import app.bansho.model.VectorStyle
import app.bansho.settings.PageFlow
import app.bansho.stickers.StickerMarks
import app.bansho.stickers.StickerShelf
import app.bansho.ui.editor.EditorCallbacks
import app.bansho.ui.editor.EditorScreen
import app.bansho.ui.editor.EditorUiState
import app.bansho.ui.editor.ExportState
import app.bansho.ui.editor.PageInfo
import app.bansho.ui.editor.ThumbnailSource
import app.bansho.ui.editor.watchAddress
import app.bansho.ui.theme.BanshoTheme
import app.bansho.ui.theme.Tone
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The editor's chrome, rendered and clicked for real. The writing surface is
 * replaced by a picture of a page, because the ink engine's native code does
 * not run on a desktop JVM; everything around it is the production code.
 */
@OptIn(ExperimentalRoborazziApi::class, ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = TABLET)
class EditorScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val log = ArrayList<String>()
    private val paper = Paper(PaperTemplate.RULED, PaperTone.WHITE)
    private val pages = List(5) { PageInfo("p$it", it + 1, paper, PageSize.A4, version = 0) }

    private var state by mutableStateOf(
        EditorUiState(
            status = EditorSession.Status.READY,
            title = "Organic Chemistry",
            pages = pages,
            currentPage = 1,
            zoomPercent = 100,
            tools = ToolState(),
            canUndo = true,
            canRedo = false,
            selection = null,
            saveFailed = false,
            export = ExportState.Idle,
        ),
    )

    private val callbacks = EditorCallbacks(
        back = { log += "back" },
        rename = { log += "rename:$it" },
        setTools = { change -> state = state.copy(tools = change(state.tools)) },
        undo = { log += "undo" },
        redo = { log += "redo" },
        goToPage = { log += "goto:$it" },
        addPage = { log += "add:$it" },
        duplicatePage = { log += "duplicatePage:$it" },
        deletePage = { log += "deletePage:$it" },
        movePage = { from, to -> log += "move:$from>$to" },
        setPaper = { index, paper -> log += "paper:$index:${paper.template}:${paper.tone}" },
        fitWidth = { log += "fit" },
        exportPdf = { log += "export" },
        dismissExport = { log += "dismissExport" },
        share = { log += "share" },
        deleteSelection = { log += "selection:delete" },
        duplicateSelection = { log += "selection:duplicate" },
        recolorSelection = { log += "selection:colour:${Integer.toHexString(it)}" },
        restyleWords = { log += "words:$it" },
        arrangeSelection = { log += "selection:arrange:$it" },
        restyleSelection = { log += "selection:style:$it" },
        clearSelection = { log += "selection:done" },
        clearPage = { log += "clear:$it" },
        placeSticker = { key, tint -> log += if (tint == 0) "sticker:$key" else "sticker:$key:${Integer.toHexString(tint)}" },
        setLocked = { locked ->
            log += "locked:$locked"
            state = state.copy(locked = locked)
        },
        setPageFlow = { flow ->
            log += "flow:$flow"
            state = state.copy(pageFlow = flow)
        },
        addPicture = { log += "picture" },
        addWeb = { url, preview -> log += "web:$url:$preview" },
        addTable = { rows, columns -> log += "table:${rows}x$columns" },
        linkSelection = { log += "link:$it" },
        editTable = { change ->
            val table = state.selection?.table
            if (table != null) {
                val changed = change(table)
                log += "table:${changed.rows}x${changed.columns}:${changed.header}"
                state = state.copy(selection = state.selection?.copy(table = changed))
            }
        },
        dismissPictureFailure = {
            log += "pictureFailureRead"
            state = state.copy(pictureFailure = null)
        },
        removeBackground = { log += "selection:cutout" },
        dismissCutoutFailure = {
            log += "cutoutFailureRead"
            state = state.copy(cutoutFailure = null)
        },
    )

    /** The stickers that ship with the app, read from its assets as on a device. */
    private val stickers = StickerShelf(ApplicationProvider.getApplicationContext<Application>().assets)

    private val thumbnails = object : ThumbnailSource {
        override suspend fun load(pageId: String, version: Int): Bitmap =
            Fixtures.pagePicture(paper, PageSize.A4, seed = pageId.hashCode(), width = 240)
    }

    private fun show(dark: Boolean = false, write: WriteToTypeControl? = null) {
        val page = Fixtures.pagePicture(paper, PageSize.A4, seed = 7, width = 1100)
        // The app reads these two as it starts, so the tray has them from its first frame. So does the test.
        stickers.art(StickerMarks.FACE)
        stickers.art(StickerMarks.ARROW, Defaults.INK_BLUE)
        compose.setContent {
            CompositionLocalProvider(LocalWriteToType provides write) {
                BanshoTheme(dark = dark) {
                    EditorScreen(state, callbacks, thumbnails, stickers) { modifier ->
                        Box(modifier.background(Tone.Canvas), contentAlignment = Alignment.TopCenter) {
                            Image(
                                bitmap = page.asImageBitmap(),
                                contentDescription = "Page",
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier
                                    .padding(top = 16.dp)
                                    .fillMaxHeight(1.6f)
                                    .aspectRatio(PageSize.A4.width / PageSize.A4.height),
                            )
                        }
                    }
                }
            }
        }
    }

    private fun capture(name: String) = compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")

    /** Captures the whole screen, menus and dialogs included, once the interface has settled. */
    private fun captureScreen(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test
    fun aNotebookOpensWithNothingInHand() {
        show()
        for (name in listOf("Pen", "Ballpoint", "Highlighter", "Eraser", "Text")) {
            compose.onNodeWithContentDescription(name).assertIsNotSelected()
        }
        compose.onNodeWithContentDescription("Tool settings").assertDoesNotExist()
        compose.onNodeWithText("2 of 5").assertIsDisplayed()
        capture("editor-pen")
    }

    @Test
    fun everyToolCanBePickedUp() {
        show()
        val names = mapOf(
            Tool.BALLPOINT to "Ballpoint",
            Tool.HIGHLIGHTER to "Highlighter",
            Tool.ERASER to "Eraser",
            Tool.SHAPE to "Shapes",
            Tool.PEN to "Pen",
        )
        for ((tool, name) in names) {
            compose.onNodeWithContentDescription(name).performClick()
            compose.waitForIdle()
            assertThat(state.tools.tool).isEqualTo(tool)
            compose.onNodeWithContentDescription(name).assertIsSelected()
            capture("editor-tool-${tool.id}")
        }
    }

    /** Nothing is in hand when a notebook opens: one tap picks the pen up with its menu showing. */
    private fun pickUpThePen() {
        compose.onNodeWithContentDescription("Pen").performClick()
        assertThat(state.tools.tool).isEqualTo(Tool.PEN)
    }

    @Test
    fun coloursAndWidthsArePickedAndEdited() {
        show()
        // The page opens with nothing in hand and nothing over it; picking a tool up brings its menu.
        assertThat(state.tools.tool).isEqualTo(Tool.HAND)
        compose.onNodeWithContentDescription("Pen").assertIsNotSelected()
        compose.onNodeWithContentDescription("Colour 2").assertDoesNotExist()
        pickUpThePen()
        compose.onNodeWithContentDescription("Colour 2").performClick()
        assertThat(state.tools.pen.colorIndex).isEqualTo(1)
        compose.onNodeWithContentDescription("Width 5").performClick()
        assertThat(state.tools.pen.sizeIndex).isEqualTo(4)
        compose.onNodeWithContentDescription("Width 5").assertIsSelected()
        capture("editor-menu-pen")

        // Tapping the colour in use opens the palette; a pick replaces that slot.
        compose.onNodeWithContentDescription("Colour 2").performClick()
        compose.onNodeWithText("Choose a colour").assertIsDisplayed()
        captureScreen("editor-palette")
        compose.onNodeWithContentDescription("Palette colour 8").performClick()
        assertThat(state.tools.pen.colors[1]).isEqualTo(0xFFE2674B.toInt())
        assertThat(state.tools.pen.colorIndex).isEqualTo(1)
        compose.onNodeWithText("Choose a colour").assertDoesNotExist()

        // Tapping the tool in hand puts it down, and its menu goes with it.
        compose.onNodeWithContentDescription("Pen").performClick()
        assertThat(state.tools.tool).isEqualTo(Tool.HAND)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Colour 2").assertDoesNotExist()
    }

    @Test
    fun everySettingOfAToolIsOnItsCard() {
        show()
        pickUpThePen()
        compose.onNodeWithContentDescription("Tool settings").performClick()
        captureScreen("editor-panel-pen")
        compose.onNodeWithText("Thickness").assertIsDisplayed()

        val before = state.tools.pen.size
        compose.onNodeWithContentDescription("Thicker").performClick()
        assertThat(state.tools.pen.size).isGreaterThan(before)
        compose.onNodeWithContentDescription("Thinner").performClick()
        compose.onNodeWithContentDescription("Thinner").performClick()
        assertThat(state.tools.pen.size).isLessThan(before)

        // A tap in the palette swaps the colour in use for another.
        val slot = state.tools.pen.colorIndex
        compose.onNodeWithContentDescription("Palette colour 17").performClick()
        assertThat(state.tools.pen.colors[slot]).isEqualTo(0xFF27479B.toInt())
        compose.onNodeWithContentDescription("Close").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Thickness").assertDoesNotExist()
    }

    @Test
    fun theShapeCardOffersAWhiteboardsOptions() {
        show()
        compose.onNodeWithContentDescription("Shapes").performClick()
        compose.onNodeWithContentDescription("Tool settings").performClick()
        captureScreen("editor-panel-shape")
        compose.onNodeWithText("Sloppiness").performScrollTo().assertIsDisplayed()

        compose.onAllNodesWithContentDescription("Diamond").onLast().performScrollTo().performClick()
        assertThat(state.tools.shapeKind).isEqualTo(ShapeKind.DIAMOND)
        compose.onNodeWithContentDescription("Background 3").performClick()
        assertThat(state.tools.shapeLook.fillColor).isEqualTo(0xFFA5D8FF.toInt())
        // With a background chosen, how it is filled can be chosen too.
        compose.onNodeWithContentDescription("Hachure").performScrollTo().performClick()
        assertThat(state.tools.shapeLook.fillStyle).isEqualTo(FillStyle.HACHURE)
        compose.onNodeWithContentDescription("Dashed").performScrollTo().performClick()
        assertThat(state.tools.shapeLook.strokeStyle).isEqualTo(StrokeStyle.DASHED)
        compose.onNodeWithContentDescription("Cartoonist").performScrollTo().performClick()
        assertThat(state.tools.shapeLook.roughness).isEqualTo(2)
        compose.onNodeWithContentDescription("Extra bold").performScrollTo().performClick()
        assertThat(state.tools.shape.size).isEqualTo(4f)
        compose.onNodeWithContentDescription("Sharp").performScrollTo().performClick()
        assertThat(state.tools.shapeLook.roundEdges).isFalse()
        captureScreen("editor-panel-shape-styled")
    }

    @Test
    fun anyColourCanBeMixedAndGoesIntoTheSlotInUse() {
        show()
        pickUpThePen()
        compose.onNodeWithContentDescription("Tool settings").performClick()
        compose.onNodeWithContentDescription("Any colour").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Shade").performScrollTo().assertIsDisplayed()

        val slot = state.tools.pen.colorIndex
        val before = state.tools.pen.colors[slot]
        // A hue, then a shade of it: the colour goes into the slot in use as the pen lifts.
        compose.onNodeWithContentDescription("Hue").performTouchInput { click(Offset(width * 0.62f, centerY)) }
        compose.onNodeWithContentDescription("Shade").performTouchInput { click(Offset(width * 0.8f, height * 0.25f)) }
        val mixed = state.tools.pen.colors[slot]
        assertThat(mixed).isNotEqualTo(before)
        assertThat(mixed).isNotIn(Defaults.PALETTE)
        captureScreen("editor-panel-any-colour")
    }

    @Test
    fun writingToTypeIsTurnedOnOnlyAfterItsNoticeIsAccepted() {
        val turned = ArrayList<Boolean>()
        show(write = WriteToTypeControl(WriteToType.State.OFF) { turned += it })
        compose.onNodeWithContentDescription("Text").performClick()
        compose.onNodeWithContentDescription("Tool settings").performClick()
        compose.onNodeWithContentDescription("Write to type").performScrollTo().performClick()
        // Short: what it fetches and that Google gets usage data. Exactly what is sent is one tap away.
        compose.onNodeWithText("usage data", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Turn on").assertIsDisplayed()
        captureScreen("editor-write-to-type-notice")
        compose.onNodeWithText("What is sent?").performClick()
        compose.onNodeWithText("an ID for this install", substring = true).performScrollTo().assertIsDisplayed()
        captureScreen("editor-write-to-type-notice-sent")
        compose.onNodeWithText("Not now").performScrollTo().performClick()
        assertThat(turned).isEmpty()

        compose.onNodeWithContentDescription("Write to type").performClick()
        compose.onNodeWithText("Turn on").performScrollTo().performClick()
        assertThat(turned).containsExactly(true)
    }

    @Test
    fun theReadersDownloadIsSeenOverThePageAndOnTheTextCard() {
        val download = MutableStateFlow(WriteToType.Download())
        show(write = WriteToTypeControl(WriteToType.State.DOWNLOADING, download) {})
        compose.onNodeWithText("Downloading, 0 of about 15 MB").assertIsDisplayed()

        download.value = WriteToType.Download(8_400_000)
        compose.onNodeWithText("Downloading, 8 of about 15 MB").assertIsDisplayed()
        captureScreen("editor-write-to-type-downloading")
        download.value = WriteToType.Download(8_400_000, stalled = true)
        compose.onNodeWithText("Download paused. Check your internet.").assertIsDisplayed()
        captureScreen("editor-write-to-type-stalled")
        download.value = WriteToType.Download(16_000_000)
        compose.onNodeWithText("Almost done").assertIsDisplayed()

        download.value = WriteToType.Download(13_000_000)
        compose.onNodeWithContentDescription("Text").performClick()
        compose.onNodeWithContentDescription("Tool settings").performClick()
        compose.onAllNodesWithText("Downloading, 13 of about 15 MB").assertCountEquals(2)
        captureScreen("editor-write-to-type-downloading-card")
    }

    @Test
    fun theBarIsThereFromTheMomentItIsTurnedOn() {
        // What an earlier download left behind is not shown as this one's.
        val before = MutableStateFlow(WriteToType.Download(9_000_000, stalled = true))
        show(write = WriteToTypeControl(WriteToType.State.PREPARING, before, awaited = true) {})
        compose.onNodeWithText("Setting up Write to type").assertIsDisplayed()
        compose.onNodeWithText("This takes a few seconds").assertIsDisplayed()
        captureScreen("editor-write-to-type-starting")
    }

    @Test
    fun nothingIsSaidOverThePageWhileItComesOnWithTheApp() {
        show(write = WriteToTypeControl(WriteToType.State.PREPARING) {})
        compose.onNodeWithText("Setting up Write to type").assertDoesNotExist()
    }

    @Test
    fun theDownloadNoteIsReadableInTheDark() {
        show(dark = true, write = WriteToTypeControl(WriteToType.State.DOWNLOADING, MutableStateFlow(WriteToType.Download(8_400_000))) {})
        captureScreen("editor-write-to-type-downloading-dark")
    }

    @Test
    fun whenItIsReadyThatIsSaidAndTheNoteLeavesByItself() {
        var told = 0
        show(write = WriteToTypeControl(WriteToType.State.READY, awaited = true, told = { told++ }) {})
        compose.onNodeWithText("Ready.", substring = true).assertIsDisplayed()
        captureScreen("editor-write-to-type-ready")
        compose.mainClock.advanceTimeBy(4_500)
        assertThat(told).isEqualTo(1)
    }

    @Test
    fun aDownloadThatFailedIsTriedAgainFromTheNoteWithoutAskingAgain() {
        val turned = ArrayList<Boolean>()
        show(write = WriteToTypeControl(WriteToType.State.FAILED, awaited = true) { turned += it })
        captureScreen("editor-write-to-type-failed")
        compose.onNodeWithText("Try again").performClick()
        assertThat(turned).containsExactly(true)
    }

    @Test
    fun nothingIsSaidOverThePageWhenItCameOnWithTheApp() {
        show(write = WriteToTypeControl(WriteToType.State.READY) {})
        compose.onNodeWithText("Ready.", substring = true).assertDoesNotExist()
    }

    @Test
    fun theOfferAndTheCutoutNoticeAreShort() {
        var shown by mutableStateOf(0)
        compose.setContent {
            BanshoTheme {
                if (shown == 0) WriteToTypeOffer({}, {}) else CutoutNotice({}, {})
            }
        }
        compose.onNodeWithText("Turn handwriting into text?").assertIsDisplayed()
        captureScreen("editor-write-to-type-offer")
        shown = 1
        compose.onNodeWithText("What is sent?").performClick()
        compose.onNodeWithText("an ID for this install and timings", substring = true).assertIsDisplayed()
        captureScreen("editor-cutout-notice")
    }

    @Test
    fun theTrayShapesAndTheirIconsTakeTheBackgroundChosen() {
        state = state.copy(tools = state.tools.copy(shapeLook = state.tools.shapeLook.copy(fillColor = 0xFFB2F2BB.toInt())))
        show()
        compose.onNodeWithContentDescription("Shapes").performClick()
        compose.onNodeWithContentDescription("Tool settings").performClick()
        captureScreen("editor-shapes-filled")
        compose.onNodeWithContentDescription("Background 2").assertIsSelected()
    }

    @Test
    fun linesAreDrawnFromTheArrowsCardAndHaveACardOfTheirOwn() {
        show()
        compose.onNodeWithContentDescription("Arrows").performClick()
        compose.onNodeWithText("Lines").assertIsDisplayed()
        compose.onNodeWithContentDescription("Curved arrow").performClick()
        assertThat(state.tools.tool).isEqualTo(Tool.ARROW)
        assertThat(state.tools.arrowType).isEqualTo(LineType.CURVED)
        captureScreen("editor-arrow-tool")

        compose.onNodeWithContentDescription("Tool settings").performClick()
        compose.onNodeWithText("Arrowheads").assertIsDisplayed()
        captureScreen("editor-panel-arrow")
        // The strip above the tray offers the same three; the card's are the last ones.
        compose.onAllNodesWithContentDescription("Elbow arrow").onLast().performClick()
        assertThat(state.tools.arrowType).isEqualTo(LineType.ELBOW)
        compose.onAllNodesWithContentDescription("Dot")[0].performScrollTo().performClick()
        assertThat(state.tools.arrowStart).isEqualTo(LineHead.DOT)
        compose.onAllNodesWithContentDescription("Triangle")[1].performScrollTo().performClick()
        assertThat(state.tools.arrowEnd).isEqualTo(LineHead.TRIANGLE)
    }

    @Test
    fun withTheControlsPutAwayOnlyThePageIsLeft() {
        show()
        state = state.copy(focused = true)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Pen").assertDoesNotExist()
        compose.onNodeWithContentDescription("Back to library").assertDoesNotExist()
        capture("editor-focused")
        state = state.copy(focused = false)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Pen").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back to library").assertIsDisplayed()
    }

    @Test
    fun theShapeCardByNight() {
        show(dark = true)
        compose.onNodeWithContentDescription("Shapes").performClick()
        compose.onNodeWithContentDescription("Tool settings").performClick()
        captureScreen("editor-dark-panel-shape")
    }

    @Test
    fun eraserCardSwitchesModeAndClearsThePage() {
        show()
        compose.onNodeWithContentDescription("Eraser").performClick()
        compose.onNodeWithContentDescription("Tool settings").performClick()
        captureScreen("editor-panel-eraser")
        compose.onNodeWithContentDescription("Erase the whole stroke").performClick()
        assertThat(state.tools.eraserMode).isEqualTo(EraserMode.PRECISE)
        compose.onNodeWithText("Clear this page").performClick()
        assertThat(log).containsExactly("clear:1")
    }

    @Test
    fun paperIsChangedFromTheCardUnderItsButtonInTheTopBar() {
        show()
        // Paper is a setting of the page: it sits in the bar at the top, not in the tray of tools.
        val tray = compose.onNodeWithContentDescription("Tools").fetchSemanticsNode().boundsInRoot
        val button = compose.onNodeWithContentDescription("Paper").fetchSemanticsNode().boundsInRoot
        assertThat(button.bottom).isLessThan(tray.top)
        compose.onNodeWithContentDescription("Paper").performClick()
        compose.onNodeWithContentDescription("Paper").assertIsSelected()
        // The card hangs under the button. It opens in a window of its own, so both are measured on the screen.
        val opened = compose.onNodeWithContentDescription("Paper").fetchSemanticsNode()
        val title = compose.onNodeWithText("Paper").fetchSemanticsNode()
        assertThat(title.positionOnScreen.y).isGreaterThan(opened.positionOnScreen.y + opened.size.height)
        // The card opens on the page's own paper, with the one in use marked.
        compose.onNodeWithContentDescription("Ruled").assertIsSelected()
        compose.onNodeWithContentDescription("White").assertIsSelected()
        // Paper has this card to itself: stickers live under their own tool.
        compose.onNodeWithText("Stickers").assertDoesNotExist()
        captureScreen("editor-panel-paper")
        compose.onNodeWithContentDescription("Grid").performClick()
        compose.onNodeWithContentDescription("Night").performClick()
        assertThat(log).containsExactly(
            "paper:1:${PaperTemplate.GRID}:${PaperTone.WHITE}",
            "paper:1:${PaperTemplate.RULED}:${PaperTone.NIGHT}",
        ).inOrder()
        // Choosing a paper leaves the card open and picks nothing up; its own button shuts it.
        compose.onNodeWithContentDescription("Cornell").assertIsDisplayed()
        assertThat(state.tools.tool).isEqualTo(Tool.HAND)
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNodeWithContentDescription("Cornell").assertDoesNotExist()
    }

    @Test
    fun stickersHaveAToolOfTheirOwnAndAStickerIsChosenFromItsPack() {
        show()
        compose.onNodeWithContentDescription("Stickers").performClick()
        compose.onNodeWithContentDescription("Stickers").assertIsSelected()
        // The card holds the stickers alone: not the arrows, which have a card of their own, nor the paper.
        compose.onNodeWithText("Stickers").assertIsDisplayed()
        compose.onNodeWithText("Lines").assertDoesNotExist()
        compose.onNodeWithContentDescription("Ruled").assertDoesNotExist()
        // The packs of pictures are the choices of this group; the first is on show and named.
        compose.onNodeWithContentDescription("Cheeky Piggies pack").assertIsSelected()
        compose.onNodeWithContentDescription("Contorted Stickers pack").assertIsNotSelected()
        compose.onNodeWithText("Cheeky Piggies").assertIsDisplayed()
        compose.onNodeWithText("15 stickers").assertIsDisplayed()
        // The drawings are read off the main thread; the picture waits for the last of them.
        compose.waitUntil(10_000) { stickers.packs.first().stickers.all { stickers.cached(it.key) != null } }
        captureScreen("editor-panel-piggies")
        compose.onNodeWithContentDescription("Thumbs Up").performClick()
        assertThat(log).containsExactly("sticker:cheeky-piggies/thumbs-up")
        compose.onNodeWithText("Cheeky Piggies").assertDoesNotExist()
        assertThat(state.tools.tool).isEqualTo(Tool.HAND)
    }

    @Test
    fun aPackIsChosenWithinTheStickers() {
        show()
        compose.onNodeWithContentDescription("Stickers").performClick()
        compose.onNodeWithContentDescription("Paper pack").performClick()
        compose.onNodeWithContentDescription("Paper pack").assertIsSelected()
        compose.onNodeWithContentDescription("Cheeky Piggies pack").assertIsNotSelected()
        compose.onNodeWithText("Paper").assertIsDisplayed()
        val paper = stickers.packs.first { it.id == "paper" }
        compose.waitUntil(10_000) { paper.stickers.all { stickers.cached(it.key) != null } }
        captureScreen("editor-panel-paper-pack")
        compose.onNodeWithContentDescription("Magic wand").performClick()
        assertThat(log).containsExactly("sticker:paper/magic-wand")
    }

    @Test
    fun arrowsHaveACardOfTheirOwnAndAreDrawnInBlueUnlessAskedOtherwise() {
        show()
        compose.onNodeWithContentDescription("Arrows").performClick()
        compose.onNodeWithContentDescription("Arrows").assertIsSelected()
        compose.onNodeWithText("Arrows").assertIsDisplayed()
        // The packs of pictures belong to the stickers' card and are not offered here, nor is search.
        compose.onNodeWithContentDescription("Cheeky Piggies pack").assertDoesNotExist()
        compose.onNodeWithContentDescription("Search stickers").assertDoesNotExist()
        // Arrows start out in the ballpoint's blue; the grey they were drawn in is there to choose.
        compose.onNodeWithContentDescription("Arrow colour 6").assertIsSelected()
        compose.onNodeWithContentDescription("Arrow colour 1").assertIsNotSelected()
        compose.onNodeWithContentDescription("Arrows as drawn").assertIsNotSelected()
        val blue = Defaults.INK_BLUE
        compose.waitUntil(10_000) { stickers.cached("arrows/arrow-12", blue) != null }
        captureScreen("editor-panel-arrows")
        compose.onNodeWithContentDescription("Arrow 3").performClick()
        assertThat(log).containsExactly("sticker:arrows/arrow-3:${Integer.toHexString(blue)}")
    }

    @Test
    fun theStickerAndTheArrowInTheTrayEachOpenTheirOwnCard() {
        show()
        compose.onNodeWithContentDescription("Arrows").performClick()
        compose.onNodeWithText("Lines").assertIsDisplayed()
        compose.onNodeWithContentDescription("Arrows as drawn").performClick()
        compose.onNodeWithContentDescription("Arrow 1").performClick()
        compose.onNodeWithContentDescription("Stickers").performClick()
        compose.onNodeWithContentDescription("Cheeky Piggies pack").assertIsDisplayed()
        compose.onNodeWithText("Lines").assertDoesNotExist()
        compose.onNodeWithContentDescription("Hi").performClick()
        // Opened again, the colour chosen for arrows is as it was left.
        compose.onNodeWithContentDescription("Arrows").performClick()
        compose.onNodeWithContentDescription("Arrows as drawn").assertIsSelected()
        assertThat(log).containsExactly("sticker:arrows/arrow-1", "sticker:cheeky-piggies/hi").inOrder()
    }

    @Test
    fun anArrowIsPlacedInTheColourChosenForArrows() {
        show()
        compose.onNodeWithContentDescription("Arrows").performClick()
        compose.onNodeWithContentDescription("Arrow colour 3").performClick()
        compose.onNodeWithContentDescription("Arrow colour 3").assertIsSelected()
        compose.onNodeWithContentDescription("Arrow colour 2").assertIsNotSelected()
        val orange = Defaults.INK_ORANGE
        compose.waitUntil(10_000) {
            stickers.cached("arrows/arrow-12", orange) != null && stickers.cached(StickerMarks.ARROW, orange) != null
        }
        captureScreen("editor-panel-arrows-orange")
        compose.onNodeWithContentDescription("Arrow 3").performClick()
        assertThat(log).containsExactly("sticker:arrows/arrow-3:${Integer.toHexString(orange)}")
        // The colour stays chosen for the next arrow, and pictures are never given it.
        compose.onNodeWithContentDescription("Arrows").performClick()
        compose.onNodeWithContentDescription("Arrow colour 3").assertIsSelected()
        compose.onNodeWithContentDescription("Stickers").performClick()
        compose.onNodeWithContentDescription("OK").performClick()
        assertThat(log.last()).isEqualTo("sticker:cheeky-piggies/ok")
    }

    @Test
    fun searchLooksThroughEveryPack() {
        show()
        compose.onNodeWithContentDescription("Stickers").performClick()
        // Search waits behind its button; asking for it puts a field in the head.
        compose.onNodeWithContentDescription("Search stickers").performClick()
        compose.onNodeWithText("Type a name to find a sticker.").assertIsDisplayed()
        compose.onNodeWithText("Search stickers").performTextInput("pin")
        // One pin in each of two packs.
        compose.onAllNodesWithContentDescription("Pin").assertCountEquals(2)
        compose.onNodeWithContentDescription("Cheeky Piggies pack").assertDoesNotExist()
        captureScreen("editor-panel-search")
        compose.onAllNodesWithContentDescription("Pin")[1].performClick()
        assertThat(log).containsExactly("sticker:paper/pin")
    }

    @Test
    fun aSearchThatFindsNothingSaysSoAndClosingItBringsTheGroupsBack() {
        show()
        compose.onNodeWithContentDescription("Stickers").performClick()
        compose.onNodeWithContentDescription("Search stickers").performClick()
        compose.onNodeWithText("Search stickers").performTextInput("zebra")
        compose.onNodeWithText("No sticker is called that.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close sticker search").performClick()
        compose.onNodeWithText("No sticker is called that.").assertDoesNotExist()
        compose.onNodeWithContentDescription("Cheeky Piggies pack").assertIsDisplayed()
        compose.onNodeWithContentDescription("Contorted Stickers pack").performClick()
        compose.onNodeWithContentDescription("Cat").assertIsDisplayed()
    }

    @Test
    fun aShapeIsPickedStraightFromTheTray() {
        show()
        compose.onNodeWithContentDescription("Triangle shape").performClick()
        assertThat(state.tools.tool).isEqualTo(Tool.SHAPE)
        assertThat(state.tools.shapeKind).isEqualTo(ShapeKind.TRIANGLE)
        compose.onNodeWithContentDescription("Triangle shape").assertIsSelected()
        compose.onNodeWithContentDescription("Shapes").assertIsSelected()
        // Each of the three is its own way in; changing shape needs no menu.
        compose.onNodeWithContentDescription("Ellipse shape").performClick()
        assertThat(state.tools.shapeKind).isEqualTo(ShapeKind.ELLIPSE)
        compose.onNodeWithContentDescription("Rectangle shape").performClick()
        assertThat(state.tools.shapeKind).isEqualTo(ShapeKind.RECTANGLE)
        compose.onNodeWithContentDescription("Triangle shape").assertIsNotSelected()
        captureScreen("editor-shape-rectangle")
        // The line and the arrow are still reached from the tool's own options.
        compose.onNodeWithContentDescription("Arrow").performClick()
        assertThat(state.tools.shapeKind).isEqualTo(ShapeKind.ARROW)
        compose.onNodeWithContentDescription("Rectangle shape").assertIsNotSelected()
    }

    @Test
    fun theToolInHandIsPutDownWithAnotherTouch() {
        show()
        for ((name, tool) in listOf("Ballpoint" to Tool.BALLPOINT, "Eraser" to Tool.ERASER, "Text" to Tool.TEXT)) {
            compose.onNodeWithContentDescription(name).performClick()
            assertThat(state.tools.tool).isEqualTo(tool)
            compose.onNodeWithContentDescription("Tool settings").assertIsDisplayed()
            compose.onNodeWithContentDescription(name).performClick()
            assertThat(state.tools.tool).isEqualTo(Tool.HAND)
            compose.onNodeWithContentDescription(name).assertIsNotSelected()
            compose.onNodeWithContentDescription("Tool settings").assertDoesNotExist()
        }
        captureScreen("editor-nothing-in-hand")
        // The shape in use, or the slot between the shapes.
        compose.onNodeWithContentDescription("Triangle shape").performClick()
        compose.onNodeWithContentDescription("Triangle shape").performClick()
        assertThat(state.tools.tool).isEqualTo(Tool.HAND)
        // The arrow opens its card; raised as a tool in hand, it is put down.
        state = state.copy(tools = state.tools.copy(tool = Tool.ARROW))
        compose.onNodeWithContentDescription("Arrows").performClick()
        assertThat(state.tools.tool).isEqualTo(Tool.HAND)
        // The lasso gives back what was held before it: nothing.
        compose.onNodeWithContentDescription("Lasso select").performClick()
        assertThat(state.tools.tool).isEqualTo(Tool.LASSO)
        compose.onNodeWithContentDescription("Lasso select").performClick()
        assertThat(state.tools.tool).isEqualTo(Tool.HAND)
    }

    @Test
    fun aPenHeldOverTheTrayStirsWhatItPointsAt() {
        show()
        // A hovering pen arrives as a pointer that is over a thing without pressing it.
        compose.onNodeWithContentDescription("Shapes").performMouseInput { moveTo(center + Offset(36f, 30f)) }
        compose.onNodeWithContentDescription("Highlighter").performMouseInput { moveTo(center) }
        compose.onNodeWithContentDescription("Stickers").performMouseInput { moveTo(center) }
        compose.mainClock.advanceTimeBy(400)
        capture("editor-tray-hover")
        // Pointing changes nothing but the look: there is still nothing in hand.
        assertThat(state.tools.tool).isEqualTo(Tool.HAND)
        assertThat(log).isEmpty()
    }

    @Test
    fun eraserAndShapeOptionsChangeTheTool() {
        show()
        compose.onNodeWithContentDescription("Eraser").performClick()
        compose.onNodeWithText("Precise").performClick()
        compose.onNodeWithContentDescription("Eraser size 3").performClick()
        assertThat(state.tools.eraserMode).isEqualTo(EraserMode.PRECISE)
        assertThat(state.tools.eraserSizeIndex).isEqualTo(2)

        compose.onNodeWithContentDescription("Shapes").performClick()
        compose.onNodeWithContentDescription("Ellipse").performClick()
        assertThat(state.tools.shapeKind).isEqualTo(ShapeKind.ELLIPSE)
        compose.onNodeWithContentDescription("Ellipse").assertIsSelected()
    }

    @Test
    fun theLassoUndoAndRedoSitInTheBarAtTheTop() {
        show()
        val tray = compose.onNodeWithContentDescription("Tools").fetchSemanticsNode().boundsInRoot
        val lasso = compose.onNodeWithContentDescription("Lasso select").fetchSemanticsNode().boundsInRoot
        assertThat(lasso.bottom).isLessThan(tray.top)
        pickUpThePen()
        // Touched, the lasso is in hand; touched again, the tool held before comes back.
        compose.onNodeWithContentDescription("Lasso select").performClick()
        assertThat(state.tools.tool).isEqualTo(Tool.LASSO)
        compose.onNodeWithContentDescription("Lasso select").assertIsSelected()
        compose.onNodeWithContentDescription("Lasso select").performClick()
        assertThat(state.tools.tool).isEqualTo(Tool.PEN)
    }

    @Test
    @Config(qualifiers = "w560dp-h800dp-xhdpi")
    fun theBarsAtTheTopKeepToOneLineDownTo560Wide() {
        show()
        val back = compose.onNodeWithContentDescription("Back to library").fetchSemanticsNode().boundsInRoot
        val where = compose.onNodeWithText("2 of 5").fetchSemanticsNode().boundsInRoot
        val lasso = compose.onNodeWithContentDescription("Lasso select").fetchSemanticsNode().boundsInRoot
        val more = compose.onNodeWithContentDescription("Notebook options").fetchSemanticsNode().boundsInRoot
        val width = compose.onRoot().fetchSemanticsNode().boundsInRoot.width
        assertThat(lasso.center.y).isWithin(1f).of(back.center.y)
        assertThat(lasso.left).isGreaterThan(where.right)
        assertThat(more.right).isAtMost(width)
        capture("editor-bars-560")
    }

    @Test
    fun undoRedoAndBack() {
        show()
        compose.onNodeWithContentDescription("Undo").performClick()
        compose.onNodeWithContentDescription("Redo").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Back to library").performClick()
        assertThat(log).containsExactly("undo", "back").inOrder()
    }

    @Test
    @Config(qualifiers = PHONE)
    fun thePaperDialogFitsAPhone() {
        show()
        compose.onNodeWithContentDescription("Pages").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Options for page 2").performClick()
        compose.onNodeWithText("Change paper").performClick()
        // Every ruling lies between the title's margin and the end of the buttons.
        val left = compose.onNodeWithText("Paper for this page").fetchSemanticsNode().boundsInRoot.left
        val right = compose.onNodeWithText("Use this paper").fetchSemanticsNode().boundsInRoot.right
        for (name in listOf("Blank", "Ruled", "Grid", "Dots", "Cornell")) {
            val sheet = compose.onNodeWithContentDescription(name).fetchSemanticsNode().boundsInRoot
            assertThat(sheet.width).isGreaterThan(0f)
            assertThat(sheet.left).isAtLeast(left)
            assertThat(sheet.right).isAtMost(right + 1f)
        }
        captureScreen("editor-phone-paper-dialog")
    }

    @Test
    fun pagesOverviewNavigatesAndEditsPages() {
        show()
        compose.onNodeWithContentDescription("Pages").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Page 2, current page").assertIsDisplayed()
        captureScreen("editor-pages")

        // Tapping a page goes to it and puts the overview away.
        compose.onNodeWithContentDescription("Page 1").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Close pages").assertDoesNotExist()

        compose.onNodeWithContentDescription("Pages").performClick()
        compose.onNodeWithContentDescription("Add a page at the end").performClick()
        compose.onNodeWithContentDescription("Options for page 2").performClick()
        captureScreen("editor-page-menu")
        compose.onNodeWithText("Duplicate page").performClick()
        compose.onNodeWithContentDescription("Options for page 2").performClick()
        compose.onNodeWithText("Move up").performClick()
        compose.onNodeWithContentDescription("Options for page 2").performClick()
        compose.onNodeWithText("Delete page").performClick()
        compose.onNodeWithContentDescription("Options for page 2").performClick()
        compose.onNodeWithText("Change paper").performClick()
        compose.onNodeWithContentDescription("Dots").performClick()
        compose.onNodeWithContentDescription("Mist").performClick()
        captureScreen("editor-paper-dialog")
        compose.onNodeWithText("Use this paper").performClick()
        assertThat(log).containsExactly(
            "goto:0",
            "add:4",
            "duplicatePage:1",
            "move:1>0",
            "deletePage:1",
            "paper:1:${PaperTemplate.DOTS}:${PaperTone.MIST}",
        ).inOrder()

        compose.onNodeWithContentDescription("Close pages").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Close pages").assertDoesNotExist()
    }

    @Test
    fun theTextKeyIsPickedUpLikeAPenAndHasACardOfItsOwn() {
        show()
        compose.onNodeWithContentDescription("Text").performClick()
        assertThat(state.tools.tool).isEqualTo(Tool.TEXT)
        compose.onNodeWithContentDescription("Text").assertIsSelected()
        // Its menu offers letter sizes and colours, as a pen's offers widths and colours.
        compose.onNodeWithContentDescription("Letter size 4").performClick()
        assertThat(state.tools.text.sizeIndex).isEqualTo(3)
        captureScreen("editor-tool-text")
        compose.onNodeWithContentDescription("Tool settings").performClick()
        compose.onNodeWithText("Letter size").assertIsDisplayed()
        // Letter sizes are whole points.
        compose.onNodeWithText("26").assertIsDisplayed()
        captureScreen("editor-panel-text")
    }

    @Test
    fun theTextToolsFontIsChosenFromItsMenuGroupedByKind() {
        show()
        compose.onNodeWithContentDescription("Text").performClick()
        compose.onNodeWithContentDescription("Font: System sans").performClick()
        // The fonts come under the names of their kinds, each in its own face.
        compose.onNodeWithText("Sans serif").assertIsDisplayed()
        compose.onNodeWithText("Handwriting").assertExists()
        compose.onNodeWithText("Monospace").assertExists()
        captureScreen("editor-text-fonts")
        compose.onNodeWithContentDescription("Caveat").performScrollTo().performClick()
        assertThat(state.tools.textFont).isEqualTo("caveat")
        compose.onNodeWithContentDescription("Font: Caveat").assertIsDisplayed()
    }

    @Test
    fun theFontOfSelectedWordsIsChangedFromTheSelectionBar() {
        state = state.copy(
            tools = state.tools.copy(tool = Tool.LASSO),
            selection = SelectionInfo(
                left = 900f, top = 520f, right = 1300f, bottom = 700f, count = 1,
                words = SelectionWords(font = "", fontSize = 16f, look = TextLook.PLAIN),
            ),
        )
        show()
        compose.onNodeWithContentDescription("Font").performClick()
        compose.onNodeWithContentDescription("System sans").assertIsSelected()
        compose.onNodeWithContentDescription("Lora").performScrollTo().performClick()
        assertThat(log).containsExactly("words:Font(id=lora)")
    }

    @Test
    fun selectedWordsAreMadeBoldItalicUnderlinedStruckAlignedAndSized() {
        state = state.copy(
            tools = state.tools.copy(tool = Tool.LASSO),
            selection = SelectionInfo(
                left = 900f, top = 520f, right = 1300f, bottom = 700f, count = 1,
                words = SelectionWords(font = "lora", fontSize = 18f, look = TextLook(bold = true)),
            ),
        )
        show()
        captureScreen("editor-selection-words")
        // Bold is on already: touched, it goes off. The rest go on.
        compose.onNodeWithContentDescription("Bold").assertIsSelected()
        compose.onNodeWithContentDescription("Bold").performClick()
        compose.onNodeWithContentDescription("Italic").performClick()
        compose.onNodeWithContentDescription("Underline").performClick()
        compose.onNodeWithContentDescription("Strike through").performClick()
        compose.onNodeWithContentDescription("Lines start at the left").performClick()
        compose.onNodeWithContentDescription("Larger letters").performClick()
        compose.onNodeWithContentDescription("Smaller letters").performClick()
        assertThat(log).containsExactly(
            "words:Bold(on=false)",
            "words:Italic(on=true)",
            "words:Underline(on=true)",
            "words:Strike(on=true)",
            "words:Align(align=CENTER)",
            "words:Size(points=19.0)",
            "words:Size(points=17.0)",
        ).inOrder()
    }

    @Test
    fun theSelectionBarKeepsClearOfTheBarsAtTheTop() {
        // Something selected right under the bars at the top: the selection bar goes below it, not over the bars.
        state = state.copy(
            tools = state.tools.copy(tool = Tool.LASSO),
            selection = SelectionInfo(left = 900f, top = 40f, right = 1300f, bottom = 200f, count = 1),
        )
        show()
        val bars = compose.onNodeWithContentDescription("Undo").fetchSemanticsNode().boundsInRoot
        val done = compose.onNodeWithContentDescription("Done").fetchSemanticsNode().boundsInRoot
        assertThat(done.top).isGreaterThan(bars.bottom)
        captureScreen("editor-selection-near-top")
    }

    @Test
    fun theEditorByNight() {
        show(dark = true)
        capture("editor-dark")
        pickUpThePen()
        compose.onNodeWithContentDescription("Tool settings").performClick()
        captureScreen("editor-dark-panel-pen")
    }

    @Test
    fun thePrintInTheTrayAsksForAPicture() {
        show()
        compose.onNodeWithContentDescription("Add picture").performClick()
        assertThat(log).containsExactly("picture")
        // A picture is brought in, not held: there is still nothing in hand.
        assertThat(state.tools.tool).isEqualTo(Tool.HAND)
    }

    @Test
    fun whileWordsAreTypedTheTrayStepsAsideForTheKeyboard() {
        state = state.copy(typing = true)
        show()
        compose.onNodeWithContentDescription("Pen").assertDoesNotExist()
        state = state.copy(typing = false)
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Pen").assertIsDisplayed()
    }

    @Test
    fun aPictureThatDidNotComeInSaysWhy() {
        state = state.copy(pictureFailure = PictureImporter.Failure.NOT_A_PICTURE)
        show()
        compose.onNodeWithText("That picture did not come in").assertIsDisplayed()
        compose.onNodeWithText("It is not a picture this app can read.").assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        assertThat(log).containsExactly("pictureFailureRead")
        compose.onNodeWithText("That picture did not come in").assertDoesNotExist()
    }

    @Test
    fun lockingPutsTheTrayAwayAndLeavesOnlyReading() {
        show()
        compose.onNodeWithContentDescription("Lock editing").performClick()
        compose.waitForIdle()
        // The tray goes, and so does every way of changing pages; a note says why the pen does not write.
        compose.onNodeWithText("View only").assertIsDisplayed()
        compose.onNodeWithContentDescription("Pen").assertDoesNotExist()
        compose.onNodeWithContentDescription("Add page").assertDoesNotExist()
        compose.onNodeWithContentDescription("Unlock editing").assertIsSelected()
        captureScreen("editor-locked")
        compose.onNodeWithContentDescription("Notebook options").performClick()
        compose.onNodeWithText("Change paper").assertIsNotEnabled()
        compose.onNodeWithText("Horizontal view").performClick()
        // Its own button, or the note's, lets writing back in.
        compose.onNodeWithText("Unlock").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Pen").assertIsDisplayed()
        compose.onNodeWithText("View only").assertDoesNotExist()
        assertThat(log).containsExactly("locked:true", "flow:${PageFlow.HORIZONTAL}", "locked:false").inOrder()
    }

    @Test
    fun theViewIsChosenFromTheMenuAndTheChoiceIsTicked() {
        show()
        compose.onNodeWithContentDescription("Notebook options").performClick()
        compose.onNodeWithText("Vertical view").assertIsSelected()
        compose.onNodeWithText("Horizontal view").performClick()
        compose.onNodeWithContentDescription("Notebook options").performClick()
        compose.onNodeWithText("Horizontal view").assertIsSelected()
        compose.onNode(hasText("Vertical view") and isSelected()).assertDoesNotExist()
        assertThat(log).containsExactly("flow:${PageFlow.HORIZONTAL}")
    }

    @Test
    fun addPageInTheBarAddsAfterThePageInView() {
        show()
        compose.onNodeWithContentDescription("Add page").performClick()
        assertThat(log).containsExactly("add:1")
    }

    @Test
    fun moreMenuSharesFitsAndSetsFingerBehaviour() {
        show()
        compose.onNodeWithContentDescription("Notebook options").performClick()
        captureScreen("editor-more-menu")
        compose.onNodeWithText("Share as PDF").performClick()
        compose.onNodeWithContentDescription("Notebook options").performClick()
        compose.onNodeWithText("Fit page to width").performClick()
        compose.onNodeWithContentDescription("Notebook options").performClick()
        compose.onNodeWithText("Only move the page").performClick()
        assertThat(log).containsExactly("export", "fit").inOrder()
        assertThat(state.tools.fingerMode).isEqualTo(FingerMode.NAVIGATE)
    }

    @Test
    fun renameLivesInTheMenuUnderTheNotebooksName() {
        show()
        compose.onNodeWithContentDescription("Notebook options").performClick()
        compose.onNodeWithText("Organic Chemistry").assertIsDisplayed()
        compose.onNodeWithText("5 pages").assertIsDisplayed()
        compose.onNodeWithText("Rename").performClick()
        compose.onNodeWithText("Rename notebook").assertIsDisplayed()
        captureScreen("editor-rename-dialog")
        compose.onNodeWithText("Save").performClick()
        assertThat(log).containsExactly("rename:Organic Chemistry")
    }

    @Test
    fun aSelectionOfStickersAloneOffersNoColour() {
        state = state.copy(
            selection = SelectionInfo(900f, 520f, 1100f, 720f, count = 1, canRecolour = false),
        )
        show()
        compose.onNodeWithContentDescription("Colour").assertDoesNotExist()
        compose.onNodeWithContentDescription("Duplicate").performClick()
        compose.onNodeWithContentDescription("Delete").performClick()
        assertThat(log).containsExactly("selection:duplicate", "selection:delete").inOrder()
    }

    @Test
    fun selectionBarActsOnTheSelection() {
        state = state.copy(
            tools = state.tools.copy(tool = Tool.LASSO),
            selection = SelectionInfo(left = 900f, top = 520f, right = 1500f, bottom = 760f, count = 4),
        )
        show()
        capture("editor-selection")
        compose.onNodeWithContentDescription("Duplicate").performClick()
        compose.onNodeWithContentDescription("Delete").performClick()
        compose.onNodeWithContentDescription("Done").performClick()
        compose.onNodeWithContentDescription("Colour").performClick()
        compose.onNodeWithContentDescription("Colour 7").performClick()
        assertThat(log).containsExactly(
            "selection:duplicate",
            "selection:delete",
            "selection:done",
            "selection:colour:ffc2382e",
        ).inOrder()
    }

    @Test
    fun theSelectionIsMovedBackAndForthInTheStack() {
        state = state.copy(
            tools = state.tools.copy(tool = Tool.LASSO),
            selection = SelectionInfo(left = 900f, top = 520f, right = 1500f, bottom = 760f, count = 2),
        )
        show()
        compose.onNodeWithContentDescription("Arrange").performClick()
        compose.onNodeWithText("Bring to front").assertIsDisplayed()
        captureScreen("editor-selection-arrange")
        compose.onNodeWithText("Send backward").performClick()
        // The card stays open, so the selection can be stepped again.
        compose.onNodeWithText("Bring to front").performClick()
        assertThat(log).containsExactly("selection:arrange:BACKWARD", "selection:arrange:TO_FRONT").inOrder()
    }

    @Test
    fun aSelectedArrowCanBeRestyledInPlace() {
        state = state.copy(
            tools = state.tools.copy(tool = Tool.LASSO),
            selection = SelectionInfo(
                left = 900f, top = 620f, right = 1500f, bottom = 760f, count = 1,
                look = SelectionLook(
                    style = VectorStyle(0xFF1C2120.toInt(), roughness = 1),
                    lines = true,
                    boxes = false,
                    roundable = false,
                    kind = null,
                    lineType = LineType.CURVED,
                    startHead = LineHead.NONE,
                    endHead = LineHead.ARROW,
                ),
            ),
        )
        show()
        capture("editor-selection-icons")
        compose.onNodeWithContentDescription("Style").performClick()
        compose.onNodeWithText("Arrow type").assertIsDisplayed()
        captureScreen("editor-selection-style-arrow")
        compose.onNodeWithContentDescription("Elbow arrow").performClick()
        compose.onNodeWithContentDescription("Dashed").performScrollTo().performClick()
        compose.onAllNodesWithContentDescription("Triangle")[1].performScrollTo().performClick()
        assertThat(log).containsExactly(
            "selection:style:Type(type=ELBOW)",
            "selection:style:Line(style=DASHED)",
            "selection:style:EndHead(head=TRIANGLE)",
        ).inOrder()
    }

    @Test
    fun aSelectedShapeCanBecomeAnotherShape() {
        state = state.copy(
            tools = state.tools.copy(tool = Tool.LASSO),
            selection = SelectionInfo(
                left = 900f, top = 620f, right = 1300f, bottom = 900f, count = 1,
                look = SelectionLook(
                    style = VectorStyle(0xFF1C2120.toInt(), fillColor = 0xFFB2F2BB.toInt(), roundEdges = true),
                    lines = false,
                    boxes = true,
                    roundable = true,
                    kind = VectorKind.RECTANGLE,
                    lineType = null,
                    startHead = null,
                    endHead = null,
                ),
            ),
        )
        show()
        compose.onNodeWithContentDescription("Style").performClick()
        captureScreen("editor-selection-style-shape")
        compose.onNodeWithContentDescription("Ellipse").performClick()
        compose.onNodeWithContentDescription("Background 3").performClick()
        assertThat(log).containsExactly(
            "selection:style:Kind(kind=ELLIPSE)",
            "selection:style:Background(argb=-5908225)",
        ).inOrder()
    }

    @Test
    fun aSelectedShapeIsFilledFromTheSelectionBarWhichKeepsClearOfIt() {
        val shape = SelectionInfo(
            left = 900f, top = 620f, right = 1300f, bottom = 900f, count = 1,
            look = SelectionLook(
                style = VectorStyle(0xFF1C2120.toInt(), roundEdges = true),
                lines = false,
                boxes = true,
                roundable = true,
                kind = VectorKind.RECTANGLE,
                lineType = null,
                startHead = null,
                endHead = null,
            ),
        )
        state = state.copy(tools = state.tools.copy(tool = Tool.LASSO), selection = shape)
        show()
        // The bar sits beside the shape, never over it.
        val bar = compose.onNodeWithContentDescription("Done").fetchSemanticsNode().boundsInRoot
        val fill = compose.onNodeWithContentDescription("Fill").fetchSemanticsNode().boundsInRoot
        val box = androidx.compose.ui.geometry.Rect(shape.left, shape.top, shape.right, shape.bottom)
        assertThat(bar.overlaps(box)).isFalse()
        assertThat(fill.overlaps(box)).isFalse()
        compose.onNodeWithContentDescription("Fill").performClick()
        captureScreen("editor-selection-fill")
        compose.onNodeWithContentDescription("Fill 2").performClick()
        // A pick closes the card, as the colour's does.
        compose.onNodeWithContentDescription("Fill").performClick()
        compose.onNodeWithContentDescription("No fill").performClick()
        assertThat(log).containsExactly(
            "selection:style:Background(argb=${Defaults.BACKGROUNDS[2]})",
            "selection:style:Background(argb=0)",
        ).inOrder()
    }

    @Test
    fun aLonePictureCanLoseItsBackground() {
        state = state.copy(
            tools = state.tools.copy(tool = Tool.LASSO),
            selection = SelectionInfo(900f, 520f, 1300f, 820f, count = 1, canRecolour = false, picture = true),
        )
        show()
        capture("editor-selection-picture")
        compose.onNodeWithContentDescription("Remove background").performClick()
        assertThat(log).containsExactly("selection:cutout")
    }

    @Test
    fun aBackgroundThatCouldNotBeRemovedIsSaidSo() {
        state = state.copy(cuttingOut = true)
        show()
        compose.onNodeWithText("Removing the background").assertIsDisplayed()
        state = state.copy(cuttingOut = false, cutoutFailure = Cutouts.Failure.NOTHING_FOUND)
        compose.onNodeWithText("Nothing in this picture stood out from its background.").assertIsDisplayed()
        captureScreen("editor-cutout-failed")
    }

    @Test
    fun zoomNoteReturnsToFitWidth() {
        state = state.copy(zoomPercent = 180)
        show()
        compose.onNodeWithText("180%").assertIsDisplayed()
        capture("editor-zoomed")
        compose.onNodeWithText("180%").performClick()
        assertThat(log).containsExactly("fit")
    }

    @Test
    fun saveFailureAndExportProgressAreShown() {
        state = state.copy(saveFailed = true, export = ExportState.Working(3, 12))
        show()
        compose.onNodeWithText("Writing PDF, page 3 of 12").assertIsDisplayed()
        captureScreen("editor-export-progress")
        state = state.copy(export = ExportState.TooLarge)
        compose.waitForIdle()
        compose.onNodeWithText("This notebook has too many imported pages to share as one PDF yet.").assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        assertThat(log).containsExactly("dismissExport")
        capture("editor-save-failed")
    }

    @Test
    fun missingNotebookOffersTheWayBack() {
        state = state.copy(status = EditorSession.Status.MISSING)
        show()
        compose.onNodeWithText("This notebook is no longer here.").assertIsDisplayed()
        capture("editor-missing")
        compose.onNodeWithText("Back to library").performClick()
        assertThat(log).containsExactly("back")
    }

    @Test
    @Config(qualifiers = PHONE)
    fun phoneKeepsTheTrayWithinTheScreen() {
        show()
        compose.onNodeWithContentDescription("Pen").assertIsDisplayed()
        capture("editor-phone")
    }

    @Test
    @Config(qualifiers = PHONE)
    fun theTrayScrollsFromEveryToolInIt() {
        show()
        fun left() = compose.onNodeWithContentDescription("Pen").fetchSemanticsNode().positionInRoot.x
        val names = listOf(
            "Pen", "Ballpoint", "Highlighter", "Eraser", "Shapes", "Text",
            "Add picture", "Links and videos", "Table", "Stickers", "Arrows",
        )
        val rest = left()
        for (name in names) {
            val tool = compose.onNodeWithContentDescription(name)
            tool.performScrollTo()
            val before = left()
            // Towards whichever end is the further away.
            val by = if (before < rest) 160f else -160f
            tool.performTouchInput { swipe(center, center + Offset(by, 0f), durationMillis = 200) }
            compose.waitForIdle()
            assertWithMessage("a swipe from $name").that(kotlin.math.abs(left() - before)).isGreaterThan(40f)
            assertWithMessage("what a swipe from $name picks up").that(state.tools.tool).isEqualTo(Tool.HAND)
        }
        assertThat(log).isEmpty()
    }

    @Test
    @Config(qualifiers = TABLET_PORTRAIT)
    fun tabletPortrait() {
        state = state.copy(tools = state.tools.copy(tool = Tool.SHAPE))
        show()
        capture("editor-tablet-portrait")
    }

    @Test
    fun aWebAddressIsAddedWithOrWithoutItsPreview() {
        show()
        compose.onNodeWithContentDescription("Links and videos").performClick()
        compose.onNodeWithText("Add a link").assertIsDisplayed()
        compose.onNodeWithText("Add link").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextInput("en.wikipedia.org/wiki/Cell")
        captureScreen("editor-insert")
        compose.onNodeWithText("Add link").performClick()
        // Without the preview, it is a plain link: the switch turns it off.
        compose.onNodeWithContentDescription("Links and videos").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("https://example.org/notes")
        compose.onNodeWithContentDescription("Show a preview of the page").performClick()
        compose.onNodeWithText("Add link").performClick()
        assertThat(log).containsExactly(
            "web:https://en.wikipedia.org/wiki/Cell:true",
            "web:https://example.org/notes:false",
        ).inOrder()
    }

    @Test
    fun aYouTubeAddressBecomesAVideo() {
        show()
        compose.onNodeWithContentDescription("Links and videos").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("https://youtu.be/dQw4w9WgXcQ")
        compose.onNodeWithContentDescription("Show a preview of the page").assertDoesNotExist()
        compose.onNodeWithText("Add video").performClick()
        assertThat(log).containsExactly("web:https://youtu.be/dQw4w9WgXcQ:true")
    }

    @Test
    fun aTableIsAddedByItsSize() {
        show()
        compose.onNodeWithContentDescription("Table").performClick()
        compose.onNodeWithText("Add a table").assertIsDisplayed()
        captureScreen("editor-table")
        compose.onNodeWithContentDescription("3 by 4").performClick()
        assertThat(log).containsExactly("table:3x4")
    }

    @Test
    fun aSelectionIsLinkedToAPageOrAWebAddress() {
        state = state.copy(
            tools = state.tools.copy(tool = Tool.LASSO),
            selection = SelectionInfo(left = 900f, top = 520f, right = 1300f, bottom = 700f, count = 1),
        )
        show()
        compose.onNodeWithContentDescription("Link").performClick()
        compose.onNodeWithText("Link to").assertIsDisplayed()
        captureScreen("editor-selection-link")
        compose.onNodeWithText("Page 3").performClick()
        compose.onNodeWithContentDescription("Link").performClick()
        compose.onNodeWithText("Web address").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("example.org/a")
        compose.onNodeWithText("Link").performClick()
        assertThat(log).containsExactly("link:bansho://page/p2", "link:https://example.org/a").inOrder()
    }

    @Test
    fun aLinkIsTakenOffAgain() {
        state = state.copy(
            tools = state.tools.copy(tool = Tool.LASSO),
            // Real pages have ids such as this one; a link names its page by it.
            pages = pages.mapIndexed { index, page -> if (index == 4) page.copy(id = LINKED_PAGE) else page },
            selection = SelectionInfo(left = 900f, top = 520f, right = 1300f, bottom = 700f, count = 1, link = "bansho://page/$LINKED_PAGE"),
        )
        show()
        compose.onNodeWithContentDescription("Link").performClick()
        compose.onNode(isSelected() and hasAnyDescendant(hasText("Page 5")), useUnmergedTree = true).assertExists()
        compose.onNodeWithText("Remove link").performClick()
        assertThat(log).containsExactly("link:null")
    }

    @Test
    fun aSelectedTableGrowsAndShrinks() {
        val table = TableElement.blank("t", "p1", 1, rows = 3, columns = 3, fontSize = 18f, color = 0xFF1C2120.toInt(), transform = Affine.IDENTITY)
        state = state.copy(
            tools = state.tools.copy(tool = Tool.LASSO),
            selection = SelectionInfo(left = 900f, top = 520f, right = 1300f, bottom = 700f, count = 1, table = table),
        )
        show()
        compose.onNodeWithContentDescription("Rows and columns").performClick()
        captureScreen("editor-selection-table")
        compose.onNodeWithText("Add a row").performClick()
        compose.onNodeWithText("Add a column").performClick()
        compose.onNodeWithText("Remove the last row").performClick()
        compose.onNodeWithText("Heading row").performClick()
        assertThat(log).containsExactly("table:4x3:true", "table:4x4:true", "table:3x4:true", "table:3x4:false").inOrder()
    }

    @Test
    fun aVideoIsWatchedOnYouTubeWhicheverFormItsAddressTook() {
        val watch = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"
        assertThat(watchAddress("https://youtu.be/dQw4w9WgXcQ")).isEqualTo(watch)
        assertThat(watchAddress("https://www.youtube.com/shorts/dQw4w9WgXcQ")).isEqualTo(watch)
        assertThat(watchAddress("https://example.org/notes")).isNull()
    }
}

private const val LINKED_PAGE = "01890a5d-ac96-774b-bcce-b302099a8057"

internal const val TABLET_PORTRAIT = "w800dp-h1280dp-xhdpi"
