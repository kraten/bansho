package app.bansho.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.bansho.editor.Defaults
import app.bansho.editor.EraserMode
import app.bansho.editor.FingerMode
import app.bansho.editor.InkPreset
import app.bansho.editor.Tool
import app.bansho.editor.ToolState
import app.bansho.data.sync.SyncedSettings
import app.bansho.model.BrushSpec
import app.bansho.model.FillStyle
import app.bansho.model.LineHead
import app.bansho.model.LineType
import app.bansho.model.Paper
import app.bansho.model.PaperTemplate
import app.bansho.model.PaperTone
import app.bansho.model.ShapeKind
import app.bansho.model.StrokeStyle
import app.bansho.model.TextFonts
import app.bansho.model.VectorStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

enum class LibrarySort(val id: String) {
    RECENT("recent"),
    NAME("name"),
    CREATED("created"),
    ;

    companion object {
        fun fromId(id: String?): LibrarySort = entries.firstOrNull { it.id == id } ?: RECENT
    }
}

/** How the pages of a notebook follow each other on screen. */
enum class PageFlow(val id: String) {
    /** Pages stand one under the next and the notebook scrolls down. */
    VERTICAL("vertical"),

    /** Pages stand side by side and a swipe across turns to the next or the one before. */
    HORIZONTAL("horizontal"),
    ;

    companion object {
        fun fromId(id: String?): PageFlow = entries.firstOrNull { it.id == id } ?: VERTICAL
    }
}

/** Whether the app is light or dark. */
enum class Appearance(val id: String) {
    /** As the system is set, and changing when it does. */
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark"),
    ;

