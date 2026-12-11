package app.bansho.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.bansho.data.db.BanshoDatabase
import app.bansho.data.db.BlobRow
import app.bansho.data.linked.toRecord
import app.bansho.data.sync.CloudState
import app.bansho.data.sync.DeviceInfo
import app.bansho.data.sync.RemoteFile
import app.bansho.data.sync.RemoteMissingException
import app.bansho.data.sync.RemoteStore
import app.bansho.data.sync.SyncEngine
import app.bansho.data.sync.SyncOutcome
import app.bansho.data.sync.SyncedSettings
import app.bansho.model.Affine
import app.bansho.model.BrushKind
import app.bansho.model.BrushSpec
import app.bansho.model.Element
import app.bansho.model.HlcClock
import app.bansho.model.Ids
import app.bansho.model.ImageElement
import app.bansho.model.PageSize
import app.bansho.model.Paper
import app.bansho.model.StrokeElement
import app.bansho.model.StrokePoints
import app.bansho.model.TextElement
import app.bansho.model.folder.FolderFormat
import app.bansho.model.sync.SyncLayout
import app.bansho.model.sync.UnsupportedStoreException
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import java.io.File
import java.util.TreeMap
import kotlin.random.Random
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Simulated devices, each with its own database, files and clock, syncing
 * through one store kept in memory. Whatever they do, and in whatever order
 * they sync, once each has synced after the last change they must hold the
 * same library.
 */
@RunWith(RobolectricTestRunner::class)
class SyncEngineTest {
    private lateinit var context: Context
    private val scratch = ArrayList<File>()
    private val devices = ArrayList<Device>()
    private lateinit var store: MemoryStore

    /** A store in memory. [onWrite] runs before each write, to make things happen mid-sync. */
    private class MemoryStore : RemoteStore {
        val files = TreeMap<String, ByteArray>()
        var onWrite: (String) -> Unit = {}

        override suspend fun list(): List<RemoteFile> = files.map { RemoteFile(it.key, it.value.size.toLong()) }

        override suspend fun read(name: String): ByteArray = files[name] ?: throw RemoteMissingException(name)

        override suspend fun write(name: String, bytes: ByteArray) {
            onWrite(name)
            files[name] = bytes.copyOf()
        }

        override suspend fun upload(name: String, source: File) = write(name, source.readBytes())

        override suspend fun download(name: String, target: File) = target.writeBytes(read(name))

        override suspend fun delete(name: String) {
            files.remove(name)
        }
    }

    /** One device: a library of its own and a clock of its own. */
    private inner class Device(name: String, var now: Long, id: String = Ids.next()) {
        val db = BanshoDatabase.inMemory(context)
        val blobs = BlobStore(folder("blobs"))
        val stamps = Stamps(db) { now }
        val library = LibraryRepository(db, stamps, blobs, shared = { true })
        val documents = DocumentRepository(db, stamps)
        val settings = SyncedSettings(db, stamps)
        val engine = SyncEngine(db, stamps, blobs, DeviceInfo(name, "test", "1.0", 1), { folder("fetch") }) { now }
        var state = CloudState(id)

        suspend fun sync(files: Boolean = true): SyncOutcome {
            val outcome = engine.sync(store, state, files)
            state = outcome.state
            return outcome
        }

        /** Everything that syncs, as text, with what only this device keeps left out. */
        suspend fun library(): String {
            val self = state.device
            val sync = db.sync()
            val changes = FolderFormat.Changes(
                author = "",
                folders = sync.allFolders().map { it.toRecord().copy(origin = it.origin.ifEmpty { self }) },
                notebooks = sync.allNotebooks().map { it.toRecord().copy(contentAt = 0L, origin = it.origin.ifEmpty { self }) },
                pages = sync.pagesAfter("", Int.MAX_VALUE).map { it.toRecord().copy(origin = it.origin.ifEmpty { self }) },
                elements = sync.elementsAfter("", Int.MAX_VALUE).mapNotNull { row ->
                    row.toRecord()?.copy(origin = row.origin.ifEmpty { self })
                },
                settings = sync.allSettings().map {
                    app.bansho.model.folder.SettingRecord(it.name, if (it.deleted) null else it.value, it.stamp, it.origin.ifEmpty { self })
                },
            )
            return FolderFormat.encodeChanges(changes).toString(Charsets.UTF_8)
        }

        suspend fun elements(pageId: String): List<Element> = documents.elements(pageId)
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        store = MemoryStore()
    }

