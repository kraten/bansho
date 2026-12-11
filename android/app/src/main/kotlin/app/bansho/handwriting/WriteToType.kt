package app.bansho.handwriting

import android.content.Context
import app.bansho.ink.HandwritingReader
import app.bansho.settings.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Writing to type: writing beside a box of words, read on this device by
 * Google's ML Kit and typed into the box. It is off until the person turns
 * it on, having been told what it fetches and what ML Kit sends, and it is
 * set on each device: it does not sync. Until then ML Kit is never started.
 */
class WriteToType(private val context: Context, private val settings: SettingsStore, private val scope: CoroutineScope) {
    enum class State {
        /** Not turned on: ML Kit is not running. */
        OFF,

        /** Turned on, the reader for this language being fetched or opened. */
        PREPARING,

        /** Writing beside a box of words is typed into it. */
        READY,

        /** Turned on, but the reader could not be fetched or opened: turning it on again retries. */
        FAILED,
    }

    private val current = MutableStateFlow(State.OFF)
    val state: StateFlow<State> = current.asStateFlow()

    /** The reader, while writing to type is ready. */
    var reader: HandwritingReader? = null
        private set

    private var mlKit: MlKitReader? = null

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

    /** Turns writing to type on: the person has agreed to what it fetches and sends. */
    fun turnOn() {
        scope.launch { settings.saveWriteToType(true) }
        prepare()
    }

    fun turnOff() {
        scope.launch { settings.saveWriteToType(false) }
        mlKit?.close()
        mlKit = null
        reader = null
        current.value = State.OFF
    }

    private fun prepare() {
        if (current.value == State.PREPARING || current.value == State.READY) return
        current.value = State.PREPARING
        val opened = MlKitReader.open(context, language)
        if (opened == null) {
            current.value = State.FAILED
            return
        }
        mlKit = opened
        opened.prepare { ready ->
            // Turned off, or on again, while this was fetching: this reader is no longer wanted.
            if (mlKit !== opened) return@prepare
            if (ready) {
                reader = opened
                current.value = State.READY
            } else {
                current.value = State.FAILED
            }
        }
    }
}
