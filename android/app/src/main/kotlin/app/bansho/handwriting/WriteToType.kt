package app.bansho.handwriting

import android.content.Context
import app.bansho.ink.HandwritingReader
import app.bansho.settings.SettingsStore
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Handwriting read in one language, whose reader is fetched before it can read. */
internal interface LanguageReader : HandwritingReader {
    /** Opens it, fetching it first when it is not here, which [onDownloading] tells. [onDone] says whether it can read. */
    fun prepare(onDownloading: () -> Unit, onDone: (Boolean) -> Unit)

    fun close()
}

/**
 * Writing to type: writing beside a box of words, read on this device by
 * Google's ML Kit and typed into the box. It is off until the person turns
 * it on, having been told what it fetches and what ML Kit sends, and it is
 * set on each device: it does not sync. Until then ML Kit is never started.
 */
class WriteToType internal constructor(
    private val context: Context,
    private val settings: SettingsStore,
    private val scope: CoroutineScope,
    /** How much of what ML Kit fetches is on this device, in bytes. */
    private val fetched: suspend () -> Long,
    private val open: (Context, Locale) -> LanguageReader?,
) {
    constructor(context: Context, settings: SettingsStore, scope: CoroutineScope) :
        this(context, settings, scope, { MlKitReader.fetched(context) }, { on, language -> MlKitReader.open(on, language) })

    enum class State {
        /** Not turned on: ML Kit is not running. */
        OFF,

        /**
         * Turned on, the reader for this language being looked for. The first time, ML Kit goes through its list of
         * 725 languages before it says whether the reader is here: seven seconds on the owner's tablet.
         */
        PREPARING,

        /** Turned on, the reader on its way here: [download] says how much has come. */
        DOWNLOADING,

        /** Writing beside a box of words is typed into it. */
        READY,

        /** Turned on, but the reader could not be fetched or opened: turning it on again retries. */
        FAILED,
    }

    /**
     * How far the fetching has come. ML Kit tells neither how much it has nor how much there is, so [bytes] is
     * what has landed on this device and the whole is about [ABOUT]: English is 14 MB, most languages are less and
     * none is over 18, by the list ML Kit carries.
     */
    data class Download(val bytes: Long = 0, /** Nothing has landed for a while. */ val stalled: Boolean = false) {
        /** Never quite full: only the reader opening says that it is all here. */
        val part: Float get() = (bytes.toFloat() / ABOUT).coerceIn(0f, 0.97f)

        companion object {
            const val ABOUT = 15_000_000L
        }
    }

    private val current = MutableStateFlow(State.OFF)
    val state: StateFlow<State> = current.asStateFlow()

    private val coming = MutableStateFlow(Download())
    val download: StateFlow<Download> = coming.asStateFlow()

    private val toTell = MutableStateFlow(false)

    /** Whether the person turned it on just now, and so waits to hear how that went. */
    val awaited: StateFlow<Boolean> = toTell.asStateFlow()

    /** The person has seen how it went. */
    fun told() {
        toTell.value = false
    }

    /** The reader, while writing to type is ready. */
    var reader: HandwritingReader? = null
        private set

    private var mlKit: LanguageReader? = null

    /** Whether this device was already asked, the first time the pen wrote beside a box of words. */
    val asked = settings.writeToTypeAsked

    /** Asked once: from now on the switch on the text card is the way to turn it on. */
    fun markAsked() {
        scope.launch { settings.saveWriteToTypeAsked() }
    }

    /** The language writing is read in: the device's. */
    val language: Locale get() = Locale.getDefault()

    init {
        // Turned on before, on this device: it comes back on with the app.
        scope.launch { if (settings.writeToType.first()) prepare() }
    }

    /** Turns writing to type on, or tries again: the person has agreed to what it fetches and sends. */
    fun turnOn() {
        scope.launch { settings.saveWriteToType(true) }
        toTell.value = true
        prepare()
    }

    fun turnOff() {
        scope.launch { settings.saveWriteToType(false) }
        toTell.value = false
        mlKit?.close()
        mlKit = null
        reader = null
        current.value = State.OFF
    }

    private fun prepare() {
        if (current.value != State.OFF && current.value != State.FAILED) return
        current.value = State.PREPARING
        // Whatever goes wrong in ML Kit must not take the app down: once turned on, this runs each time the app opens.
        runCatching { start() }.onFailure {
            mlKit = null
            current.value = State.FAILED
        }
    }

    private fun start() {
        val opened = open(context, language)
        if (opened == null) {
            current.value = State.FAILED
            return
        }
        mlKit = opened
        opened.prepare(
            onDownloading = {
                if (mlKit === opened) {
                    coming.value = Download()
                    current.value = State.DOWNLOADING
                    follow(opened)
                }
            },
            onDone = { ready ->
                // Turned off, or on again, while this was fetching: this reader is no longer wanted.
                if (mlKit === opened) {
                    if (ready) reader = opened
                    current.value = if (ready) State.READY else State.FAILED
                }
            },
        )
    }

    /** Looks at what has landed, twice a second, for as long as [opened] is being fetched. */
    private fun follow(opened: LanguageReader) = scope.launch {
        val before = fetched()
        var quiet = 0
        while (mlKit === opened && current.value == State.DOWNLOADING) {
            // Never back: a finished piece is moved into place, and for a moment is counted nowhere.
            val bytes = maxOf(fetched() - before, coming.value.bytes)
            quiet = if (bytes > coming.value.bytes) 0 else quiet + 1
            coming.value = Download(bytes, stalled = quiet >= LOOKS_UNTIL_STALLED)
            delay(LOOK_MILLIS)
        }
    }

    private companion object {
        const val LOOK_MILLIS = 500L

        /** Ten seconds without a byte. */
        const val LOOKS_UNTIL_STALLED = 20
    }
}

/** The size of everything in this folder, in bytes; nothing when it is not there. */
internal suspend fun File.contentSize(): Long = withContext(Dispatchers.IO) { walkTopDown().filter { it.isFile }.sumOf { it.length() } }
