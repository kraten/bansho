package app.bansho.stickers

import android.content.res.AssetManager
import android.util.Log
import app.bansho.model.StickerElement
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParserException

/** One sticker on the shelf. [key] is what a page stores to say which sticker it holds. */
class Sticker(val key: String, val name: String)

/**
 * A named set of stickers.
 *
 * @property scale page points per unit of the art when a sticker is first
 *   placed, so that the packs, drawn at different sizes, arrive on a page at
 *   sizes that suit handwriting.
 * @property tintable true for line art of a single colour, which can be drawn
 *   in any other: the arrows.
 * @property cover the sticker shown wherever one picture has to stand for the
 *   whole pack, or null for a pack with nothing in it.
 */
class StickerPack(
    val id: String,
    val name: String,
    val scale: Float,
    val tintable: Boolean,
    val stickers: List<Sticker>,
    val cover: Sticker? = stickers.firstOrNull(),
)

/**
 * The two stickers that stand for all the others wherever the app needs a
 * small picture of "stickers" or of "arrows": on the tray and in its panel.
 */
object StickerMarks {
    /** A pig drawn looking over an edge, which is how it stands in the tray: looking over the tray's own. */
    const val FACE = "cheeky-piggies/love-blows"
    const val ARROW = "arrows/arrow-28"
}

/** Where the editor gets stickers from. An interface so tests and previews can stand in for the real shelf. */
interface StickerSource {
    /** The packs, in the order they are shown. */
    val packs: List<StickerPack>

    /** The drawing for a sticker if it has been read already, without waiting and without touching storage. */
    fun cached(key: String, tint: Int = 0): StickerArt?

    /**
     * The drawing for a sticker, or null when there is no such sticker. Reads
     * storage the first time.
     *
     * @param tint the colour to draw it in, as ARGB, or 0 to leave it as drawn.
     *   A pack that is not [StickerPack.tintable] is always left as drawn.
     */
    suspend fun load(key: String, tint: Int = 0): StickerArt?
}

/**
 * The stickers that come with the app, read from its assets: `index.json`
 * lists the packs and `<pack>/<sticker>.svg` holds each drawing. A drawing is
 * read the first time it is asked for and kept from then on.
 */
class StickerShelf(private val assets: AssetManager) : StickerSource {
    override val packs: List<StickerPack> by lazy(::readIndex)

    private val packOfKey: Map<String, StickerPack> by lazy {
        buildMap { for (pack in packs) for (sticker in pack.stickers) put(sticker.key, pack) }
    }
    private val arts = ConcurrentHashMap<String, StickerArt>()

    /** Drawings done in a colour of the user's choosing. The oldest are let go once there are many. */
    private val tinted = object : LinkedHashMap<String, StickerArt>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, StickerArt>?): Boolean =
            size > MAX_TINTED
    }

    /** True when the sticker is line art of one colour, which a tint can change. */
    fun isTintable(key: String): Boolean = packOfKey[key]?.tintable == true

    /**
     * The drawing for [key], or null when the shelf has no such sticker or
     * its file cannot be read. Reads storage the first time a sticker is
     * asked for, so call it off the main thread where that matters.
     *
     * @param tint the colour to draw it in, or 0 to leave it as drawn. Ignored
     *   for a pack that does not take a tint.
     */
    fun art(key: String, tint: Int = 0): StickerArt? {
        // A key comes out of a stored note. Only one the index lists is ever turned into a file name.
        val pack = packOfKey[key] ?: return null
        val colour = if (pack.tintable) tint else 0
        if (colour == 0) {
            arts[key]?.let { return it }
            val art = read(key, 0) ?: return null
            return arts.putIfAbsent(key, art) ?: art
        }
        val name = "$key#$colour"
        synchronized(tinted) { tinted[name] }?.let { return it }
        val art = read(key, colour) ?: return null
        synchronized(tinted) { tinted[name] = art }
        return art
    }

    private fun read(key: String, tint: Int): StickerArt? = try {
        assets.open("$ROOT/$key.svg").use { SvgArtReader.read(it, tint) }
    } catch (failure: IOException) {
        unreadable(key, failure)
    } catch (failure: XmlPullParserException) {
        unreadable(key, failure)
    } catch (failure: IllegalArgumentException) {
        unreadable(key, failure)
    }

    override suspend fun load(key: String, tint: Int): StickerArt? = withContext(Dispatchers.IO) { art(key, tint) }

    override fun cached(key: String, tint: Int): StickerArt? =
        if (tint == 0 || !isTintable(key)) arts[key] else synchronized(tinted) { tinted["$key#$tint"] }

    /** The size, in page points, a sticker has when it is first placed. */
    fun placedSize(key: String, art: StickerArt): Pair<Float, Float> {
        val scale = packOfKey[key]?.scale ?: DEFAULT_SCALE
        return art.width * scale to art.height * scale
    }

    private fun unreadable(key: String, failure: Exception): StickerArt? {
        Log.w(TAG, "Sticker $key cannot be read: ${failure.message}")
        return null
    }

    private fun readIndex(): List<StickerPack> = try {
        val text = assets.open("$ROOT/index.json").bufferedReader().use { it.readText() }
        val packs = JSONObject(text).getJSONArray("packs")
        List(packs.length()) { p ->
            val pack = packs.getJSONObject(p)
            val id = pack.getString("id")
            val listed = pack.getJSONArray("stickers")
            val stickers = List(listed.length()) { s ->
                val sticker = listed.getJSONObject(s)
                Sticker("$id/${sticker.getString("id")}", sticker.getString("name"))
            }.filter { StickerElement.isValidKey(it.key) }
            val cover = "$id/${pack.optString("cover")}"
            StickerPack(
                id = id,
                name = pack.getString("name"),
                scale = pack.getDouble("scale").toFloat().coerceIn(MIN_SCALE, MAX_SCALE),
                tintable = pack.optBoolean("tintable", false),
                stickers = stickers,
                // A pack that names no cover, or one it does not hold, is stood for by its first sticker.
                cover = stickers.firstOrNull { it.key == cover } ?: stickers.firstOrNull(),
            )
        }
    } catch (failure: IOException) {
        Log.w(TAG, "The sticker shelf cannot be read", failure)
        emptyList()
    } catch (failure: JSONException) {
        Log.w(TAG, "The sticker shelf cannot be read", failure)
        emptyList()
    }

    private companion object {
        const val TAG = "BanshoStickers"
        const val ROOT = "stickers"
        const val DEFAULT_SCALE = 0.3f
        const val MIN_SCALE = 0.01f
        const val MAX_SCALE = 10f
        const val MAX_TINTED = 256
    }
}
