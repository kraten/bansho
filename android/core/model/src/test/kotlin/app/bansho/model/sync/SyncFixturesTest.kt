package app.bansho.model.sync

import app.bansho.model.Affine
import app.bansho.model.BrushKind
import app.bansho.model.BrushSpec
import app.bansho.model.Element
import app.bansho.model.Erasure
import app.bansho.model.FillStyle
import app.bansho.model.HlcClock
import app.bansho.model.ImageElement
import app.bansho.model.InputTool
import app.bansho.model.LineHead
import app.bansho.model.LineType
import app.bansho.model.Page
import app.bansho.model.PageSize
import app.bansho.model.Paper
import app.bansho.model.PaperTemplate
import app.bansho.model.PaperTone
import app.bansho.model.PdfRef
import app.bansho.model.StickerElement
import app.bansho.model.StrokeElement
import app.bansho.model.StrokePoints
import app.bansho.model.StrokeStyle
import app.bansho.model.TableElement
import app.bansho.model.TextAlign
import app.bansho.model.TextElement
import app.bansho.model.TextLook
import app.bansho.model.VectorElement
import app.bansho.model.VectorKind
import app.bansho.model.VectorStyle
import app.bansho.model.WebElement
import app.bansho.model.WebKind
import app.bansho.model.folder.ElementRecord
import app.bansho.model.folder.FolderFormat
import app.bansho.model.folder.FolderRecord
import app.bansho.model.folder.NotebookRecord
import app.bansho.model.folder.PageRecord
import app.bansho.model.folder.SettingRecord
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import java.security.MessageDigest
import kotlin.math.roundToInt
import org.junit.Test

/**
 * A web device and an Android device share one sync store, so each must read
 * what the other writes. The files in `docs/spec/fixtures/sync`:
 *
 * - `android-snapshot/` is a small store written by this code: a folder, a notebook
 *   with two pages, an element of every kind, a deletion, settings, a
 *   snapshot and a stored picture. The web's `syncInterop.test.ts` reads it.
 *   This test writes it when it is missing and checks it is still exactly
 *   what this code writes otherwise; delete the directory to write it afresh.
 * - `web/` is written by the web's code (`syncInterop.test.ts`); this test
 *   reads it back to every value the web put in it.
 */
class SyncFixturesTest {

    @Test
    fun `the store Android writes is the one in the shared fixtures`() {
        val dir = fixtureDir("android-snapshot")
        val files = androidStore()
        if (!dir.isDirectory) {
            for ((name, bytes) in files) File(dir, name).apply { parentFile.mkdirs() }.writeBytes(bytes)
        }
        val kept = dir.walkTopDown().filter { it.isFile }.map { it.relativeTo(dir).path.replace(File.separatorChar, '/') }.toSortedSet()
        assertThat(kept).containsExactlyElementsIn(files.keys)
        for ((name, bytes) in files) {
            val onDisk = File(dir, name).readBytes()
            val (expected, actual) = if (name.endsWith(".gz")) SyncFormat.gunzip(bytes) to SyncFormat.gunzip(onDisk) else bytes to onDisk
            assertWithMessage(name).that(actual.toString(Charsets.UTF_8)).isEqualTo(expected.toString(Charsets.UTF_8))
        }
    }

