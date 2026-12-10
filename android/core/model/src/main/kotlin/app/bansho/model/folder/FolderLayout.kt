package app.bansho.model.folder

import app.bansho.model.ImageElement

/**
 * Where things are in a linked folder.
 *
 * ```
 * bansho.json                     the library's folders
 * Organic Chemistry.bansho/       one directory per notebook, named after it
 *     notebook.json               the notebook and its pages
 *     pages/<page id>.json        what is on each page
 *     files/<sha-256>.<ext>       pictures and PDFs the pages use
 * inbox/<stamp>-<word>.json       changes written by anything but the app
 * ```
 *
 * A notebook is known by the id inside its `notebook.json`, never by the name
 * of its directory, which follows the title and may change.
 */
object FolderLayout {
    const val LIBRARY = "bansho.json"
    const val README = "About this folder.txt"
    const val NOTEBOOK_SUFFIX = ".bansho"
    const val NOTEBOOK = "notebook.json"
    const val PAGES = "pages"
    const val FILES = "files"
    const val INBOX = "inbox"

    private const val MAX_TITLE_CHARS = 80

    fun pageFileName(pageId: String): String = "$pageId.json"

    fun pagePath(notebookDir: String, pageId: String): List<String> = listOf(notebookDir, PAGES, pageFileName(pageId))

    fun notebookPath(notebookDir: String): List<String> = listOf(notebookDir, NOTEBOOK)

    /** The name a stored file goes under: its hash, and an extension for whoever opens it by hand. */
    fun fileName(hash: String, mime: String?): String = hash + when (mime?.lowercase()) {
        "application/pdf" -> ".pdf"
        "image/jpeg" -> ".jpg"
        "image/png" -> ".png"
        "image/webp" -> ".webp"
        "image/gif" -> ".gif"
        "image/heic", "image/heif" -> ".heic"
        else -> ""
    }

    /** The hash a stored file's name stands for, or null when the name is not one. */
    fun hashOfFileName(name: String): String? = name.substringBefore('.').takeIf(ImageElement::isValidHash)

    /** The name of a set of changes. Names sort in the order the changes were made. */
    fun changesFileName(stamp: Long, word: String): String = "%020d-%s.json".format(stamp, word)

    /**
     * A directory name for a notebook called [title], different from every name
     * in [taken] (compared without regard to case, as many file systems do).
     */
    fun notebookDirName(title: String, taken: Collection<String>): String {
        val base = cleanTitle(title)
        val used = taken.mapTo(HashSet()) { it.lowercase() }
        var candidate = base + NOTEBOOK_SUFFIX
        var n = 2
        while (candidate.lowercase() in used) {
            candidate = "$base ($n)$NOTEBOOK_SUFFIX"
            n++
        }
        return candidate
    }

    /** True when [dirName] is what [notebookDirName] would give for [title], numbered or not. */
    fun dirFitsTitle(dirName: String, title: String): Boolean {
        if (!dirName.endsWith(NOTEBOOK_SUFFIX)) return false
        val stem = dirName.removeSuffix(NOTEBOOK_SUFFIX)
        val base = cleanTitle(title)
        return stem == base || Regex(Regex.escape(base) + """ \(\d+\)""").matches(stem)
    }

    /** A title made safe to use as a file name on every system the folder may be synced to. */
    fun cleanTitle(title: String): String {
        val cleaned = buildString {
            for (c in title) {
                append(if (c.isISOControl() || c in "/\\:*?\"<>|") ' ' else c)
            }
        }.replace(Regex("\\s+"), " ").trim().trimStart('.').trimEnd('.', ' ').take(MAX_TITLE_CHARS).trim()
        return cleaned.ifEmpty { "Untitled" }
    }

    /** A name that can be used as one step of a path: never empty, a dot step or a separator. */
    fun isSafeName(name: String): Boolean =
        name.isNotEmpty() && name != "." && name != ".." && '/' !in name && '\\' !in name && '\u0000' !in name
}