    companion object {
        fun fromId(id: String?): Appearance = entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

/**
 * What the editor remembers: which way pages follow each other, for every
 * notebook, and which notebooks are locked, so they open for reading only.
 */
data class EditorPrefs(val flow: PageFlow = PageFlow.VERTICAL, val locked: Set<String> = emptySet())

/** What the library remembers: how it is sorted and what the last new notebook looked like. */
data class LibraryPrefs(
    val sort: LibrarySort = LibrarySort.RECENT,
    val paper: Paper = Paper.DEFAULT,
    val landscape: Boolean = false,
    val letterSize: Boolean = false,
    val cover: Int = 0,
)

/**
 * Small preferences: the pens the user set up, how fingers behave on the
 * page, and library display choices.
 *
 * Everything read from disk is validated and falls back to a default, so a
 * damaged or hand-edited file can never crash the app.
 *
 * Most of them sync between the person's devices (see
 * `docs/spec/sync-format.md`): every change to one is told to [synced], and
 * [applySynced] takes in what changed on another device. Appearance, the tool
 * in hand and whether a pen has been seen stay on this device.
 */
class SettingsStore(private val context: Context, private val synced: SyncedSettings? = null) {

    val tools: Flow<ToolState> = context.settingsDataStore.data.map(::readTools)

    val library: Flow<LibraryPrefs> = context.settingsDataStore.data.map { prefs ->
        LibraryPrefs(
            sort = LibrarySort.fromId(prefs[SORT]),
            paper = Paper(
                PaperTemplate.fromId(prefs[PAPER_TEMPLATE] ?: Paper.DEFAULT.template.id),
                PaperTone.fromId(prefs[PAPER_TONE] ?: Paper.DEFAULT.tone.id),
            ),
            landscape = prefs[LANDSCAPE] ?: false,
            letterSize = prefs[LETTER] ?: false,
            cover = prefs[COVER] ?: 0,
        )
    }

    val editor: Flow<EditorPrefs> = context.settingsDataStore.data.map { prefs ->
        EditorPrefs(
            flow = PageFlow.fromId(prefs[PAGE_FLOW]),
            // Only well-formed ids: a damaged entry is dropped, never trusted.
            locked = prefs[LOCKED].orEmpty().filterTo(HashSet()) { it.length in 1..MAX_ID_LENGTH },
        )
    }

    val appearance: Flow<Appearance> = context.settingsDataStore.data.map { prefs -> Appearance.fromId(prefs[APPEARANCE]) }

    suspend fun saveAppearance(appearance: Appearance) {
        context.settingsDataStore.edit { prefs -> prefs[APPEARANCE] = appearance.id }
    }

    /**
     * Whether writing beside a box of words types into it. Chosen on each
     * device, never synced: turning it on brings Google's handwriting reader
     * onto that device.
     */
    val writeToType: Flow<Boolean> = context.settingsDataStore.data.map { prefs -> prefs[WRITE_TO_TYPE] == true }

    suspend fun saveWriteToType(on: Boolean) {
        context.settingsDataStore.edit { prefs -> prefs[WRITE_TO_TYPE] = on }
    }

    /** Whether this device has already been asked, the first time the pen wrote beside a box of words. */
    val writeToTypeAsked: Flow<Boolean> = context.settingsDataStore.data.map { prefs -> prefs[WRITE_TO_TYPE_ASKED] == true }

    suspend fun saveWriteToTypeAsked() {
        context.settingsDataStore.edit { prefs -> prefs[WRITE_TO_TYPE_ASKED] = true }
    }

    /**
     * Whether the person agreed, on this device, to Google's subject finder
     * taking the background out of pictures. Never synced.
     */
    val cutoutsAllowed: Flow<Boolean> = context.settingsDataStore.data.map { prefs -> prefs[CUTOUTS_ALLOWED] == true }

    suspend fun saveCutoutsAllowed() {
        context.settingsDataStore.edit { prefs -> prefs[CUTOUTS_ALLOWED] = true }
    }

    /** Whether the person put away the empty library's offer to bring notebooks over, on this device. Never synced. */
    val driveOfferDismissed: Flow<Boolean> =
        context.settingsDataStore.data.map { prefs -> prefs[DRIVE_OFFER_DISMISSED] == true }

    suspend fun saveDriveOfferDismissed() {
        context.settingsDataStore.edit { prefs -> prefs[DRIVE_OFFER_DISMISSED] = true }
    }

    /** Whether the person put away the library's suggestion to sync, on this device. Never synced. */
    val syncSuggestionDismissed: Flow<Boolean> =
        context.settingsDataStore.data.map { prefs -> prefs[SYNC_SUGGESTION_DISMISSED] == true }

    suspend fun saveSyncSuggestionDismissed() {
        context.settingsDataStore.edit { prefs -> prefs[SYNC_SUGGESTION_DISMISSED] = true }
    }

    suspend fun savePageFlow(flow: PageFlow) = edit { prefs -> prefs[PAGE_FLOW] = flow.id }

    /** Locks a notebook for reading only, or opens it for writing again. */
    suspend fun saveLocked(notebookId: String, locked: Boolean) = edit { prefs ->
        val now = prefs[LOCKED].orEmpty()
        prefs[LOCKED] = if (locked) now + notebookId else now - notebookId
    }

    /**
     * Saves the tools. Given the state they were in before, only what differs
     * from it is written, so a setting that arrived from another device in the
     * meantime is never written over with an old value.
     */
    suspend fun saveTools(state: ToolState, previous: ToolState? = null) = edit { prefs -> writeTools(prefs, state, previous) }

    suspend fun saveLibrary(library: LibraryPrefs) = edit { prefs -> writeLibrary(prefs, library) }

    /** Takes in settings changed on another device, null meaning back to the default. Nothing is sent back. */
    suspend fun applySynced(changes: Map<String, String?>) {
        if (changes.isEmpty()) return
        context.settingsDataStore.edit { prefs ->
            for ((name, value) in changes) applyOne(prefs, name, value)
        }
    }

    /** The settings this device chose before it synced: the ones that differ from the defaults. */
    suspend fun seedValues(): Map<String, String> {
        val prefs = context.settingsDataStore.data.first()
        return syncedValues(prefs).filter { (name, value) -> DEFAULTS[name] != value }
    }

    /** Changes the settings, and tells [synced] which of those that sync changed. */
    private suspend fun edit(change: (MutablePreferences) -> Unit) {
        var changed: Map<String, String?> = emptyMap()
        context.settingsDataStore.edit { prefs ->
            val before = syncedValues(prefs)
            change(prefs)
            val after = syncedValues(prefs)
            changed = (before.keys + after.keys).filter { before[it] != after[it] }.associateWith { after[it] }
        }
        synced?.record(changed)
    }

    private fun readTools(prefs: Preferences): ToolState {
        val defaults = ToolState()
        return ToolState(
            tool = Tool.fromId(prefs[TOOL]),
            pen = decode(prefs[PEN], Defaults.PEN),
            ballpoint = decode(prefs[BALLPOINT], Defaults.BALLPOINT),
            highlighter = decode(prefs[HIGHLIGHTER], Defaults.HIGHLIGHTER),
            // Shapes had six widths once; they now have three, as on a whiteboard.
            shape = decode(prefs[SHAPE], Defaults.SHAPE).let { if (it.sizes.size == Defaults.VECTOR_WIDTHS.size) it else it.copy(sizes = Defaults.VECTOR_WIDTHS, sizeIndex = 1) },
            arrow = decode(prefs[ARROW], Defaults.ARROW).let { if (it.sizes.size == Defaults.VECTOR_WIDTHS.size) it else Defaults.ARROW },
            shapeLook = decodeLook(prefs[SHAPE_LOOK], Defaults.SHAPE_LOOK),
            arrowLook = decodeLook(prefs[ARROW_LOOK], Defaults.ARROW_LOOK),
            arrowType = prefs[ARROW_KIND]?.split(",")?.getOrNull(0)?.toIntOrNull()?.let(LineType::fromId) ?: defaults.arrowType,
            arrowStart = prefs[ARROW_KIND]?.split(",")?.getOrNull(1)?.toIntOrNull()?.let(LineHead::fromId) ?: defaults.arrowStart,
            arrowEnd = prefs[ARROW_KIND]?.split(",")?.getOrNull(2)?.toIntOrNull()?.let(LineHead::fromId) ?: defaults.arrowEnd,
            text = decode(prefs[TEXT], Defaults.TEXT),
            textFont = TextFonts.known(prefs[TEXT_FONT].orEmpty()),
            shapeKind = prefs[SHAPE_KIND]?.let(ShapeKind::fromId) ?: defaults.shapeKind,
            eraserMode = EraserMode.fromId(prefs[ERASER_MODE]),
            eraserSizeIndex = (prefs[ERASER_SIZE] ?: defaults.eraserSizeIndex)
                .coerceIn(0, ToolState.ERASER_RADII.lastIndex),
            fingerMode = FingerMode.fromId(prefs[FINGER_MODE]),
            stylusSeen = prefs[STYLUS_SEEN] ?: false,
        )
    }

    internal companion object {
        private val TOOL = stringPreferencesKey("tool")
        private val PEN = stringPreferencesKey("pen")
        private val BALLPOINT = stringPreferencesKey("ballpoint")
        private val HIGHLIGHTER = stringPreferencesKey("highlighter")
        private val SHAPE = stringPreferencesKey("shape")
        private val TEXT = stringPreferencesKey("text")
        private val TEXT_FONT = stringPreferencesKey("text_font")
        private val SHAPE_KIND = intPreferencesKey("shape_kind")
        private val ARROW = stringPreferencesKey("arrow")
        private val SHAPE_LOOK = stringPreferencesKey("shape_look")
        private val ARROW_LOOK = stringPreferencesKey("arrow_look")
        private val ARROW_KIND = stringPreferencesKey("arrow_kind")
        private val ERASER_MODE = stringPreferencesKey("eraser_mode")
        private val ERASER_SIZE = intPreferencesKey("eraser_size")
        private val FINGER_MODE = stringPreferencesKey("finger_mode")
        private val STYLUS_SEEN = booleanPreferencesKey("stylus_seen")
        private val SORT = stringPreferencesKey("library_sort")
        private val PAPER_TEMPLATE = stringPreferencesKey("new_paper_template")
        private val PAPER_TONE = stringPreferencesKey("new_paper_tone")
        private val LANDSCAPE = booleanPreferencesKey("new_landscape")
        private val LETTER = booleanPreferencesKey("new_letter")
        private val COVER = intPreferencesKey("new_cover")
        private val PAGE_FLOW = stringPreferencesKey("page_flow")
        private val APPEARANCE = stringPreferencesKey("appearance")
        private val WRITE_TO_TYPE = booleanPreferencesKey("write_to_type")
        private val WRITE_TO_TYPE_ASKED = booleanPreferencesKey("write_to_type_asked")
        private val CUTOUTS_ALLOWED = booleanPreferencesKey("cutouts_allowed")
        private val SYNC_SUGGESTION_DISMISSED = booleanPreferencesKey("sync_suggestion_dismissed")
        private val DRIVE_OFFER_DISMISSED = booleanPreferencesKey("drive_offer_dismissed")
        private val LOCKED = stringSetPreferencesKey("locked_notebooks")
        private const val MAX_ID_LENGTH = 64

        /* The settings that sync, by their name in a sync store. */
        private const val LOCKED_PREFIX = "notebooks.locked."
        private val SYNCED_TEXT = mapOf(
            "tools.pen" to PEN,
            "tools.ballpoint" to BALLPOINT,
            "tools.highlighter" to HIGHLIGHTER,
            "tools.shape" to SHAPE,
            "tools.arrow" to ARROW,
            "tools.text" to TEXT,
            "tools.textFont" to TEXT_FONT,
            "tools.shapeLook" to SHAPE_LOOK,
            "tools.arrowLook" to ARROW_LOOK,
            "tools.arrowKind" to ARROW_KIND,
            "tools.eraserMode" to ERASER_MODE,
            "tools.fingers" to FINGER_MODE,
            "notebooks.pageFlow" to PAGE_FLOW,
            "library.sort" to SORT,
            "library.newPaper" to PAPER_TEMPLATE,
            "library.newTone" to PAPER_TONE,
        )
        private val SYNCED_NUMBERS = mapOf(
            "tools.shapeKind" to SHAPE_KIND,
            "tools.eraserSize" to ERASER_SIZE,
            "library.newCover" to COVER,
        )
        private val SYNCED_FLAGS = mapOf(
            "library.newLandscape" to LANDSCAPE,
            "library.newLetter" to LETTER,
        )

        /** The value of every setting that syncs and has been set on this device. */
        fun syncedValues(prefs: Preferences): Map<String, String> {
            val out = HashMap<String, String>()
            for ((name, key) in SYNCED_TEXT) prefs[key]?.let { out[name] = it }
            for ((name, key) in SYNCED_NUMBERS) prefs[key]?.let { out[name] = it.toString() }
            for ((name, key) in SYNCED_FLAGS) prefs[key]?.let { out[name] = it.toString() }
            for (id in prefs[LOCKED].orEmpty()) {
                if (id.length in 1..MAX_ID_LENGTH) out[LOCKED_PREFIX + id] = "true"
            }
            return out
        }

        /** One setting from another device. A value that cannot be read is dropped; reading falls back as ever. */
        private fun applyOne(prefs: MutablePreferences, name: String, value: String?) {
            if (name.startsWith(LOCKED_PREFIX)) {
                val id = name.removePrefix(LOCKED_PREFIX)
                if (id.length !in 1..MAX_ID_LENGTH) return
                val now = prefs[LOCKED].orEmpty()
                prefs[LOCKED] = if (value == "true") now + id else now - id
                return
            }
            SYNCED_TEXT[name]?.let { key ->
                if (value == null) prefs.remove(key) else prefs[key] = value
                return
            }
            SYNCED_NUMBERS[name]?.let { key ->
                val number = value?.toIntOrNull()
                if (value == null) prefs.remove(key) else if (number != null) prefs[key] = number
                return
            }
            SYNCED_FLAGS[name]?.let { key ->
                val flag = value?.toBooleanStrictOrNull()
                if (value == null) prefs.remove(key) else if (flag != null) prefs[key] = flag
            }
        }

        private fun writeTools(prefs: MutablePreferences, state: ToolState, previous: ToolState?) {
            fun <T> put(key: Preferences.Key<T>, now: T, before: () -> T) {
                if (previous == null || now != before()) prefs[key] = now
            }
            val was = previous ?: state
            put(TOOL, state.tool.id) { was.tool.id }
            put(PEN, encode(state.pen)) { encode(was.pen) }
            put(BALLPOINT, encode(state.ballpoint)) { encode(was.ballpoint) }
            put(HIGHLIGHTER, encode(state.highlighter)) { encode(was.highlighter) }
            put(SHAPE, encode(state.shape)) { encode(was.shape) }
            put(TEXT, encode(state.text)) { encode(was.text) }
            put(TEXT_FONT, state.textFont) { was.textFont }
            put(SHAPE_KIND, state.shapeKind.id) { was.shapeKind.id }
            put(ARROW, encode(state.arrow)) { encode(was.arrow) }
            put(SHAPE_LOOK, encodeLook(state.shapeLook)) { encodeLook(was.shapeLook) }
            put(ARROW_LOOK, encodeLook(state.arrowLook)) { encodeLook(was.arrowLook) }
            put(ARROW_KIND, arrowKind(state)) { arrowKind(was) }
            put(ERASER_MODE, state.eraserMode.id) { was.eraserMode.id }
            put(ERASER_SIZE, state.eraserSizeIndex) { was.eraserSizeIndex }
            put(FINGER_MODE, state.fingerMode.id) { was.fingerMode.id }
            put(STYLUS_SEEN, state.stylusSeen) { was.stylusSeen }
        }

        private fun arrowKind(state: ToolState) = listOf(state.arrowType.id, state.arrowStart.id, state.arrowEnd.id).joinToString(",")

        private fun writeLibrary(prefs: MutablePreferences, library: LibraryPrefs) {
            prefs[SORT] = library.sort.id
            prefs[PAPER_TEMPLATE] = library.paper.template.id
            prefs[PAPER_TONE] = library.paper.tone.id
            prefs[LANDSCAPE] = library.landscape
            prefs[LETTER] = library.letterSize
            prefs[COVER] = library.cover
        }

        /** What every setting that syncs reads as when it was never set: such a value is never seeded. */
        private val DEFAULTS: Map<String, String> by lazy {
            val prefs = mutablePreferencesOf()
            writeTools(prefs, ToolState(), null)
            writeLibrary(prefs, LibraryPrefs())
            prefs[PAGE_FLOW] = PageFlow.VERTICAL.id
            syncedValues(prefs)
        }

        /** "fill|fill style|stroke style|roughness|round|opacity", the fill as hex. Colour and width live in the preset. */
        fun encodeLook(look: VectorStyle): String = listOf(
            Integer.toHexString(look.fillColor),
            look.fillStyle.id,
            look.strokeStyle.id,
            look.roughness,
            if (look.roundEdges) 1 else 0,
            look.opacity,
        ).joinToString("|")

        fun decodeLook(text: String?, fallback: VectorStyle): VectorStyle {
            val parts = text?.split("|") ?: return fallback
            if (parts.size != 6) return fallback
            return try {
                fallback.copy(
                    fillColor = parts[0].toLong(16).toInt(),
                    fillStyle = FillStyle.fromId(parts[1].toInt()),
                    strokeStyle = StrokeStyle.fromId(parts[2].toInt()),
                    roughness = parts[3].toInt(),
                    roundEdges = parts[4] == "1",
                    opacity = parts[5].toInt(),
                ).sane()
            } catch (unreadable: NumberFormatException) {
                fallback
            }
        }

        /** "colours|colour index|sizes|size index", colours as hex and sizes as decimals. */
        fun encode(preset: InkPreset): String = listOf(
            preset.colors.joinToString(",") { Integer.toHexString(it) },
            preset.colorIndex.toString(),
            preset.sizes.joinToString(","),
            preset.sizeIndex.toString(),
        ).joinToString("|")

        /** Reads a stored preset, or returns [fallback] if any part of it is not as expected. */
        fun decode(text: String?, fallback: InkPreset): InkPreset {
            if (text == null) return fallback
            return try {
                val parts = text.split('|')
                if (parts.size != 4) return fallback
                val colors = parts[0].split(',').map { java.lang.Long.parseLong(it, 16).toInt() or 0xFF000000.toInt() }
                val sizes = parts[2].split(',').map { it.toFloat() }
                if (colors.size != fallback.colors.size || sizes.size != fallback.sizes.size) return fallback
                if (sizes.any { !it.isFinite() || it < BrushSpec.MIN_SIZE || it > BrushSpec.MAX_SIZE }) return fallback
                InkPreset(
                    colors = colors,
                    colorIndex = parts[1].toInt().coerceIn(0, colors.lastIndex),
                    sizes = sizes,
                    sizeIndex = parts[3].toInt().coerceIn(0, sizes.lastIndex),
                )
            } catch (malformed: NumberFormatException) {
                fallback
            }
        }
    }
}
