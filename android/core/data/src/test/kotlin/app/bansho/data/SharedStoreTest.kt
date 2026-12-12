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
import app.bansho.data.sync.SyncedSettings
import app.bansho.model.Affine
import app.bansho.model.BrushKind
import app.bansho.model.BrushSpec
import app.bansho.model.FillStyle
import app.bansho.model.HlcClock
import app.bansho.model.ImageElement
import app.bansho.model.LineHead
import app.bansho.model.PageSize
import app.bansho.model.Paper
import app.bansho.model.StickerElement
import app.bansho.model.StrokeElement
import app.bansho.model.StrokePoints
import app.bansho.model.TableElement
import app.bansho.model.TextElement
import app.bansho.model.VectorElement
import app.bansho.model.VectorKind
import app.bansho.model.VectorStyle
import app.bansho.model.WebElement
import app.bansho.model.WebKind
import app.bansho.model.folder.FolderFormat
import app.bansho.model.folder.SettingRecord
import app.bansho.model.sync.SyncLayout
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import java.io.File
import java.util.TreeMap
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * One store shared by an Android device and an iPhone or iPad. Android writes
 * a store with its own engine into `docs/spec/fixtures/sync/android/`; the
 * iOS tests (`ios/BanshoModel/Tests/BanshoSyncTests/SharedStoreTests.swift`)
 * read it, add their own changes and write the store as it then stands into
 * `docs/spec/fixtures/sync/ios/`, which this test reads back. Each side also
 * writes the whole library as it holds it, in the same text, so a reader can
 * check it holds exactly that.
 *
 * A fixture is written when it is missing and read when it is there: delete
 * the directory to write it afresh.
 */
@RunWith(RobolectricTestRunner::class)
class SharedStoreTest {
    private lateinit var context: Context
    private val scratch = ArrayList<File>()
    private val databases = ArrayList<BanshoDatabase>()

    /** A store kept in memory, filled from and written out to a directory of the same names. */
    private class MemoryStore(val files: TreeMap<String, ByteArray> = TreeMap()) : RemoteStore {
        override suspend fun list(): List<RemoteFile> = files.map { RemoteFile(it.key, it.value.size.toLong()) }

        override suspend fun read(name: String): ByteArray = files[name] ?: throw RemoteMissingException(name)

        override suspend fun write(name: String, bytes: ByteArray) {
            files[name] = bytes.copyOf()
        }

        override suspend fun upload(name: String, source: File) = write(name, source.readBytes())

        override suspend fun download(name: String, target: File) = target.writeBytes(read(name))

        override suspend fun delete(name: String) {
            files.remove(name)
        }

        fun writeTo(dir: File) {
            for ((name, bytes) in files) {
                val file = File(dir, name)
                file.parentFile?.mkdirs()
                file.writeBytes(bytes)
            }
        }

        companion object {
            fun readFrom(dir: File): MemoryStore {
                val store = MemoryStore()
                dir.walkTopDown().filter { it.isFile }.forEach { file ->
                    store.files[file.relativeTo(dir).invariantSeparatorsPath] = file.readBytes()
                }
                return store
            }
        }
    }

