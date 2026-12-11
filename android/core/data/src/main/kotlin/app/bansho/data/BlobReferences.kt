package app.bansho.data

import app.bansho.data.db.BanshoDatabase
import app.bansho.model.Affine
import app.bansho.model.ImageCodec
import app.bansho.model.MalformedElementException
import app.bansho.model.WebCodec

/** The stored files live pictures name, and the preview pictures live web cards show. */
internal suspend fun BanshoDatabase.filesOnPages(): Set<String> {
    val out = HashSet<String>()
    for (payload in elements().picturePayloads()) {
        try {
            out += ImageCodec.decode(payload).blob
        } catch (damaged: MalformedElementException) {
            // A damaged picture names no file.
        }
    }
    for (payload in elements().webPayloads()) {
        try {
            WebCodec.decode(payload, "x", "x", 0L, Affine.IDENTITY, null).image?.let { out += it }
        } catch (damaged: MalformedElementException) {
            // Nor does a damaged card.
        }
    }
    return out
}

/** Every stored file something live uses: a page's PDF, a picture, a card's preview. */
internal suspend fun BanshoDatabase.liveFiles(): Set<String> = filesOnPages() + sync().livePdfBlobs()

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