    @Test
    fun `Android reads the store the web writes`() {
        val dir = fixtureDir("web")
        assertWithMessage("run the web's tests first: they write ${dir.path}").that(dir.isDirectory).isTrue()
        SyncFormat.checkStore(File(dir, SyncLayout.STORE).readBytes())

        val note = SyncFormat.decodeDevice(File(dir, SyncLayout.devicePath(WEB)).readBytes())
        assertThat(note.platform).isEqualTo("web")
        assertThat(note.wrote).isEqualTo(1L)
        assertThat(note.read).containsExactly(ANDROID, 2L)

        val changes = SyncFormat.decodeChanges(File(dir, SyncLayout.logPath(WEB, 1)).readBytes())
        assertThat(changes.device).isEqualTo(WEB)
        assertThat(changes.author).isEqualTo("Firefox on Linux")
        assertThat(changes.folders.single()).isEqualTo(FolderRecord(WEB_FOLDER, "From the web", null, -1, 1_765_000_100_000L, webStamp(1), origin = WEB))
        assertThat(changes.notebooks.single()).isEqualTo(
            NotebookRecord(
                id = WEB_NOTEBOOK,
                title = "Web notes",
                folderId = WEB_FOLDER,
                cover = 4,
                paper = Paper(PaperTemplate.DOTS, PaperTone.MIST),
                pageSize = PageSize(612f, 792f),
                favorite = false,
                createdAt = 1_765_000_100_000L,
                contentAt = 1_765_000_100_500L,
                trashedAt = null,
                stamp = webStamp(2),
                origin = WEB,
            ),
        )
        assertThat(changes.pages.single()).isEqualTo(
            PageRecord(Page(WEB_PAGE, WEB_NOTEBOOK, "a", PageSize(612f, 792f), Paper(PaperTemplate.DOTS, PaperTone.MIST), null), webStamp(3), origin = WEB),
        )

        val elements = changes.elements.associateBy { it.id }
        assertThat(elements.keys).containsExactly(id("e1", 0xb), id("e2", 0xb), id("e3", 0xb), id("e4", 0xb), id("e5", 0xb), id("e6", 0xb), id("e7", 0xb), id("e8", 0xb), id("e9", 0xb))
        for (record in elements.values) {
            assertThat(record.pageId).isEqualTo(WEB_PAGE)
            assertThat(record.origin).isEqualTo(WEB)
        }
        val stroke = elements.getValue(id("e1", 0xb)).element as StrokeElement
        assertThat(stroke.brush).isEqualTo(BrushSpec(BrushKind.BALLPOINT, 0xFF27479B.toInt(), 1.0f))
        assertThat(stroke.points.x.toList()).containsExactly(10f, 20f, 30f).inOrder()
        // Pressure is kept in 1/1023 steps.
        assertThat(stroke.points.pressure!!.map { (it * 1023).roundToInt() }).containsExactly(205, 614, 921).inOrder()
        assertThat(stroke.points.tool).isEqualTo(InputTool.TOUCH)
        val words = elements.getValue(id("e2", 0xb)).element as TextElement
        assertThat(words.text).isEqualTo("Hello from the web")
        assertThat(words.transform).isEqualTo(Affine(1f, 0f, 0f, 1f, 40f, 60f))
        assertThat(words.look).isEqualTo(TextLook(italic = true, align = TextAlign.END))
        assertThat(words.link).isEqualTo("https://example.org/web")
        val box = elements.getValue(id("e3", 0xb)).element as VectorElement
        assertThat(box.kind).isEqualTo(VectorKind.ELLIPSE)
        assertThat(box.width).isEqualTo(90f)
        assertThat(box.style.fillStyle).isEqualTo(FillStyle.CROSS_HATCH)
        assertThat(box.style.strokeStyle).isEqualTo(StrokeStyle.DOTTED)
        val line = elements.getValue(id("e4", 0xb)).element as VectorElement
        assertThat(line.points.toList()).containsExactly(0f, 0f, 40f, 40f, 80f, 0f).inOrder()
        assertThat(line.lineType).isEqualTo(LineType.ELBOW)
        assertThat(line.startHead).isEqualTo(LineHead.DOT)
        assertThat(line.endHead).isEqualTo(LineHead.TRIANGLE)
        val picture = elements.getValue(id("e5", 0xb)).element as ImageElement
        assertThat(picture.blob).isEqualTo(sha256(WEB_PICTURE))
        assertThat(File(dir, SyncLayout.blobPath(picture.blob)).readBytes()).isEqualTo(WEB_PICTURE)
        val sticker = elements.getValue(id("e6", 0xb)).element as StickerElement
        assertThat(sticker.sticker).isEqualTo("basics/heart")
        val web = elements.getValue(id("e7", 0xb)).element as WebElement
        assertThat(web.kind).isEqualTo(WebKind.LINK)
        assertThat(web.url).isEqualTo("https://example.org/")
        val table = elements.getValue(id("e8", 0xb)).element as TableElement
        assertThat(table.cells).containsExactly("Day", "Mood", "Mon", "Calm").inOrder()
        assertThat(elements.getValue(id("e9", 0xb)).element).isNull()

        assertThat(changes.settings.associate { it.key to it.value }).containsExactly(
            "tools.pen", "ff1c2120,ff27479b,ffc2382e,ff1f7a54,ffe2742b,fff2c94c,ff6e52df,ffcf4a8f,ff929292,ffffffff|1|0.6,1.0,1.4,2.0,2.8,4.0|3",
            "notebooks.pageFlow", "horizontal",
            "library.newLandscape", "true",
            "tools.fingers", null,
        )
    }