    @After
    fun tearDown() {
        devices.forEach { it.db.close() }
        scratch.forEach { it.deleteRecursively() }
    }

    private fun device(name: String, now: Long = START, id: String = Ids.next()) = Device(name, now, id).also { devices += it }

    private fun folder(name: String) = File(context.cacheDir, "$name-${System.nanoTime()}").also {
        it.mkdirs()
        scratch += it
    }

    private fun stroke(pageId: String, z: Long, id: String = Ids.next()) = StrokeElement(
        id = id,
        pageId = pageId,
        z = z,
        brush = BrushSpec(BrushKind.PEN, 0xFF1B1C20.toInt(), 1.4f),
        points = StrokePoints(floatArrayOf(10f, 20f), floatArrayOf(10f, 12f), intArrayOf(0, 8)),
    )

    private fun text(pageId: String, words: String, z: Long = 50L, id: String = Ids.next()) =
        TextElement(id, pageId, z, words, 160f, 20f, 16f, 0xFF1B1C20.toInt())

    private fun Element.moved(dx: Float, dy: Float): Element {
        val transform = Affine(1f, 0f, 0f, 1f, dx, dy)
        return when (this) {
            is TextElement -> copy(transform = transform)
            is StrokeElement -> copy(transform = transform)
            else -> this
        }
    }

    /** Syncs every device in turn, twice, so each has seen everything every other one sent. */
    private suspend fun settle() {
        repeat(2) { for (device in devices) device.sync() }
    }

    private suspend fun assertSameEverywhere() {
        val first = devices.first().library()
        for (device in devices.drop(1)) assertThat(device.library()).isEqualTo(first)
    }

    @Test
    fun aSecondDeviceReceivesTheWholeLibrary() = runTest {
        val tablet = device("Tablet")
        val phone = device("Phone")
        val folderRow = tablet.library.createFolder("Semester 2", null)
        val notebook = tablet.library.createNotebook("Biology", folderRow.id, Paper.DEFAULT, PageSize.A4, cover = 2)
        val page = tablet.documents.pages(notebook.id).single()
        tablet.documents.applyEdit(notebook.id, emptyList(), listOf(stroke(page.id, 1L), text(page.id, "Cells")))

        val sent = tablet.sync()
        val received = phone.sync()

        assertThat(sent.sent).isEqualTo(5)
        assertThat(received.received).isEqualTo(5)
        assertThat(received.incoming.notebooks).contains(notebook.id)
        assertThat(phone.documents.notebook(notebook.id)?.title).isEqualTo("Biology")
        assertThat(phone.elements(page.id).mapNotNull { (it as? TextElement)?.text }).containsExactly("Cells")
        assertSameEverywhere()
        // Nothing changed since: a second sync sends nothing.
        assertThat(tablet.sync().sent).isEqualTo(0)
    }

