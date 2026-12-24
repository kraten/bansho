package app.bansho.handwriting

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.bansho.handwriting.WriteToType.Download
import app.bansho.handwriting.WriteToType.State
import app.bansho.ink.Scribble
import app.bansho.settings.SettingsStore
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WriteToTypeTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val settings = SettingsStore(context)
    private val scope = CoroutineScope(Job() + Dispatchers.Default)

    @Volatile
    private var landed = 5_000_000L
    private var opened = 0

    /** Stands in for ML Kit's reader: the test says when it is fetched, and how that went. */
    private class Reader(private val here: Boolean) : LanguageReader {
        lateinit var done: (Boolean) -> Unit
        var closed = false

        override fun prepare(onDownloading: () -> Unit, onDone: (Boolean) -> Unit) {
            done = onDone
            if (here) onDone(true) else onDownloading()
        }

        override fun close() {
            closed = true
        }

        override fun read(strokes: List<Scribble>, before: String, width: Float, height: Float, onRead: (String?) -> Unit) = onRead(null)
    }

    private fun writeToType(open: (Context, Locale) -> LanguageReader?) = WriteToType(context, settings, scope, { landed }) { on, language ->
        opened++
        open(on, language)
    }

    private suspend fun WriteToType.reaches(what: (Download) -> Boolean): Download = withTimeout(20_000) { download.first(what) }

    @After
    fun stop() {
        runBlocking { settings.saveWriteToType(false) }
        scope.cancel()
    }

    @Test
    fun aReaderThatCannotStartIsSaidNotThrown() = runBlocking<Unit> {
        val writing = writeToType { _, _ -> throw NullPointerException("ML Kit has no such part") }

        writing.turnOn()

        assertThat(writing.state.value).isEqualTo(State.FAILED)
        assertThat(writing.reader).isNull()
        // Turning it on again tries again.
        writing.turnOn()
        assertThat(opened).isEqualTo(2)
    }

    @Test
    fun theAppStillOpensWhenItWasLeftOnAndTheReaderCannotStart() = runBlocking<Unit> {
        settings.saveWriteToType(true)

        val writing = writeToType { _, _ -> throw NullPointerException("ML Kit has no such part") }

        withTimeout(5_000) { writing.state.first { it == State.FAILED } }
        assertThat(opened).isEqualTo(1)
        // Nobody asked for it just now, so nothing is said over the page.
        assertThat(writing.awaited.value).isFalse()
    }

    @Test
    fun aReaderOnItsWaySaysHowMuchHasLandedSinceItBegan() = runBlocking<Unit> {
        val reader = Reader(here = false)
        val writing = writeToType { _, _ -> reader }

        writing.turnOn()
        assertThat(writing.state.value).isEqualTo(State.DOWNLOADING)
        assertThat(writing.awaited.value).isTrue()
        // Turned on twice, it is fetched once.
        writing.turnOn()
        assertThat(opened).isEqualTo(1)

        Thread.sleep(200)
        landed += 6_000_000
        assertThat(writing.reaches { it.bytes > 0 }).isEqualTo(Download(6_000_000))
        assertThat(writing.download.value.part).isWithin(0.001f).of(0.4f)
        // A piece moved into place is counted nowhere for a moment: the bar does not go back.
        landed -= 3_000_000
        Thread.sleep(1_200)
        assertThat(writing.download.value.bytes).isEqualTo(6_000_000)

        reader.done(true)
        assertThat(writing.state.value).isEqualTo(State.READY)
        assertThat(writing.reader).isSameInstanceAs(reader)
        writing.told()
        assertThat(writing.awaited.value).isFalse()
    }

    @Test
    fun aDownloadThatStopsArrivingSaysSoAndCarriesOn() = runBlocking<Unit> {
        val writing = writeToType { _, _ -> Reader(here = false) }
        writing.turnOn()

        assertThat(writing.reaches { it.stalled }.bytes).isEqualTo(0)
        landed += 1_000_000
        assertThat(writing.reaches { !it.stalled }).isEqualTo(Download(1_000_000))
    }

    @Test
    fun aReaderAlreadyHereIsReadyAtOnceAndOneTurnedOffStaysOff() = runBlocking<Unit> {
        val here = writeToType { _, _ -> Reader(here = true) }
        here.turnOn()
        assertThat(here.state.value).isEqualTo(State.READY)

        val reader = Reader(here = false)
        val writing = writeToType { _, _ -> reader }
        writing.turnOn()
        writing.turnOff()
        assertThat(reader.closed).isTrue()
        reader.done(true)
        assertThat(writing.state.value).isEqualTo(State.OFF)
        assertThat(writing.reader).isNull()
    }

    @Test
    fun theBarIsNeverFullBeforeTheReaderOpens() {
        assertThat(Download(40_000_000).part).isLessThan(1f)
        assertThat(Download(0).part).isEqualTo(0f)
    }

    @Test
    fun theSizeOfAFolderIsThatOfAllTheFilesInIt() = runBlocking<Unit> {
        val folder = File(context.cacheDir, "fetched")
        assertThat(folder.contentSize()).isEqualTo(0)
        File(folder, "public").mkdirs()
        File(folder, "public/piece").writeBytes(ByteArray(700))
        File(folder, "index").writeBytes(ByteArray(30))
        assertThat(folder.contentSize()).isEqualTo(730)
    }
}
