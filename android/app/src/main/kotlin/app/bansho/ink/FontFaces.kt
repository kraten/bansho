package app.bansho.ink

import android.content.Context
import android.graphics.Typeface
import androidx.annotation.FontRes
import androidx.core.content.res.ResourcesCompat
import app.bansho.R
import app.bansho.model.TextFonts
import java.util.concurrent.ConcurrentHashMap

/**
 * The faces of the fonts typed words can be set in, read from the files the
 * app carries. Each is read once and kept. Until the app has given a context,
 * or for a font it does not carry, words are set in the platform's plain sans.
 */
internal object FontFaces {
    @Volatile
    private var context: Context? = null
    private val faces = ConcurrentHashMap<String, Typeface>()

    /** The file of each font, by its id in [TextFonts]. */
    val files: Map<String, Int> = mapOf(
        "open-sans" to R.font.font_open_sans,
        "lato" to R.font.font_lato,
        "montserrat" to R.font.font_montserrat,
        "nunito" to R.font.font_nunito,
        "poppins" to R.font.font_poppins,
        "work-sans" to R.font.font_work_sans,
        "source-sans-3" to R.font.font_source_sans_3,
        "merriweather" to R.font.font_merriweather,
        "lora" to R.font.font_lora,
        "playfair-display" to R.font.font_playfair_display,
        "eb-garamond" to R.font.font_eb_garamond,
        "libre-baskerville" to R.font.font_libre_baskerville,
        "crimson-pro" to R.font.font_crimson_pro,
        "roboto-mono" to R.font.font_roboto_mono,
        "source-code-pro" to R.font.font_source_code_pro,
        "ibm-plex-mono" to R.font.font_ibm_plex_mono,
        "courier-prime" to R.font.font_courier_prime,
        "space-mono" to R.font.font_space_mono,
        "caveat" to R.font.font_caveat,
        "patrick-hand" to R.font.font_patrick_hand,
        "indie-flower" to R.font.font_indie_flower,
        "shadows-into-light" to R.font.font_shadows_into_light,
        "kalam" to R.font.font_kalam,
        "dancing-script" to R.font.font_dancing_script,
        "gloria-hallelujah" to R.font.font_gloria_hallelujah,
        "architects-daughter" to R.font.font_architects_daughter,
        "lobster" to R.font.font_lobster,
        "bebas-neue" to R.font.font_bebas_neue,
        "pacifico" to R.font.font_pacifico,
        "abril-fatface" to R.font.font_abril_fatface,
        "righteous" to R.font.font_righteous,
        "fredoka" to R.font.font_fredoka,
    )

    fun attach(context: Context) {
        if (this.context == null) this.context = context.applicationContext
    }

    @FontRes
    fun file(id: String): Int? = files[id]

    /** The face for the font [id], or the plain sans. */
    fun typeface(id: String): Typeface {
        if (id == TextFonts.DEFAULT) return Typeface.DEFAULT
        faces[id]?.let { return it }
        val res = files[id] ?: return Typeface.DEFAULT
        val from = context ?: return Typeface.DEFAULT
        val face = runCatching { ResourcesCompat.getFont(from, res) }.getOrNull() ?: return Typeface.DEFAULT
        faces[id] = face
        return face
    }

    /** Reads every face ahead of need, off the main thread, so the first box in a font is set at once. */
    fun preload() {
        for (id in files.keys) typeface(id)
    }
}