    // ---- The store Android writes ------------------------------------------------------------

    private fun androidStore(): Map<String, ByteArray> {
        val first = FolderFormat.Changes(
            author = "Galaxy Tab S10 FE",
            device = ANDROID,
            folders = listOf(FolderRecord(FOLDER, "Semester 2", null, 3, 1_765_000_000_000L, stamp(1), origin = ANDROID)),
            notebooks = listOf(notebook("Biology", stamp(2))),
            pages = listOf(
                PageRecord(Page(PAGE_ONE, NOTEBOOK, "a", PageSize.A4, Paper(PaperTemplate.GRID, PaperTone.IVORY), null), stamp(3), origin = ANDROID),
                PageRecord(
                    Page(PAGE_TWO, NOTEBOOK, "b", PageSize.LETTER, Paper(PaperTemplate.DOTS, PaperTone.WHITE), PdfRef("c".repeat(64), 0)),
                    stamp(4),
                    origin = ANDROID,
                ),
            ),
            elements = elements(),
            settings = listOf(
                SettingRecord("tools.pen", PEN_PRESET, stamp(20), ANDROID),
                SettingRecord("library.sort", "name", stamp(21), ANDROID),
                SettingRecord("notebooks.locked.$NOTEBOOK", "true", stamp(22), ANDROID),
                SettingRecord("tools.fingers", null, stamp(23), ANDROID),
            ),
        )
        val second = FolderFormat.Changes(author = "Galaxy Tab S10 FE", device = ANDROID, notebooks = listOf(notebook("Cell biology", stamp(30))))
        val snapshot = SyncLayout.snapshotName(stamp(25), ANDROID)
        val manifest = SyncFormat.Manifest(ANDROID, stamp(25), 1, mapOf(ANDROID to 1L), listOf(SyncLayout.partName(0)))
        return sortedMapOf(
            SyncLayout.STORE to SyncFormat.encodeStore(),
            SyncLayout.devicePath(ANDROID) to SyncFormat.encodeDevice(
                SyncFormat.DeviceNote(ANDROID, "Galaxy Tab S10 FE", "android", "0.1.0", 1_765_000_009_000L, 2L, emptyMap()),
            ),
            SyncLayout.logPath(ANDROID, 1) to SyncFormat.encodeChanges(first),
            SyncLayout.logPath(ANDROID, 2) to SyncFormat.encodeChanges(second),
            SyncLayout.partPath(snapshot, SyncLayout.partName(0)) to SyncFormat.encodeChanges(first),
            SyncLayout.manifestPath(snapshot) to SyncFormat.encodeManifest(manifest),
            SyncLayout.blobPath(sha256(PICTURE)) to PICTURE,
        )
    }

    private fun notebook(title: String, stamp: Long) = NotebookRecord(
        id = NOTEBOOK,
        title = title,
        folderId = FOLDER,
        cover = 2,
        paper = Paper(PaperTemplate.GRID, PaperTone.IVORY),
        pageSize = PageSize.A4,
        favorite = true,
        createdAt = 1_765_000_000_000L,
        contentAt = 1_765_000_005_000L,
        trashedAt = null,
        stamp = stamp,
        origin = ANDROID,
    )

