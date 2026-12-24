package app.bansho.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import app.bansho.data.linked.LinkedFolder
import app.bansho.data.sync.CloudSync
import app.bansho.data.sync.Progress
import app.bansho.data.sync.drive.DriveSpace
import app.bansho.model.Folder
import app.bansho.model.Paper
import app.bansho.model.PaperTemplate
import app.bansho.model.PaperTone
import app.bansho.settings.LibrarySort
import app.bansho.sync.GoogleDrive
import app.bansho.ui.library.FolderItem
import app.bansho.ui.library.LibraryCallbacks
import app.bansho.ui.library.LibraryScreen
import app.bansho.ui.library.LibrarySection
import app.bansho.ui.library.LibraryUiState
import app.bansho.ui.theme.BanshoTheme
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
 * The library screen, rendered and clicked for real: every control here is
 * exercised with a pointer, and each state is captured as an image.
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = TABLET)
class LibraryScreenTest {
    @get:Rule
    val compose = createComposeRule()

    private val log = ArrayList<String>()

    private fun callbacks() = LibraryCallbacks(
        showSection = { log += "section:$it" },
        openFolder = { log += "folder:$it" },
        search = { if (it.isNotEmpty()) log += "search:$it" },
        setSort = { log += "sort:$it" },
        open = { log += "open:$it" },
        createNotebook = { title, paper, landscape, letter, cover ->
            log += "create:$title:${paper.template}:${paper.tone}:$landscape:$letter:$cover"
        },
        importPdf = { log += "import" },
        rename = { id, title -> log += "rename:$id:$title" },
        setFavourite = { id, value -> log += "favourite:$id:$value" },
        setCover = { id, cover -> log += "cover:$id:$cover" },
        duplicate = { id, title -> log += "duplicate:$id:$title" },
        move = { id, folder -> log += "move:$id:$folder" },
        trash = { log += "trash:$it" },
        restore = { log += "restore:$it" },
        deleteForever = { log += "delete:$it" },
        emptyTrash = { log += "emptyTrash" },
        createFolder = { log += "newFolder:$it" },
        renameFolder = { id, name -> log += "renameFolder:$id:$name" },
        deleteFolder = { log += "deleteFolder:$it" },
        moveFolder = { id, parent -> log += "moveFolder:$id:$parent" },
        setFolderColour = { id, colour -> log += "folderColour:$id:$colour" },
        setAppearance = { log += "appearance:$it" },
        chooseLinkedFolder = { log += "chooseLinkedFolder" },
        unlinkFolder = { log += "unlinkFolder" },
        connectDrive = { log += "connectDrive" },
        syncNow = { log += "syncNow" },
        disconnectDrive = { log += "disconnectDrive" },
        dismissConnectFailure = { log += "dismissConnectFailure" },
        dismissSyncOffer = { log += "dismissSyncOffer:$it" },
        dismissImportFailure = { log += "dismissImport" },
    )

    private fun show(state: LibraryUiState, dark: Boolean = false) = show(dark) { state }

    /** Shows a library whose state a test goes on to change. */
    private fun show(dark: Boolean = false, state: () -> LibraryUiState) {
        compose.setContent { BanshoTheme(dark = dark) { LibraryScreen(state(), Fixtures.covers, callbacks()) } }
    }

    private fun capture(name: String) = compose.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")

