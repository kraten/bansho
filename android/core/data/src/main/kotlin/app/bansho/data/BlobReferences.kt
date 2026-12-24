package app.bansho.data

import app.bansho.data.db.BanshoDatabase
import app.bansho.model.Affine
import app.bansho.model.ImageCodec
import app.bansho.model.MalformedElementException
import app.bansho.model.WebCodec

/**
 * The stored files live pictures name, and the preview pictures live web cards
 * show, each with the notebooks it is in: none when its page is not here.
 */
internal suspend fun BanshoDatabase.filesOnPages(): Map<String, Set<String>> {
    val out = HashMap<String, MutableSet<String>>()
    fun add(hash: String, notebookId: String?) {
        val notebooks = out.getOrPut(hash, ::HashSet)
        if (notebookId != null) notebooks += notebookId
    }
    for (placed in elements().picturePayloads()) {
        try {
            add(ImageCodec.decode(placed.payload).blob, placed.notebookId)
        } catch (damaged: MalformedElementException) {
            // A damaged picture names no file.
        }
    }
    for (placed in elements().webPayloads()) {
        try {
            WebCodec.decode(placed.payload, "x", "x", 0L, Affine.IDENTITY, null).image?.let { add(it, placed.notebookId) }
        } catch (damaged: MalformedElementException) {
            // Nor does a damaged card.
        }
    }
    return out
}

/** Every stored file something live uses, a page's PDF, a picture or a card's preview, with the notebooks it is in. */
internal suspend fun BanshoDatabase.liveFiles(): Map<String, Set<String>> {
    val out = HashMap(filesOnPages())
    for (pdf in sync().livePdfs()) out[pdf.hash] = out[pdf.hash].orEmpty() + pdf.notebookId
    return out
}

/** What a stored file is, read from its first bytes, for whoever opens it later. */
internal fun sniffMime(head: ByteArray): String {
    fun starts(vararg bytes: Int) = head.size >= bytes.size && bytes.indices.all { head[it].toInt() and 0xff == bytes[it] }
    return when {
        starts(0x25, 0x50, 0x44, 0x46) -> "application/pdf"
        starts(0x89, 0x50, 0x4e, 0x47) -> "image/png"
        starts(0xff, 0xd8, 0xff) -> "image/jpeg"
        starts(0x47, 0x49, 0x46, 0x38) -> "image/gif"
        head.size >= 12 && starts(0x52, 0x49, 0x46, 0x46) &&
            head[8].toInt() == 0x57 && head[9].toInt() == 0x45 && head[10].toInt() == 0x42 && head[11].toInt() == 0x50 -> "image/webp"
        else -> "application/octet-stream"
    }
}