    private fun elements(): List<ElementRecord> {
        fun record(n: Int, element: Element?) = ElementRecord(id("e$n", 0xa), PAGE_ONE, stamp(4 + n), element, ANDROID)
        val ink = 0xFF1C2120.toInt()
        return listOf(
            record(
                1,
                StrokeElement(
                    id("e1", 0xa), PAGE_ONE, 1L, BrushSpec(BrushKind.PEN, 0xFF1B1C20.toInt(), 1.4f),
                    StrokePoints(floatArrayOf(10f, 20f, 30f), floatArrayOf(10f, 12f, 11f), intArrayOf(0, 8, 16), floatArrayOf(0.2f, 0.6f, 0.4f), tool = InputTool.STYLUS),
                ),
            ),
            record(
                2,
                TextElement(
                    id("e2", 0xa), PAGE_ONE, 2L, "Cells", 160f, 24f, 16f, 0xFF27479B.toInt(),
                    transform = Affine(1f, 0f, 0f, 1f, 40f, 60f),
                    link = "https://example.org/cells",
                    font = "lato",
                    look = TextLook(bold = true, underline = true, align = TextAlign.CENTER),
                    autoWidth = true,
                ),
            ),
            record(3, ImageElement(id("e3", 0xa), PAGE_ONE, 3L, sha256(PICTURE), 40f, 30f, erased = listOf(Erasure(floatArrayOf(5f, 5f, 10f, 10f), 2f)))),
            record(
                4,
                VectorElement(
                    id("e4", 0xa), PAGE_ONE, 4L, VectorKind.RECTANGLE,
                    VectorStyle(ink, 0xFFFFC9C9.toInt(), FillStyle.HACHURE, 2f, StrokeStyle.DASHED, 1, roundEdges = true, opacity = 90),
                    seed = 7, width = 120f, height = 80f,
                ),
            ),
            record(
                5,
                VectorElement(
                    id("e5", 0xa), PAGE_ONE, 5L, VectorKind.LINE, VectorStyle(ink), seed = 3,
                    points = floatArrayOf(0f, 0f, 50f, 20f), lineType = LineType.CURVED, endHead = LineHead.ARROW,
                ),
            ),
            record(6, StickerElement(id("e6", 0xa), PAGE_ONE, 6L, "basics/star", 64f, 64f, tint = 0xFFC2382E.toInt())),
            record(
                7,
                WebElement(id("e7", 0xa), PAGE_ONE, 7L, WebKind.CARD, "https://example.org/", "Example", "A page", "example.org", null, 240f, 120f),
            ),
            record(
                8,
                TableElement(id("e8", 0xa), PAGE_ONE, 8L, 2, 2, floatArrayOf(110f, 110f), floatArrayOf(28f, 28f), listOf("A", "B", "C", "D"), 14f, true, ink),
            ),
            record(9, null),
        )
    }

    private companion object {
        const val ANDROID = "01890000-0000-7000-8000-0000000000a1"
        const val WEB = "01890000-0000-7000-8000-0000000000b2"
        const val FOLDER = "01890000-0000-7000-8000-000000000f01"
        const val NOTEBOOK = "01890000-0000-7000-8000-000000000b01"
        const val PAGE_ONE = "01890000-0000-7000-8000-000000000c01"
        const val PAGE_TWO = "01890000-0000-7000-8000-000000000c02"
        const val WEB_FOLDER = "01890000-0000-7000-8000-000000000f02"
        const val WEB_NOTEBOOK = "01890000-0000-7000-8000-000000000b02"
        const val WEB_PAGE = "01890000-0000-7000-8000-000000000c03"
        const val PEN_PRESET = "ffc2382e,ffe2742b,fff2c94c,ff1f7a54,ff27479b,ff6e52df,ffcf4a8f,ff929292,ff1c2120,ffffffff|8|0.6,1.0,1.4,2.0,2.8,4.0|2"

        /** A picture's bytes: a PNG's signature and a little more, enough to be told apart. */
        val PICTURE = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 1, 2, 3, 4)
        val WEB_PICTURE = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0xe0.toByte(), 5, 6, 7, 8)

        fun stamp(n: Int): Long = HlcClock.pack(1_765_000_000_000L + n, 0)

        fun webStamp(n: Int): Long = HlcClock.pack(1_765_000_100_000L, n)

        /** An element id: `e<n>` in the last part, `0xa` for Android's, `0xb` for the web's. */
        fun id(name: String, side: Int): String = "01890000-0000-7000-8000-0000000${side.toString(16)}00${name.removePrefix("e").padStart(2, '0')}"

        fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        fun fixtureDir(name: String): File {
            var dir: File? = File(System.getProperty("user.dir")).absoluteFile
            while (dir != null) {
                val fixtures = File(dir, "docs/spec/fixtures")
                if (fixtures.isDirectory) return File(fixtures, "sync/$name")
                dir = dir.parentFile
            }
            error("docs/spec/fixtures was not found above ${System.getProperty("user.dir")}")
        }
    }
}