    private inner class Device(name: String, id: String, var now: Long = START) {
        val db = BanshoDatabase.inMemory(context).also { databases += it }
        val blobs = BlobStore(folder("blobs"))
        val stamps = Stamps(db) { now }
        val library = LibraryRepository(db, stamps, blobs, shared = { true })
        val documents = DocumentRepository(db, stamps)
        val settings = SyncedSettings(db, stamps)
        val engine = SyncEngine(db, stamps, blobs, DeviceInfo(name, "android", "0.1.0", 1), { folder("fetch") }) { now }
        var state = CloudState(id)

        suspend fun sync(store: RemoteStore) {
            state = engine.sync(store, state).state
        }

        /** Everything that syncs, as text: the same text SyncEngineTest compares, and the iOS tests write. */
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
                    SettingRecord(it.name, if (it.deleted) null else it.value, it.stamp, it.origin.ifEmpty { self })
                },
            )
            return FolderFormat.encodeChanges(changes).toString(Charsets.UTF_8)
        }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        databases.forEach { it.close() }
        scratch.forEach { it.deleteRecursively() }
    }

    private fun folder(name: String) = File(context.cacheDir, "$name-${System.nanoTime()}").also {
        it.mkdirs()
        scratch += it
    }

    /** The repository's root, found from wherever the tests run. */
    private fun fixtures(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "docs/spec/sync-format.md").isFile) dir = dir.parentFile
        return File(requireNotNull(dir) { "the repository root" }, "docs/spec/fixtures/sync")
    }

    @Test
    fun androidWritesAStoreEveryDeviceCanRead() = runTest {
        val out = File(fixtures(), "android")
        if (!File(out, "store").isDirectory) {
            val store = MemoryStore()
            val tablet = Device("Tablet", ANDROID)
            write(tablet)
            tablet.sync(store)
            store.writeTo(File(out, "store"))
            File(out, "library.json").writeText(tablet.library())
        }
        // A second Android device reads it whole, pictures included.
        val reader = Device("Phone", ANDROID_READER)
        reader.sync(MemoryStore.readFrom(File(out, "store")))
        assertThat(reader.library()).isEqualTo(File(out, "library.json").readText())
        assertThat(reader.blobs.file(PICTURE_HASH).readBytes()).isEqualTo(PICTURE)
    }

    @Test
    fun androidReadsTheStoreAnIpadWroteInto() = runTest {
        val written = File(fixtures(), "ios")
        if (!File(written, "store").isDirectory) return@runTest
        val reader = Device("Phone", ANDROID_READER)
        val store = MemoryStore.readFrom(File(written, "store"))
        reader.sync(store)

        assertThat(reader.library()).isEqualTo(File(written, "library.json").readText())
        // The iPad's own picture came too, and its note says who it is.
        val notes = store.files.keys.mapNotNull { SyncLayout.parseDevice(it) }
        assertThat(notes).contains(IOS)
        val ipadPictures = store.files.keys.mapNotNull { SyncLayout.parseBlob(it) } - PICTURE_HASH
        assertThat(ipadPictures).isNotEmpty()
        for (hash in ipadPictures) assertThat(reader.blobs.exists(hash)).isTrue()
    }

    /** A notebook holding one of every kind of thing, a folder, a deletion and some settings. */
    private suspend fun write(tablet: Device) {
        val folder = tablet.library.createFolder("Semester 2", null)
        val notebook = tablet.library.createNotebook("Biology", folder.id, Paper.DEFAULT, PageSize.A4, cover = 2)
        val page = tablet.documents.pages(notebook.id).single()
        val picture = tablet.blobs.put(ByteArrayInputStream(PICTURE))
        tablet.db.blobs().upsert(BlobRow(picture.hash, picture.size, "image/png", START))
        check(picture.hash == PICTURE_HASH)
        val ink = StrokeElement(
            id = "0193a000-0000-7000-8000-000000000001",
            pageId = page.id,
            z = 1L,
            brush = BrushSpec(BrushKind.PEN, 0xFF1B1C20.toInt(), 1.4f),
            points = StrokePoints(floatArrayOf(10f, 20.5f, 31.25f), floatArrayOf(10f, 12f, 15.75f), intArrayOf(0, 8, 16)),
        )
        val gone = StrokeElement(
            id = "0193a000-0000-7000-8000-000000000002",
            pageId = page.id,
            z = 2L,
            brush = BrushSpec(BrushKind.HIGHLIGHTER, 0xFFFFD54F.toInt(), 12f),
            points = StrokePoints(floatArrayOf(40f, 90f), floatArrayOf(40f, 40f), intArrayOf(0, 20)),
        )
        tablet.documents.applyEdit(
            notebook.id,
            emptyList(),
            listOf(
                ink,
                gone,
                TextElement("0193a000-0000-7000-8000-000000000003", page.id, 3L, "Cells, and what is in them", 220f, 24f, 18f, 0xFF1B1C20.toInt()),
                ImageElement("0193a000-0000-7000-8000-000000000004", page.id, 4L, PICTURE_HASH, 120f, 90f, transform = Affine(1f, 0f, 0f, 1f, 300f, 80f)),
                StickerElement("0193a000-0000-7000-8000-000000000005", page.id, 5L, "fruits/apple", 64f, 64f, Affine(0.8660254f, 0.5f, -0.5f, 0.8660254f, 400f, 300f)),
                VectorElement(
                    "0193a000-0000-7000-8000-000000000006", page.id, 6L, VectorKind.RECTANGLE,
                    VectorStyle(0xFF2F6FED.toInt(), fillColor = 0x332F6FED, fillStyle = FillStyle.HACHURE, strokeWidth = 2.5f),
                    seed = 1234, width = 180f, height = 96f, transform = Affine(1f, 0f, 0f, 1f, 60f, 420f),
                ),
                VectorElement(
                    "0193a000-0000-7000-8000-000000000007", page.id, 7L, VectorKind.LINE,
                    VectorStyle(0xFF1B1C20.toInt()), seed = 99, points = floatArrayOf(0f, 0f, 140f, 60f), endHead = LineHead.ARROW,
                    transform = Affine(1f, 0f, 0f, 1f, 260f, 440f),
                ),
                WebElement(
                    "0193a000-0000-7000-8000-000000000008", page.id, 8L, WebKind.CARD, "https://example.org/cells",
                    "What a cell is", "A page about cells.", "example.org", null, 280f, 96f, Affine(1f, 0f, 0f, 1f, 60f, 560f),
                ),
                TableElement(
                    "0193a000-0000-7000-8000-000000000009", page.id, 9L, rows = 2, columns = 2,
                    columnWidths = floatArrayOf(90f, 120f), rowHeights = floatArrayOf(28f, 28f),
                    cells = listOf("Part", "Job", "Nucleus", "Keeps the DNA"), fontSize = 14f, header = true,
                    color = 0xFF1B1C20.toInt(), transform = Affine(1f, 0f, 0f, 1f, 360f, 560f),
                ),
            ),
        )
        tablet.now += 1_000
        tablet.documents.applyEdit(notebook.id, listOf(gone.id), emptyList())
        tablet.settings.record(mapOf("tools.pen" to "1b1c20,2f6fed,e53935|1|0.6,1.4,2.8|1", "library.sort" to "name"))
    }

    private companion object {
        val START = HlcClock.millisOf(HlcClock.pack(1_765_000_000_000L, 0))
        const val ANDROID = "0193a000-0000-7000-8000-0000000000a1"
        const val ANDROID_READER = "0193a000-0000-7000-8000-0000000000a2"
        const val IOS = "0193a000-0000-7000-8000-0000000000b1"
        val PICTURE = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 1, 2, 3, 4)
        const val PICTURE_HASH = "4353a1de7e0dcc4e87350e22d5c9ee9f3e70e8ce9c31533ec991bee8870c4814"
    }
}
