package app.bansho.ui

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
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.bansho.data.PictureImporter
import app.bansho.editor.Defaults
import app.bansho.editor.EditorSession
import app.bansho.editor.EraserMode
import app.bansho.editor.FingerMode
import app.bansho.editor.Tool
import app.bansho.editor.ToolState
import app.bansho.ink.SelectionInfo
import app.bansho.model.PageSize
import app.bansho.model.Paper
import app.bansho.model.PaperTemplate
import app.bansho.model.PaperTone
import app.bansho.model.ShapeKind
import app.bansho.settings.PageFlow
import app.bansho.stickers.StickerMarks
import app.bansho.stickers.StickerShelf
import app.bansho.ui.editor.EditorCallbacks
import app.bansho.ui.editor.EditorScreen
import app.bansho.ui.editor.EditorUiState
import app.bansho.ui.editor.ExportState
import app.bansho.ui.editor.PageInfo
import app.bansho.ui.editor.ThumbnailSource
import app.bansho.ui.theme.BanshoTheme
import app.bansho.ui.theme.Tone
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.google.common.truth.Truth.assertThat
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
        dismissPictureFailure = {
            log += "pictureFailureRead"
            state = state.copy(pictureFailure = null)
        },
    )

    /** The stickers that ship with the app, read from its assets as on a device. */
    private val stickers = StickerShelf(ApplicationProvider.getApplicationContext<Application>().assets)

    private val thumbnails = object : ThumbnailSource {
        override suspend fun load(pageId: String, version: Int): Bitmap =
            Fixtures.pagePicture(paper, PageSize.A4, seed = pageId.hashCode(), width = 240)
    }

    private fun show() {
        val page = Fixtures.pagePicture(paper, PageSize.A4, seed = 7, width = 1100)
        // The app reads these two as it starts, so the tray has them from its first frame. So does the test.
        stickers.art(StickerMarks.FACE)
        stickers.art(StickerMarks.ARROW, Defaults.INK_BLACK)
        compose.setContent {
            BanshoTheme {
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

    private fun capture(name: String) = compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")

    /** Captures the whole screen, menus and dialogs included, once the interface has settled. */
    private fun captureScreen(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test
    fun penIsInHandByDefault() {
        show()
        compose.onNodeWithContentDescription("Pen").assertIsSelected()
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
            Tool.LASSO to "Lasso select",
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

    @Test
    fun coloursAndWidthsArePickedAndEdited() {
        show()
        // The tool in hand keeps its menu shut until it is tapped.
        compose.onNodeWithContentDescription("Colour 2").assertDoesNotExist()
        compose.onNodeWithContentDescription("Pen").performClick()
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

        // Tapping the tool in hand again puts its menu away.
        compose.onNodeWithContentDescription("Pen").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Colour 2").assertDoesNotExist()
    }

    @Test
    fun everySettingOfAToolIsOnItsCard() {
        show()
        compose.onNodeWithContentDescription("Pen").performClick()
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
    fun paperIsChangedFromTheCardOverTheCards() {
        show()
        compose.onNodeWithContentDescription("Paper").performClick()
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
        // Choosing a paper leaves the card open and the pen in hand; its own button shuts it.
        compose.onNodeWithContentDescription("Cornell").assertIsDisplayed()
        assertThat(state.tools.tool).isEqualTo(Tool.PEN)
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNodeWithContentDescription("Cornell").assertDoesNotExist()
    }

    @Test
    fun stickersHaveAToolOfTheirOwnAndAStickerIsChosenFromItsPack() {
        show()
        compose.onNodeWithContentDescription("Stickers and arrows").performClick()
        compose.onNodeWithContentDescription("Stickers and arrows").assertIsSelected()
        // The card holds the two groups and nothing of the paper.
        compose.onNodeWithText("Stickers").assertIsSelected()
        compose.onNodeWithText("Arrows").assertIsNotSelected()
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
        assertThat(state.tools.tool).isEqualTo(Tool.PEN)
    }

    @Test
    fun aPackIsChosenWithinTheStickers() {
        show()
        compose.onNodeWithContentDescription("Stickers and arrows").performClick()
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
    fun arrowsAreAGroupOfTheirOwnDrawnInBlackUnlessAskedOtherwise() {
        show()
        compose.onNodeWithContentDescription("Stickers and arrows").performClick()
        compose.onNodeWithText("Arrows").performClick()
        compose.onNodeWithText("Arrows").assertIsSelected()
        compose.onNodeWithText("Stickers").assertIsNotSelected()
        // The packs of pictures belong to the other group and are not offered here.
        compose.onNodeWithContentDescription("Cheeky Piggies pack").assertDoesNotExist()
        // Arrows start out in the pen's black; the grey they were drawn in is there to choose.
        compose.onNodeWithContentDescription("Arrow colour 1").assertIsSelected()
        compose.onNodeWithContentDescription("Arrows as drawn").assertIsNotSelected()
        val black = Defaults.INK_BLACK
        compose.waitUntil(10_000) { stickers.cached("arrows/arrow-12", black) != null }
        captureScreen("editor-panel-arrows")
        compose.onNodeWithContentDescription("Arrow 3").performClick()
        assertThat(log).containsExactly("sticker:arrows/arrow-3:${Integer.toHexString(black)}")
    }

    @Test
    fun theStickerAndTheArrowInTheTrayEachOpenTheirOwnPart() {
        show()
        val tool = compose.onNodeWithContentDescription("Stickers and arrows")
        // The arrow stands to the right in the slot, the sticker to the left and across its middle.
        tool.performTouchInput { click(Offset(center.x + 26.dp.toPx(), center.y + 8.dp.toPx())) }
        compose.onNodeWithText("Arrows").assertIsSelected()
        compose.onNodeWithContentDescription("Arrows as drawn").performClick()
        compose.onNodeWithContentDescription("Arrow 1").performClick()
        tool.performTouchInput { click(Offset(center.x - 22.dp.toPx(), center.y + 12.dp.toPx())) }
        compose.onNodeWithText("Stickers").assertIsSelected()
        compose.onNodeWithContentDescription("Hi").performClick()
        // Opened from the arrow again, the colour chosen for arrows is as it was left.
        tool.performTouchInput { click(Offset(center.x + 26.dp.toPx(), center.y + 8.dp.toPx())) }
        compose.onNodeWithText("Arrows").assertIsSelected()
        compose.onNodeWithContentDescription("Arrows as drawn").assertIsSelected()
        assertThat(log).containsExactly("sticker:arrows/arrow-1", "sticker:cheeky-piggies/hi").inOrder()
    }

    @Test
    fun anArrowIsPlacedInTheColourChosenForArrows() {
        show()
        val tool = compose.onNodeWithContentDescription("Stickers and arrows")
        tool.performClick()
        compose.onNodeWithText("Arrows").performClick()
        compose.onNodeWithContentDescription("Arrow colour 2").performClick()
        compose.onNodeWithContentDescription("Arrow colour 2").assertIsSelected()
        compose.onNodeWithContentDescription("Arrow colour 1").assertIsNotSelected()
        val red = Defaults.INK_RED
        compose.waitUntil(10_000) {
            stickers.cached("arrows/arrow-12", red) != null && stickers.cached(StickerMarks.ARROW, red) != null
        }
        captureScreen("editor-panel-arrows-red")
        compose.onNodeWithContentDescription("Arrow 3").performClick()
        assertThat(log).containsExactly("sticker:arrows/arrow-3:${Integer.toHexString(red)}")
        // The colour stays chosen for the next arrow, and pictures are never given it.
        tool.performTouchInput { click(Offset(center.x + 26.dp.toPx(), center.y + 8.dp.toPx())) }
        compose.onNodeWithContentDescription("Arrow colour 2").assertIsSelected()
        compose.onNodeWithText("Stickers").performClick()
        compose.onNodeWithContentDescription("OK").performClick()
        assertThat(log.last()).isEqualTo("sticker:cheeky-piggies/ok")
    }

    @Test
    fun searchLooksThroughEveryPack() {
        show()
        compose.onNodeWithContentDescription("Stickers and arrows").performClick()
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
        compose.onNodeWithContentDescription("Stickers and arrows").performClick()
        compose.onNodeWithContentDescription("Search stickers").performClick()
        compose.onNodeWithText("Search stickers").performTextInput("zebra")
        compose.onNodeWithText("No sticker is called that.").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close sticker search").performClick()
        compose.onNodeWithText("No sticker is called that.").assertDoesNotExist()
        compose.onNodeWithText("Stickers").assertIsSelected()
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
    fun aPenHeldOverTheTrayStirsWhatItPointsAt() {
        show()
        // A hovering pen arrives as a pointer that is over a thing without pressing it.
        compose.onNodeWithContentDescription("Shapes").performMouseInput { moveTo(center + Offset(36f, 30f)) }
        compose.onNodeWithContentDescription("Highlighter").performMouseInput { moveTo(center) }
        compose.onNodeWithContentDescription("Paper").performMouseInput { moveTo(center) }
        compose.onNodeWithContentDescription("Stickers and arrows").performMouseInput {
            moveTo(Offset(center.x - 22.dp.toPx(), center.y + 12.dp.toPx()))
        }
        compose.mainClock.advanceTimeBy(400)
        capture("editor-tray-hover")
        // Pointing changes nothing but the look: the pen is still in hand.
        assertThat(state.tools.tool).isEqualTo(Tool.PEN)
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
    fun undoRedoAndBack() {
        show()
        compose.onNodeWithContentDescription("Undo").performClick()
        compose.onNodeWithContentDescription("Redo").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Back to library").performClick()
        assertThat(log).containsExactly("undo", "back").inOrder()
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
    fun thePrintInTheTrayAsksForAPicture() {
        show()
        compose.onNodeWithContentDescription("Add picture").performClick()
        assertThat(log).containsExactly("picture")
        // A picture is brought in, not held: the pen stays in hand.
        assertThat(state.tools.tool).isEqualTo(Tool.PEN)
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
        compose.onNodeWithText("Colour").assertDoesNotExist()
        compose.onNodeWithText("Duplicate").performClick()
        compose.onNodeWithText("Delete").performClick()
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
        compose.onNodeWithText("Duplicate").performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Done").performClick()
        compose.onNodeWithText("Colour").performClick()
        compose.onNodeWithContentDescription("Colour 7").performClick()
        assertThat(log).containsExactly(
            "selection:duplicate",
            "selection:delete",
            "selection:done",
            "selection:colour:ffc2382e",
        ).inOrder()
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
    @Config(qualifiers = TABLET_PORTRAIT)
    fun tabletPortrait() {
        state = state.copy(tools = state.tools.copy(tool = Tool.SHAPE))
        show()
        capture("editor-tablet-portrait")
    }
}

internal const val TABLET_PORTRAIT = "w800dp-h1280dp-xhdpi"