    @Test
    fun editsMadeOfflineOnTwoDevicesConverge() = runTest {
        val tablet = device("Tablet")
        val phone = device("Phone")
        val notebook = tablet.library.createNotebook("Biology", null, Paper.DEFAULT, PageSize.A4, cover = 1)
        val page = tablet.documents.pages(notebook.id).single()
        val shared = stroke(page.id, 1L)
        val other = stroke(page.id, 2L)
        tablet.documents.applyEdit(notebook.id, emptyList(), listOf(shared, other))
        tablet.sync()
        phone.sync()

        // Both go offline. The tablet renames, writes, and erases one stroke; the phone, a
        // little later by its clock, renames too, moves the stroke the tablet erased, and
        // adds a page.
        tablet.now += 1_000
        tablet.library.renameNotebook(notebook.id, "Biology 101")
        tablet.documents.applyEdit(notebook.id, listOf(shared.id), listOf(text(page.id, "Tablet")))
        phone.now += 2_000
        phone.library.renameNotebook(notebook.id, "Cell biology")
        phone.documents.applyEdit(
            notebook.id,
            emptyList(),
            listOf(phone.elements(page.id).first { it.id == shared.id }.moved(30f, 40f)),
        )
        val extra = phone.documents.pages(notebook.id).single().copy(id = Ids.next(), orderKey = "b")
        phone.documents.savePage(extra)
        // And the tablet erases the other stroke last of all.
        tablet.now += 5_000
        tablet.documents.applyEdit(notebook.id, listOf(other.id), emptyList())

        tablet.sync()
        phone.sync()
        tablet.sync()

        assertSameEverywhere()
        // The newer of each pair of changes won, on both.
        for (device in devices) {
            assertThat(device.documents.notebook(notebook.id)?.title).isEqualTo("Cell biology")
            val ids = device.elements(page.id).map { it.id }
            assertThat(ids).contains(shared.id)
            assertThat(ids).doesNotContain(other.id)
            assertThat(device.documents.pages(notebook.id).map { it.id }).contains(extra.id)
        }
    }

    @Test
    fun changesMadeInTheSameMillisecondSettleTheSameWayEverywhere() = runTest {
        val a = device("A", id = "01890000-0000-7000-8000-00000000000a")
        val b = device("B", id = "01890000-0000-7000-8000-00000000000b")
        val notebook = a.library.createNotebook("Shared", null, Paper.DEFAULT, PageSize.A4, cover = 1)
        a.sync()
        b.sync()

        // Both clocks read the same and have seen the same stamps: they mint the same stamp.
        val at = START + 10_000
        a.now = at
        b.now = at
        a.library.renameNotebook(notebook.id, "From A")
        b.library.renameNotebook(notebook.id, "From B")
        val aStamp = a.db.notebooks().find(notebook.id)!!.stamp
        val bStamp = b.db.notebooks().find(notebook.id)!!.stamp
        assertThat(aStamp).isEqualTo(bStamp)

        a.sync()
        b.sync()
        a.sync()

        assertSameEverywhere()
        // The larger device id wins the tie.
        assertThat(a.documents.notebook(notebook.id)?.title).isEqualTo("From B")
    }

    @Test
    fun aDeletionThatArrivesFirstStillWins() = runTest {
        // Logs are read in the order of their devices' ids: "c..." is read before "d...".
        val writer = device("Writer", id = "01890000-0000-7000-8000-0000000000d0")
        val eraser = device("Eraser", id = "01890000-0000-7000-8000-0000000000c0")
        val reader = device("Reader", id = "01890000-0000-7000-8000-0000000000e0")
        val notebook = writer.library.createNotebook("Notes", null, Paper.DEFAULT, PageSize.A4, cover = 1)
        val page = writer.documents.pages(notebook.id).single()
        val line = stroke(page.id, 1L)
        writer.documents.applyEdit(notebook.id, emptyList(), listOf(line))
        writer.sync()
        eraser.sync()
        eraser.now += 1_000
        eraser.documents.applyEdit(notebook.id, listOf(line.id), emptyList())
        eraser.sync()

        // The reader brings in the eraser's log first: the deletion of a stroke it has never
        // seen. The stroke itself, older, arrives after and must stay deleted.
        reader.sync()

        assertThat(reader.elements(page.id)).isEmpty()
        settle()
        assertSameEverywhere()
    }

