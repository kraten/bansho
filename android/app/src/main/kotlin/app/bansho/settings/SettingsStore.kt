package app.bansho.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.bansho.editor.Defaults
import app.bansho.editor.EraserMode
import app.bansho.editor.FingerMode
import app.bansho.editor.InkPreset
import app.bansho.editor.Tool
import app.bansho.editor.ToolState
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
 * Small preferences, kept on the device only: the pens the user set up, how
 * fingers behave on the page, and library display choices.
 *
 * Everything read from disk is validated and falls back to a default, so a
 * damaged or hand-edited file can never crash the app.
 */
class SettingsStore(private val context: Context) {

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

    suspend fun savePageFlow(flow: PageFlow) {
        context.settingsDataStore.edit { prefs -> prefs[PAGE_FLOW] = flow.id }
    }

    /** Locks a notebook for reading only, or opens it for writing again. */
    suspend fun saveLocked(notebookId: String, locked: Boolean) {
        context.settingsDataStore.edit { prefs ->
            val now = prefs[LOCKED].orEmpty()
            prefs[LOCKED] = if (locked) now + notebookId else now - notebookId
        }
    }

    suspend fun saveTools(state: ToolState) {
        context.settingsDataStore.edit { prefs ->
            prefs[TOOL] = state.tool.id
            prefs[PEN] = encode(state.pen)
            prefs[BALLPOINT] = encode(state.ballpoint)
            prefs[HIGHLIGHTER] = encode(state.highlighter)
            prefs[SHAPE] = encode(state.shape)
            prefs[TEXT] = encode(state.text)
            prefs[TEXT_FONT] = state.textFont
            prefs[SHAPE_KIND] = state.shapeKind.id
            prefs[ARROW] = encode(state.arrow)
            prefs[SHAPE_LOOK] = encodeLook(state.shapeLook)
            prefs[ARROW_LOOK] = encodeLook(state.arrowLook)
            prefs[ARROW_KIND] = listOf(state.arrowType.id, state.arrowStart.id, state.arrowEnd.id).joinToString(",")
            prefs[ERASER_MODE] = state.eraserMode.id
            prefs[ERASER_SIZE] = state.eraserSizeIndex
            prefs[FINGER_MODE] = state.fingerMode.id
            prefs[STYLUS_SEEN] = state.stylusSeen
        }
    }

    suspend fun saveLibrary(library: LibraryPrefs) {
        context.settingsDataStore.edit { prefs ->
            prefs[SORT] = library.sort.id
            prefs[PAPER_TEMPLATE] = library.paper.template.id
            prefs[PAPER_TONE] = library.paper.tone.id
            prefs[LANDSCAPE] = library.landscape
            prefs[LETTER] = library.letterSize
            prefs[COVER] = library.cover
        }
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
        private val LOCKED = stringSetPreferencesKey("locked_notebooks")
        private const val MAX_ID_LENGTH = 64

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