    /** Captures the whole screen, menus and dialogs included, once the interface has settled. */
    private fun captureScreen(name: String) {
        compose.waitForIdle()
        captureScreenRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test
    fun populatedLibrary() {
        show(Fixtures.populated)
        compose.onNodeWithText("Organic Chemistry").assertIsDisplayed()
        capture("library-populated")
    }

    @Test
    fun firstRun() {
        show(Fixtures.firstRun)
        compose.onNodeWithText("No notebooks yet.", substring = true).assertIsDisplayed()
        compose.onNodeWithText("New notebook").assertIsDisplayed()
        capture("library-first-run")
        // The two outlines on the empty shelf are real ways in.
        compose.onNodeWithText("Import a PDF").performClick()
        compose.onNodeWithText("New notebook").performClick()
        compose.onNodeWithText("Create").performClick()
        assertThat(log.first()).isEqualTo("import")
        assertThat(log.last()).startsWith("create:")
    }

    @Test
    fun insideFolder() {
        show(Fixtures.insideFolder)
        compose.onNodeWithText("Semester 2").assertIsDisplayed()
        capture("library-folder")
        compose.onNodeWithContentDescription("All notebooks").performClick()
        assertThat(log).contains("folder:null")
    }

    @Test
    fun trailLeadsBackThroughEveryFolderAbove() {
        val outer = Fixtures.folders[0].folder
        val inner = Folder("f9", "Week 3", outer.id, 0L, 0L)
        show(Fixtures.insideFolder.copy(path = listOf(outer, inner)))
        compose.onNodeWithText("Week 3").assertIsDisplayed()
        compose.onNodeWithText("Semester 2").performClick()
        compose.onNodeWithContentDescription("All notebooks").performClick()
        assertThat(log).containsExactly("folder:f1", "folder:null").inOrder()
    }

    @Test
    fun trash() {
        show(Fixtures.trash)
        capture("library-trash")
        compose.onNodeWithText("Empty trash").performClick()
        captureScreen("library-empty-trash-dialog")
        // The confirm button inside the dialog carries the same words.
        compose.onNodeWithText("Empty the trash?").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = PHONE)
    fun phone() {
        show(Fixtures.populated)
        capture("library-phone")
    }

    @Test
    @Config(qualifiers = PHONE)
    fun onAPhoneTheGreetingKeepsClearOfTheButtonsBesideIt() {
        val status = CloudSync.Status(account = "student@gmail.com", problem = CloudSync.Problem.OFFLINE)
        show(Fixtures.populated.copy(cloud = status))
        compose.onNodeWithContentDescription("Sync: Offline. Syncs when you are back online").assertIsDisplayed()
        capture("library-phone-sync")
    }

    @Test
    fun tabsSwitchSections() {
        show(Fixtures.populated)
        compose.onNodeWithText("All").assertIsSelected()
        // The views not in force wait as bare icons, named for a screen reader.
        compose.onNodeWithContentDescription("Favourites").performClick()
        compose.onNodeWithContentDescription("Trash").performClick()
        assertThat(log).containsExactly("section:FAVOURITES", "section:TRASH").inOrder()
    }

    @Test
    fun tilesOpenNotebooksAndFolders() {
        show(Fixtures.populated)
        compose.onNodeWithContentDescription("Linear Algebra").performClick()
        compose.onNodeWithContentDescription("Semester 2").performClick()
        compose.onNodeWithContentDescription("Create").performClick()
        compose.onNodeWithText("Import a PDF").performClick()
        assertThat(log).containsExactly("open:n2", "folder:f1", "import").inOrder()
    }

    @Test
    fun searchReportsWhatIsTyped() {
        show(Fixtures.populated)
        compose.onNodeWithContentDescription("Search").performClick()
        compose.onNodeWithText("Search notebooks").performTextInput("alg")
        compose.waitForIdle()
        assertThat(log.last()).isEqualTo("search:alg")
        captureScreen("library-search-open")
        // Closing folds the field away and leaves the round button in its place.
        compose.onNodeWithContentDescription("Close search").performClick()
        compose.onNodeWithContentDescription("Search").assertIsDisplayed()
        compose.onNodeWithText("Search notebooks").assertDoesNotExist()
    }

    @Test
    fun anEmptyFolderSaysSoOnceAndOffersAStart() {
        show(Fixtures.insideFolder.copy(notebooks = emptyList()))
        compose.onNodeWithText("This folder is empty.").assertIsDisplayed()
        capture("library-empty-folder")
        compose.onNodeWithText("Import a PDF").performClick()
        assertThat(log).containsExactly("import")
    }

    @Test
    fun emptyViewsThatCannotCreateOfferNothingToTap() {
        show(Fixtures.populated.copy(section = LibrarySection.FAVOURITES, folders = emptyList(), notebooks = emptyList()))
        compose.onNodeWithText("No favourites yet. Mark a notebook from its menu.").assertIsDisplayed()
        compose.onNodeWithText("New notebook").assertDoesNotExist()
        capture("library-empty-favourites")
    }

    @Test
    fun aViewInForceShowsItsName() {
        show(Fixtures.trash)
        compose.onNodeWithText("Trash").assertIsSelected()
        compose.onNodeWithText("All").performClick()
        assertThat(log).containsExactly("section:NOTEBOOKS")
    }

    @Test
    @Config(qualifiers = TEST_TABLET_UPRIGHT)
    fun tabletUpright() {
        show(Fixtures.populated)
        capture("library-tablet-upright")
    }

    @Test
    @Config(qualifiers = TEST_TABLET_UPRIGHT, fontScale = 1.3f)
    fun largeTextIsNeverCutToFitACard() {
        show(Fixtures.populated)
        compose.onNodeWithText("Organic Chemistry").assertIsDisplayed()
        capture("library-large-text")
    }

    @Test
    fun newNotebookDialogCreatesWithTheChosenOptions() {
        show(Fixtures.populated)
        compose.onNodeWithContentDescription("Create").performClick()
        captureScreen("library-create-menu")
        compose.onNodeWithText("New notebook").performClick()
        compose.onNodeWithText("Untitled").performTextInput("Optics")
        compose.onNodeWithContentDescription("Grid").performClick()
        compose.onNodeWithContentDescription("Ivory").performClick()
        compose.onNodeWithText("Landscape").performClick()
        compose.onNodeWithContentDescription("Cover colour 4").performClick()
        captureScreen("library-new-notebook-dialog")
        compose.onNodeWithText("Create").performClick()
        assertThat(log).containsExactly(
            "create:Optics:${PaperTemplate.GRID}:${PaperTone.IVORY}:true:false:3",
        )
    }

    @Test
    fun notebookMenuActionsAllFire() {
        show(Fixtures.populated)
        compose.onNodeWithContentDescription("Options for Linear Algebra").performClick()
        captureScreen("library-notebook-menu")
        compose.onNodeWithText("Add to favourites").performClick()
        compose.onNodeWithContentDescription("Options for Linear Algebra").performClick()
        compose.onNodeWithText("Duplicate").performClick()
        compose.onNodeWithContentDescription("Options for Linear Algebra").performClick()
        compose.onNodeWithText("Move to trash").performClick()
        compose.onNodeWithContentDescription("Options for Linear Algebra").performClick()
        compose.onNodeWithContentDescription("Cover colour 2").performClick()
        assertThat(log).containsExactly(
            "favourite:n2:true",
            "duplicate:n2:Linear Algebra copy",
            "trash:n2",
            "cover:n2:1",
        ).inOrder()
    }

    @Test
    fun renameAndMoveGoThroughTheirDialogs() {
        show(Fixtures.populated)
        compose.onNodeWithContentDescription("Options for Lab journal").performClick()
        compose.onNodeWithText("Rename").performClick()
        compose.onNodeWithText("Rename notebook").assertIsDisplayed()
        compose.onNodeWithText("Save").performClick()
        compose.onNodeWithContentDescription("Options for Lab journal").performClick()
        compose.onNodeWithText("Move to folder").performClick()
        captureScreen("library-move-dialog")
        // The folder's tile is still on screen behind the dialog; pick the dialog's row.
        compose.onNode(hasText("Exam prep") and isSelectable()).performClick()
        assertThat(log).containsExactly("rename:n4:Lab journal", "move:n4:f2").inOrder()
    }

    @Test
    fun sortAndNewFolderLiveInTheOptionsMenu() {
        show(Fixtures.populated)
        compose.onNodeWithContentDescription("Library options").performClick()
        captureScreen("library-options-menu")
        compose.onNodeWithText("Name").performClick()
        compose.onNodeWithContentDescription("Library options").performClick()
        compose.onNodeWithText("New folder").performClick()
        compose.onNodeWithText("Folder").performTextInput("Physics")
        compose.onNodeWithText("Create").performClick()
        assertThat(log).containsExactly("sort:${LibrarySort.NAME}", "newFolder:Physics").inOrder()
    }

    @Test
    fun aNotebookCarriedOntoAFolderGoesIntoIt() {
        show(Fixtures.populated)
        compose.carry("Lab journal", "Exam prep")
        assertThat(log).containsExactly("move:n4:f2")
        // Where it went is said, with a way to put it back.
        compose.onNodeWithText("Moved to Exam prep").assertIsDisplayed()
        captureScreen("library-moved-notice")
        compose.onNodeWithText("Undo").performClick()
        assertThat(log).containsExactly("move:n4:f2", "move:n4:null").inOrder()
    }

    @Test
    fun aCardInHandLiftsAndTheFolderUnderItOpens() {
        show(Fixtures.populated)
        val to = compose.onNodeWithContentDescription("Semester 2").fetchSemanticsNode().boundsInRoot.center
        val node = compose.onNodeWithContentDescription("Linear Algebra")
        val from = node.fetchSemanticsNode().boundsInRoot.topLeft
        node.performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 150)
            val end = to - from + Offset(30f, 20f)
            for (step in 1..10) moveTo(center + (end - center) * (step / 10f))
        }
        compose.waitForIdle()
        captureScreen("library-carrying")
        node.performTouchInput { up() }
        compose.waitForIdle()
        assertThat(log).containsExactly("move:n2:f1")
    }

    @Test
    fun aFolderCarriedOntoAnotherFolderGoesIntoIt() {
        show(Fixtures.populated)
        compose.carry("Semester 2", "Exam prep")
        assertThat(log).containsExactly("moveFolder:f1:f2")
    }

    @Test
    fun aFolderCannotBeDroppedIntoItselfAndFliesBackToItsPlace() {
        show(Fixtures.populated)
        val node = compose.onNodeWithContentDescription("Semester 2")
        node.performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 150)
            moveBy(Offset(60f, 40f))
            moveBy(Offset(-40f, -20f))
            up()
        }
        compose.waitForIdle()
        assertThat(log).isEmpty()
        compose.onNodeWithContentDescription("Semester 2").assertIsDisplayed()
        // Nothing of the carry is left behind once the card is home.
        compose.onNodeWithText("Rename folder").assertDoesNotExist()
    }

    @Test
    fun aCardHeldStillOpensItsMenuInsteadOfBeingCarried() {
        show(Fixtures.populated)
        compose.onNodeWithContentDescription("Linear Algebra").performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 150)
            up()
        }
        compose.waitForIdle()
        compose.onNodeWithText("Move to folder").assertIsDisplayed()
        // Held, it is not opened as a tap would open it.
        assertThat(log).isEmpty()
    }

    @Test
    fun aNotebookInAFolderCanBeCarriedOutToTheTopThroughTheTrail() {
        val outer = Fixtures.folders[0].folder
        val inner = Folder("f9", "Week 3", outer.id, 0L, 0L)
        val inside = Fixtures.insideFolder.notebooks.map { it.copy(notebook = it.notebook.copy(folderId = inner.id)) }
        show(Fixtures.insideFolder.copy(path = listOf(outer, inner), notebooks = inside))
        // The folder above, named in the trail, and the top of the library, drawn there as a house.
        compose.carry("Organic Chemistry", compose.onNodeWithText("Semester 2"))
        compose.carry("Linear Algebra", "All notebooks")
        assertThat(log).containsExactly("move:n1:f1", "move:n2:null").inOrder()
    }

    @Test
    fun aFolderIsPaintedFromItsMenu() {
        show(Fixtures.populated)
        compose.onNodeWithContentDescription("Options for folder Semester 2").performClick()
        compose.onNodeWithText("Folder colour").assertIsDisplayed()
        captureScreen("library-folder-menu")
        // The first colour offered is coral, the fourth of the folder colours.
        compose.onNodeWithContentDescription("Folder colour 1").performClick()
        assertThat(log).containsExactly("folderColour:f1:3")
    }

    @Test
    fun aFolderMovesThroughATreeThatLeavesOutItselfAndWhatIsInIt() {
        val top = Fixtures.folders.map { it.folder }
        val week = Folder("f3", "Week 3", "f1", 0L, 0L)
        val notes = Folder("f4", "Lecture notes", "f3", 0L, 0L, colour = 7)
        show(Fixtures.populated.copy(allFolders = top + week + notes))
        compose.onNodeWithContentDescription("Options for folder Semester 2").performClick()
        compose.onNodeWithText("Move to folder").performClick()
        captureScreen("library-move-folder-dialog")
        // Itself, and the folders inside it however deep, cannot be chosen; nor where it already is.
        compose.onNode(hasText("Week 3") and isSelectable()).assertIsNotEnabled()
        compose.onNode(hasText("Lecture notes") and isSelectable()).assertIsNotEnabled()
        compose.onNode(hasText("Semester 2") and isSelectable()).assertIsNotEnabled()
        compose.onNode(hasText("Library (no folder)") and isSelectable()).assertIsSelected()
        compose.onNode(hasText("Exam prep") and isSelectable()).performClick()
        assertThat(log).containsExactly("moveFolder:f1:f2")
    }

    @Test
    fun aFolderSaysWhatItHolds() {
        val empty = FolderItem(Folder("f5", "Spare", null, 0L, 0L), 0)
        show(Fixtures.populated.copy(folders = Fixtures.folders + empty))
        compose.onNodeWithText("2 folders").assertIsDisplayed()
        compose.onNodeWithText("Empty").assertIsDisplayed()
    }

    @Test
    fun theLicencesTheAppCarriesCanBeRead() {
        show(Fixtures.populated)
        compose.onNodeWithContentDescription("Library options").performClick()
        compose.onNodeWithText("Open-source licences").performClick()
        // The notices come from the copy built into the app, word for word: the fonts first,
        // the drawings adapted from other projects at the end, out of sight until scrolled to.
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Fonts for typed words").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Bansho is licensed under the GNU AGPL v3.0", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Tool tray design and artwork, from AFFiNE").assertDoesNotExist()
        captureScreen("library-licences")
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("Open-source licences").assertDoesNotExist()
    }

    @Test
    fun theLibraryByNight() {
        show(Fixtures.populated, dark = true)
        compose.onNodeWithText("Organic Chemistry").assertIsDisplayed()
        capture("library-dark")
        compose.onNodeWithContentDescription("Options for folder Semester 2").performClick()
        captureScreen("library-dark-folder-menu")
    }

    @Test
    fun theLinkedFolderIsExplainedBeforeOneIsChosen() {
        show(Fixtures.populated)
        compose.onNodeWithContentDescription("Library options").performClick()
        compose.onNodeWithText("Linked folder").performClick()
        compose.onNodeWithText("Link a folder").assertIsDisplayed()
        captureScreen("library-linked-folder-new")
        compose.onNodeWithText("Choose folder").performClick()
        assertThat(log).containsExactly("chooseLinkedFolder")
    }

    @Test
    fun aLinkedFolderShowsHowItStands() {
        show(Fixtures.populated.copy(linked = LinkedFolder.Status(folderName = "Bansho", lastSync = 1L)))
        compose.onNodeWithContentDescription("Library options").performClick()
        compose.onNodeWithText("Linked folder").performClick()
        compose.onNodeWithText("Up to date").assertIsDisplayed()
        captureScreen("library-linked-folder")
        compose.onNodeWithText("Stop linking").performClick()
        assertThat(log).containsExactly("unlinkFolder")
    }

    @Test
    fun aFolderThatCannotBeReachedSaysSo() {
        show(
            Fixtures.populated.copy(linked = LinkedFolder.Status(folderName = "Bansho", problem = LinkedFolder.Problem.NO_ACCESS)),
            dark = true,
        )
        compose.onNodeWithContentDescription("Library options").performClick()
        compose.onNodeWithText("Linked folder").performClick()
        compose.onNodeWithText("Bansho can no longer write here. Choose the folder again.").assertIsDisplayed()
        captureScreen("library-linked-folder-problem-dark")
        compose.onNodeWithText("Change folder").performClick()
        assertThat(log).containsExactly("chooseLinkedFolder")
    }

    @Test
    fun anEmptyLibraryOffersToBringNotebooksOverFromGoogleDrive() {
        show(Fixtures.firstRun)
        compose.onNodeWithText("Already use Bansho?").assertIsDisplayed()
        // It stands in the create button's place; the shelf itself has ways to start.
        compose.onNodeWithContentDescription("Create").assertDoesNotExist()
        compose.onNodeWithText("New notebook").assertIsDisplayed()
        capture("library-first-run")
        compose.onNodeWithText("Continue with Google").performClick()
        compose.onNodeWithText("Not now").performClick()
        assertThat(log).containsExactly("connectDrive", "dismissSyncOffer:BRING_OVER").inOrder()
    }

    @Test
    fun noOfferOnceAnAccountIsConnected() {
        show(Fixtures.firstRun.copy(cloud = CloudSync.Status(account = "student@gmail.com")))
        compose.onNodeWithText("Already use Bansho?").assertDoesNotExist()
        compose.onNodeWithText("Continue with Google").assertDoesNotExist()
    }

    @Test
    fun aFewNotebooksBringOneOfferToSync() {
        show(Fixtures.populated.copy(liveNotebooks = 8))
        compose.onNodeWithText("Your notebooks, everywhere").assertIsDisplayed()
        capture("library-sync-offer")
        compose.onNodeWithText("Not now").performClick()
        assertThat(log).containsExactly("dismissSyncOffer:KEEP_EVERYWHERE")
    }

    @Test
    fun theCreateButtonIsBackOnceTheOfferIsPutAway() {
        var state by mutableStateOf(Fixtures.populated.copy(liveNotebooks = 8))
        compose.setContent { BanshoTheme(dark = false) { LibraryScreen(state, Fixtures.covers, callbacks()) } }
        compose.onNodeWithContentDescription("Create").assertDoesNotExist()
        state = state.copy(syncSuggestionDismissed = true)
        compose.onNodeWithText("Your notebooks, everywhere").assertDoesNotExist()
        compose.onNodeWithContentDescription("Create").assertIsDisplayed()
    }

    @Test
    fun whereACardWentIsSaidBesideTheOffer() {
        show(Fixtures.populated.copy(liveNotebooks = 8))
        compose.carry("Lab journal", "Exam prep")
        captureScreen("library-moved-notice-beside-offer")
        val undo = compose.onNodeWithText("Undo").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val offer = compose.onNodeWithText("Continue with Google").fetchSemanticsNode().boundsInRoot
        assertThat(undo.right).isLessThan(offer.left)
    }

    @Test
    fun theOfferSaysWhyAConnectionFailed() {
        show(Fixtures.populated.copy(liveNotebooks = 8, connectFailure = GoogleDrive.Failure.OFFLINE), dark = true)
        compose.onNodeWithText("Bansho could not reach Google. Check your connection and try again.").assertIsDisplayed()
        capture("library-sync-offer-failed-dark")
    }

    @Test
    @Config(qualifiers = PHONE)
    fun theOfferFitsAPhone() {
        show(Fixtures.populated.copy(liveNotebooks = 8))
        compose.onNodeWithText("Continue with Google").assertIsDisplayed()
        capture("library-phone-sync-offer")
    }

    @Test
    fun syncIsExplainedBeforeAnAccountIsConnected() {
        show(Fixtures.populated)
        compose.onNodeWithContentDescription("Library options").performClick()
        compose.onNodeWithText("Sync").performClick()
        compose.onNodeWithText("Sync with Google Drive").assertIsDisplayed()
        captureScreen("library-sync-new")
        compose.onNodeWithText("Connect Google Drive").performClick()
        assertThat(log).containsExactly("connectDrive")
    }

    @Test
    fun aConnectionGoogleTurnedDownSaysWhy() {
        show(Fixtures.populated.copy(connectFailure = GoogleDrive.Failure.NOT_REGISTERED))
        compose.onNodeWithContentDescription("Library options").performClick()
        compose.onNodeWithText("Sync").performClick()
        compose.onNodeWithText("Google does not know this copy of Bansho yet, so it cannot connect.").assertIsDisplayed()
        captureScreen("library-sync-refused")
    }

    @Test
    fun aConnectedAccountShowsHowSyncStandsAtTheTop() {
        val status = CloudSync.Status(
            account = "student@gmail.com",
            lastSync = System.currentTimeMillis() - 5 * 60_000L,
            space = DriveSpace(used = 3_400_000_000L, limit = 16_106_127_360L),
        )
        show(Fixtures.populated.copy(cloud = status))
        captureScreen("library-sync-mark")
        compose.onNodeWithContentDescription("Sync: Synced 5 minutes ago").performClick()
        compose.onNodeWithText("student@gmail.com").assertIsDisplayed()
        compose.onNodeWithText("Synced 5 minutes ago").assertIsDisplayed()
        // Nothing waits on the person, so there is nothing to do but close it or stop syncing.
        compose.onNodeWithText("Try again").assertDoesNotExist()
        compose.onNodeWithText("Send now").assertDoesNotExist()
        captureScreen("library-sync")
        compose.onNodeWithText("Disconnect").performClick()
        compose.onNodeWithText("Stop syncing?").assertIsDisplayed()
        captureScreen("library-sync-stop")
        compose.onNodeWithText("Disconnect").performClick()
        assertThat(log).containsExactly("disconnectDrive")
    }

    @Test
    fun picturesWaitingForWifiCanBeSentNow() {
        val status = CloudSync.Status(
            account = "student@gmail.com",
            lastSync = System.currentTimeMillis() - 5 * 60_000L,
            waitingFiles = 2,
        )
        show(Fixtures.populated.copy(cloud = status))
        compose.onNodeWithContentDescription("Sync: 2 pictures and PDFs wait for Wi-Fi").performClick()
        compose.onNodeWithText("Send now").performClick()
        assertThat(log).containsExactly("syncNow")
    }

    @Test
    fun aSyncUnderWaySaysSo() {
        val status = CloudSync.Status(
            account = "student@gmail.com",
            syncing = true,
            progress = Progress(Progress.Phase.SENDING, done = 120, total = 840),
        )
        show(Fixtures.populated.copy(cloud = status), dark = true)
        captureScreen("library-sync-mark-syncing-dark")
        compose.onNodeWithContentDescription("Sync: Syncing…").performClick()
        compose.onNodeWithText("Syncing…").assertIsDisplayed()
        captureScreen("library-sync-sending-dark")
    }

    @Test
    fun beingOfflineShowsAtTheTopAndCanBeRetried() {
        val status = CloudSync.Status(
            account = "student@gmail.com",
            lastSync = System.currentTimeMillis() - 60 * 60_000L,
            problem = CloudSync.Problem.OFFLINE,
        )
        show(Fixtures.populated.copy(cloud = status))
        compose.onNodeWithText("Offline").assertDoesNotExist()
        captureScreen("library-sync-mark-offline")
        compose.onNodeWithContentDescription("Sync: Offline. Syncs when you are back online").performClick()
        compose.onNodeWithText("Offline. Syncs when you are back online").assertIsDisplayed()
        compose.onNodeWithText("Try again").performClick()
        assertThat(log).containsExactly("syncNow")
    }

    @Test
    fun searchingPutsTheSyncMarkAway() {
        val status = CloudSync.Status(account = "student@gmail.com", lastSync = System.currentTimeMillis())
        show(Fixtures.populated.copy(cloud = status))
        compose.onNodeWithContentDescription("Sync: Synced just now").assertIsDisplayed()
        compose.onNodeWithContentDescription("Search").performClick()
        compose.onNodeWithContentDescription("Sync: Synced just now").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = PHONE)
    fun theGreetingStaysWhereItIsHoweverSyncStands() {
        val synced = CloudSync.Status(account = "student@gmail.com", lastSync = System.currentTimeMillis())
        var state by mutableStateOf(Fixtures.populated.copy(cloud = synced))
        show { state }
        fun greeting() = compose.onNode(hasText("Good", substring = true)).fetchSemanticsNode().boundsInRoot
        val before = greeting()
        for (problem in CloudSync.Problem.entries) {
            state = state.copy(cloud = synced.copy(problem = problem))
            compose.waitForIdle()
            assertThat(greeting()).isEqualTo(before)
        }
        captureScreen("library-phone-sync-trouble")
    }

    @Test
    @Config(qualifiers = PHONE)
    fun theNewNotebookDialogFitsAPhone() {
        show(Fixtures.populated)
        compose.onNodeWithContentDescription("Create").performClick()
        compose.onNodeWithText("New notebook").performClick()
        for (name in listOf("Blank", "Ruled", "Grid", "Dots", "Cornell")) compose.onNodeWithContentDescription(name).assertIsDisplayed()
        compose.onNodeWithContentDescription("Cover colour 6").assertIsDisplayed()
        for (name in listOf("A4", "Letter", "Portrait", "Landscape", "Cancel", "Create")) compose.onNodeWithText(name).assertIsDisplayed()
        // No sheet is squeezed: the five are the same width.
        val widths = listOf("Blank", "Cornell").map { compose.onNodeWithContentDescription(it).fetchSemanticsNode().boundsInRoot.width }
        assertThat(widths[0]).isWithin(1f).of(widths[1])
        captureScreen("library-phone-new-notebook")
    }

    @Test
    @Config(qualifiers = "w320dp-h560dp-xhdpi")
    fun onAShortScreenTheNewNotebookDialogKeepsItsButtons() {
        show(Fixtures.populated)
        compose.onNodeWithContentDescription("Create").performClick()
        compose.onNodeWithText("New notebook").performClick()
        compose.onNodeWithText("Create").assertIsDisplayed()
        // The last colour is all there, however narrow the phone.
        val screen = compose.onNodeWithText("Create").fetchSemanticsNode().boundsInRoot.right
        assertThat(compose.onNodeWithContentDescription("Cover colour 6").fetchSemanticsNode().boundsInRoot.right).isAtMost(screen)
        captureScreen("library-short-new-notebook")
        compose.onNodeWithText("Landscape").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aSyncThatNeedsSigningInAgainOffersIt() {
        val status = CloudSync.Status(account = "student@gmail.com", problem = CloudSync.Problem.SIGN_IN)
        show(Fixtures.populated.copy(cloud = status), dark = true)
        captureScreen("library-sync-mark-sign-in-dark")
        compose.onNodeWithContentDescription("Sync: Sign in again to keep syncing").performClick()
        compose.onNodeWithText("Sign in again to keep syncing").assertIsDisplayed()
        captureScreen("library-sync-sign-in-dark")
        compose.onNodeWithText("Sign in again").performClick()
        assertThat(log).containsExactly("connectDrive")
    }

    @Test
    fun theAppearanceIsChosenFromTheLibraryMenu() {
        show(Fixtures.populated)
        compose.onNodeWithContentDescription("Library options").performClick()
        compose.onNodeWithText("Match the system").assertIsSelected()
        captureScreen("library-appearance-menu")
        compose.onNodeWithText("Dark").performClick()
        assertThat(log).containsExactly("appearance:DARK")
    }

    @Test
    fun trashedNotebooksRestoreOrGoForGood() {
        show(Fixtures.trash)
        compose.onNodeWithContentDescription("Options for Old drafts").performClick()
        compose.onNodeWithText("Restore").performClick()
        compose.onNodeWithContentDescription("Options for Scratch").performClick()
        compose.onNodeWithText("Delete for good").performClick()
        compose.onNodeWithText("Delete this notebook for good?").assertIsDisplayed()
        captureScreen("library-delete-dialog")
        assertThat(log).containsExactly("restore:t1")
        // Unused sample values keep the fixtures honest about every paper type.
        assertThat(Paper.DEFAULT.template).isEqualTo(PaperTemplate.RULED)
        assertThat(LibrarySection.entries).hasSize(3)
    }
}

/**
 * Holds a card, carries it in a few steps to the middle of [target], and lets
 * go there. Both are found by what a screen reader calls them.
 */
private fun ComposeContentTestRule.carry(card: String, target: String) = carry(card, onNodeWithContentDescription(target))

/** Holds a card, carries it in a few steps to the middle of [target], and lets go there. */
private fun ComposeContentTestRule.carry(card: String, target: SemanticsNodeInteraction) {
    val to = target.fetchSemanticsNode().boundsInRoot.center
    val node = onNodeWithContentDescription(card)
    val from = node.fetchSemanticsNode().boundsInRoot.topLeft
    node.performTouchInput {
        down(center)
        advanceEventTime(viewConfiguration.longPressTimeoutMillis + 150)
        val end = to - from
        for (step in 1..10) moveTo(center + (end - center) * (step / 10f))
        up()
    }
    waitForIdle()
}

internal const val TABLET = "w1280dp-h800dp-xhdpi"
internal const val PHONE = "w411dp-h891dp-xxhdpi"

/** The shape of the tablet the app is tried on by hand: 1440 by 2304 pixels at 280 dpi, held upright. */
internal const val TEST_TABLET_UPRIGHT = "w823dp-h1317dp-280dpi"