    @Test
    fun aChangeMadeWhileSendingGoesWithTheNextSync() = runTest {
        val tablet = device("Tablet")
        val phone = device("Phone")
        val notebook = tablet.library.createNotebook("Biology", null, Paper.DEFAULT, PageSize.A4, cover = 1)
        tablet.sync()
        phone.sync()

        tablet.now += 1_000
        tablet.library.renameNotebook(notebook.id, "First")
        var renamed = false
        store.onWrite = { name ->
            // The person renames again while the first name is on its way.
            if (!renamed && SyncLayout.parseLog(name) != null) {
                renamed = true
                kotlinx.coroutines.runBlocking {
                    tablet.now += 1_000
                    tablet.library.renameNotebook(notebook.id, "Second")
                }
            }
        }
        tablet.sync()
        store.onWrite = {}
        assertThat(tablet.db.sync().dirtyCount()).isEqualTo(1)

        settle()
        assertThat(phone.documents.notebook(notebook.id)?.title).isEqualTo("Second")
        assertSameEverywhere()
    }

    @Test
    fun picturesTravelWithTheirNotebookAndWaitForWifiWhenAsked() = runTest {
        val tablet = device("Tablet")
        val phone = device("Phone")
        val notebook = tablet.library.createNotebook("Biology", null, Paper.DEFAULT, PageSize.A4, cover = 1)
        val page = tablet.documents.pages(notebook.id).single()
        val bytes = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 1, 2, 3)
        val picture = tablet.blobs.put(ByteArrayInputStream(bytes))
        tablet.db.blobs().upsert(BlobRow(picture.hash, picture.size, "image/png", START))
        tablet.documents.applyEdit(notebook.id, emptyList(), listOf(ImageElement(Ids.next(), page.id, 9L, picture.hash, 40f, 30f)))

        // On a metered connection the picture waits; the notebook does not.
        assertThat(tablet.sync(files = false).waitingFiles).isEqualTo(1)
        assertThat(store.files.keys).doesNotContain(SyncLayout.blobPath(picture.hash))
        assertThat(phone.sync().received).isGreaterThan(0)
        assertThat(phone.blobs.exists(picture.hash)).isFalse()

        tablet.sync()
        phone.sync()

