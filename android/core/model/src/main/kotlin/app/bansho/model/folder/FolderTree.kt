package app.bansho.model.folder

import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** One name in a directory of a [FolderTree]. */
data class TreeEntry(
    val name: String,
    val directory: Boolean,
    /** Last change, in milliseconds since 1970, or 0 when the store does not say. */
    val modified: Long,
    val size: Long,
)

/**
 * The linked folder as the code sees it: names under one root, reached by a
 * path of names. The app reaches it through Android's document provider, the
 * desktop through the file system; the format code works the same on both.
 *
 * Every call does its own input and output, so call from a background thread.
 */
interface FolderTree {
    /** What is in the directory at [path]: an empty list when it is not there. */
    fun list(path: List<String>): List<TreeEntry>

    /** The bytes of the file at [path], or null when there is no such file. */
    fun read(path: List<String>): ByteArray?

    /** Writes the file at [path], replacing what was there and making the directories above it. */
    fun write(path: List<String>, bytes: ByteArray)

    /** Writes a copy of [source] at [path], as [write] does. Large files are streamed, not held in memory. */
    fun copyFrom(path: List<String>, source: File) {
        write(path, source.readBytes())
    }

    /** Removes the file or directory at [path], with everything in it. False when nothing was there. */
    fun delete(path: List<String>): Boolean

    /** Gives the file or directory at [path] a new name in the same directory. False when it could not. */
    fun rename(path: List<String>, newName: String): Boolean
}

/**
 * A [FolderTree] on the file system. A file is written beside its final name
 * and moved into place, so a reader never sees half of it, and the temporary
 * name starts with a dot, which every reader of a linked folder skips.
 */
class FileTree(val root: File) : FolderTree {
    override fun list(path: List<String>): List<TreeEntry> {
        val dir = resolve(path)
        val children = dir.listFiles() ?: return emptyList()
        return children
            .filter { !it.name.startsWith(".") }
            .map { TreeEntry(it.name, it.isDirectory, it.lastModified(), if (it.isFile) it.length() else 0L) }
            .sortedBy { it.name }
    }

    override fun read(path: List<String>): ByteArray? {
        val file = resolve(path)
        if (!file.isFile) return null
        return try {
            file.readBytes()
        } catch (gone: IOException) {
            // Removed between the check and the read: the same as not there.
            null
        }
    }

    override fun write(path: List<String>, bytes: ByteArray) {
        place(path) { temp -> temp.writeBytes(bytes) }
    }

    override fun copyFrom(path: List<String>, source: File) {
        place(path) { temp -> source.copyTo(temp, overwrite = true) }
    }

    private fun place(path: List<String>, fill: (File) -> Unit) {
        val target = resolve(path)
        val dir = target.parentFile ?: throw IOException("no directory for ${path.joinToString("/")}")
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("could not make ${dir.path}")
        val temp = File(dir, ".${target.name}.${System.nanoTime()}.part")
        try {
            fill(temp)
            try {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (unsupported: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temp.delete()
        }
    }

    override fun delete(path: List<String>): Boolean {
        val file = resolve(path)
        if (!file.exists()) return false
        return file.deleteRecursively()
    }

    override fun rename(path: List<String>, newName: String): Boolean {
        val file = resolve(path)
        val target = File(file.parentFile, checkName(newName))
        if (!file.exists() || target.exists()) return false
        return file.renameTo(target)
    }

    private fun resolve(path: List<String>): File = path.fold(root) { dir, name -> File(dir, checkName(name)) }

    private fun checkName(name: String): String {
        require(FolderLayout.isSafeName(name)) { "not a usable name: $name" }
        return name
    }
}