        assertThat(phone.blobs.file(picture.hash).readBytes()).isEqualTo(bytes)
        assertThat(phone.db.blobs().find(picture.hash)?.mime).isEqualTo("image/png")
    }

    @Test
    fun aFileThatIsNotWhatItsNameSaysIsNotKept() = runTest {
        val tablet = device("Tablet")
        val phone = device("Phone")
        val notebook = tablet.library.createNotebook("Biology", null, Paper.DEFAULT, PageSize.A4, cover = 1)
        val page = tablet.documents.pages(notebook.id).single()
        val picture = tablet.blobs.put(ByteArrayInputStream(byteArrayOf(1, 2, 3)))
        tablet.documents.applyEdit(notebook.id, emptyList(), listOf(ImageElement(Ids.next(), page.id, 9L, picture.hash, 40f, 30f)))
        tablet.sync()
        store.files[SyncLayout.blobPath(picture.hash)] = byteArrayOf(9, 9, 9)

        phone.sync()

        assertThat(phone.blobs.exists(picture.hash)).isFalse()
    }

    @Test
    fun settingsSyncAndTheNewestWins() = runTest {
        val tablet = device("Tablet")
        val phone = device("Phone")
        // Chosen before sync existed: they travel, but lose to any change made since.
        tablet.settings.seed(mapOf("tools.pen" to "old", "library.sort" to "name"))
        phone.now += 1_000
        phone.settings.record(mapOf("tools.pen" to "phone pen"))
        tablet.now += 2_000
        tablet.settings.record(mapOf("notebooks.locked.x" to "true"))

        tablet.sync()
        val incoming = phone.sync().incoming
        tablet.sync()

        assertThat(incoming.settings).containsExactly("library.sort", "notebooks.locked.x")
        for (device in devices) {
            assertThat(device.settings.values(listOf("tools.pen", "library.sort", "notebooks.locked.x")))
                .containsExactly("tools.pen", "phone pen", "library.sort", "name", "notebooks.locked.x", "true")
        }
        // Unlocking removes the setting everywhere.
        phone.now += 5_000
        phone.settings.record(mapOf("notebooks.locked.x" to null))
        settle()
        assertThat(tablet.settings.values(listOf("notebooks.locked.x"))).containsExactly("notebooks.locked.x", null)
        assertSameEverywhere()
    }

    @Test
    fun aNewDeviceJoinsFromASnapshotOnceOldLogsAreGone() = runTest {
        val tablet = device("Tablet")
        val notebook = tablet.library.createNotebook("Diary", null, Paper.DEFAULT, PageSize.A4, cover = 1)
        val page = tablet.documents.pages(notebook.id).single()
        // More than enough sets of changes for a snapshot.
        repeat(SyncEngine.SNAPSHOT_AFTER_OWN + 2) { day ->
            tablet.now += 60_000
            tablet.documents.applyEdit(notebook.id, emptyList(), listOf(text(page.id, "Day $day")))
            tablet.sync()
        }
        val snapshot = store.files.keys.filter { it.endsWith(SyncLayout.MANIFEST) }
        assertThat(snapshot).hasSize(1)

        // A day later, the tablet removes the sets of changes the snapshot holds.
        tablet.now += 2 * 24 * 60 * 60 * 1000L
        tablet.documents.applyEdit(notebook.id, emptyList(), listOf(text(page.id, "Later")))
        tablet.sync()
        val logs = store.files.keys.mapNotNull { SyncLayout.parseLog(it) }
        assertThat(logs.minOf { it.sequence }).isGreaterThan(1L)

        val laptop = device("Laptop", now = tablet.now)
        laptop.sync()

        assertThat(laptop.elements(page.id)).hasSize(SyncEngine.SNAPSHOT_AFTER_OWN + 3)
        assertSameEverywhere()
    }

    @Test
    fun aDeviceAwayWhileLogsWereTidiedCatchesUpFromTheSnapshot() = runTest {
        val tablet = device("Tablet")
        val phone = device("Phone")
        val notebook = tablet.library.createNotebook("Diary", null, Paper.DEFAULT, PageSize.A4, cover = 1)
        val page = tablet.documents.pages(notebook.id).single()
        tablet.sync()
        phone.sync()
        repeat(SyncEngine.SNAPSHOT_AFTER_OWN + 2) { day ->
            tablet.now += 60_000
            tablet.documents.applyEdit(notebook.id, emptyList(), listOf(text(page.id, "Day $day")))
            tablet.sync()
        }
        tablet.now += 2 * 24 * 60 * 60 * 1000L
        tablet.sync()
        // The sets the phone has not read yet are gone, but for the few written after the snapshot.
        val left = store.files.keys.mapNotNull { SyncLayout.parseLog(it) }.map { it.sequence }
        assertThat(left.min()).isGreaterThan(SyncEngine.SNAPSHOT_AFTER_OWN.toLong())

        phone.now = tablet.now
        phone.sync()

        assertThat(phone.elements(page.id)).hasSize(SyncEngine.SNAPSHOT_AFTER_OWN + 2)
        assertSameEverywhere()
    }

    @Test
    fun aStoreFromANewerBanshoIsLeftAlone() = runTest {
        val tablet = device("Tablet")
        store.files[SyncLayout.STORE] = """{ "format": "bansho", "kind": "store", "version": 2 }""".toByteArray()

        assertThrows(UnsupportedStoreException::class.java) { kotlinx.coroutines.runBlocking { tablet.sync() } }
        assertThat(store.files.keys).containsExactly(SyncLayout.STORE)
    }

    @Test
    fun aSyncedDeletionSurvivesHousekeeping() = runTest {
        val tablet = device("Tablet")
        val phone = device("Phone")
        val notebook = tablet.library.createNotebook("Notes", null, Paper.DEFAULT, PageSize.A4, cover = 1)
        val page = tablet.documents.pages(notebook.id).single()
        val line = stroke(page.id, 1L)
        tablet.documents.applyEdit(notebook.id, emptyList(), listOf(line))
        tablet.sync()
        phone.sync()

        // Edited, which writes a fresh row, then erased, then housekeeping, before the next sync.
        tablet.now += 1_000
        tablet.documents.applyEdit(notebook.id, emptyList(), listOf(line.moved(5f, 5f)))
        tablet.documents.applyEdit(notebook.id, listOf(line.id), emptyList())
        val row = tablet.db.linked().elements(listOf(line.id)).single()
        assertThat(row.synced).isTrue()
        assertThat(row.origin).isEmpty()
        LibraryRepository(tablet.db, tablet.stamps, tablet.blobs).purge()
        tablet.sync()
        phone.sync()

        assertThat(phone.elements(page.id)).isEmpty()
    }

    @Test
    fun aNotebookDeletedForGoodTakesItsInkWithItEverywhere() = runTest {
        val tablet = device("Tablet")
        val phone = device("Phone")
        val notebook = tablet.library.createNotebook("Old", null, Paper.DEFAULT, PageSize.A4, cover = 1)
        val page = tablet.documents.pages(notebook.id).single()
        tablet.documents.applyEdit(notebook.id, emptyList(), listOf(stroke(page.id, 1L), text(page.id, "x")))
        tablet.sync()
        phone.sync()

        tablet.now += 1_000
        tablet.library.deleteNotebookForever(notebook.id)
        tablet.sync()
        phone.sync()

        assertThat(phone.documents.notebook(notebook.id)).isNull()
        assertThat(phone.db.elements().count(page.id)).isEqualTo(0)
        assertSameEverywhere()
    }

    @Test
    fun manyDevicesDoingRandomThingsAlwaysConverge() = runTest {
        val random = Random(20261210)
        repeat(3) { index -> device("Device $index", now = START + random.nextLong(0, 5_000)) }
        val first = devices.first()
        val notebook = first.library.createNotebook("Shared", null, Paper.DEFAULT, PageSize.A4, cover = 1)
        first.sync()
        for (device in devices) device.sync()

        repeat(300) {
            val device = devices[random.nextInt(devices.size)]
            // Clocks drift apart and sometimes read the same.
            device.now += if (random.nextInt(5) == 0) 0L else random.nextLong(1, 3_000)
            val pages = device.documents.pages(notebook.id)
            val page = pages[random.nextInt(pages.size)]
            val elements = device.elements(page.id)
            when (random.nextInt(9)) {
                0 -> device.library.renameNotebook(notebook.id, "Name ${random.nextInt(100)}")
                1 -> device.documents.savePage(page.copy(id = Ids.next(), orderKey = "a${random.nextInt(1000)}"))
                2 -> if (pages.size > 1) device.documents.deletePage(page)
                3, 4 -> device.documents.applyEdit(notebook.id, emptyList(), listOf(text(page.id, "w${random.nextInt(1000)}", random.nextLong(100))))
                5 -> if (elements.isNotEmpty()) {
                    val target = elements[random.nextInt(elements.size)]
                    device.documents.applyEdit(notebook.id, emptyList(), listOf(target.moved(random.nextFloat() * 50, 0f)))
                }
                6 -> if (elements.isNotEmpty()) {
                    device.documents.applyEdit(notebook.id, listOf(elements[random.nextInt(elements.size)].id), emptyList())
                }
                7 -> device.settings.record(mapOf("tools.pen" to "pen ${random.nextInt(10)}"))
                8 -> device.sync()
            }
            if (random.nextInt(4) == 0) devices[random.nextInt(devices.size)].sync()
        }
        settle()

        assertSameEverywhere()
    }

    private companion object {
        val START = HlcClock.millisOf(HlcClock.pack(1_765_000_000_000L, 0))
    }
}
