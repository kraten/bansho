package app.bansho.data.linked

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import app.bansho.model.folder.FolderTree
import app.bansho.model.folder.TreeEntry
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream

/**
 * A [FolderTree] in a folder the user picked, reached through Android's
 * document provider. The app holds no storage permission: only this folder,
 * which the user granted, is open to it.
 *
 * Providers name things by document id, not by path, so the ids of the paths
 * walked are remembered. When the folder changes under the app (a sync tool
 * removes a file) a remembered id can go stale; every call then forgets what
 * it knew and tries once more from the top.
 */
class DocumentTree(private val resolver: ContentResolver, private val treeUri: Uri) : FolderTree {
    private val rootId: String = DocumentsContract.getTreeDocumentId(treeUri)
    private val ids = HashMap<List<String>, String>()

    private class Child(val id: String, val name: String, val directory: Boolean, val modified: Long, val size: Long)

    override fun list(path: List<String>): List<TreeEntry> = retrying {
        val id = find(path) ?: return@retrying emptyList()
        children(path, id)
            .filter { !it.name.startsWith(".") }
            .map { TreeEntry(it.name, it.directory, it.modified, it.size) }
            .sortedBy { it.name }
    }

    override fun read(path: List<String>): ByteArray? = retrying {
        val id = find(path) ?: return@retrying null
        resolver.openInputStream(documentUri(id))?.use { it.readBytes() }
    }

    override fun write(path: List<String>, bytes: ByteArray) {
        retrying { output(path).use { it.write(bytes) } }
    }

    override fun copyFrom(path: List<String>, source: File) {
        retrying { output(path).use { out -> source.inputStream().use { it.copyTo(out) } } }
    }

    override fun delete(path: List<String>): Boolean = retrying {
        val id = find(path) ?: return@retrying false
        val gone = DocumentsContract.deleteDocument(resolver, documentUri(id))
        forget(path)
        gone
    }

    override fun rename(path: List<String>, newName: String): Boolean = retrying {
        val id = find(path) ?: return@retrying false
        val parentId = find(path.dropLast(1)) ?: return@retrying false
        if (children(path.dropLast(1), parentId).any { it.name == newName }) return@retrying false
        val renamed = DocumentsContract.renameDocument(resolver, documentUri(id), newName)
        forget(path)
        renamed != null
    }

    /** Opens the file at [path] for writing from its start, making it and its directories when needed. */
    private fun output(path: List<String>): OutputStream {
        val existing = find(path)
        val id = existing ?: create(directory(path.dropLast(1)), path.last(), mimeOf(path.last()), path)
        val uri = documentUri(id)
        return try {
            resolver.openOutputStream(uri, "wt")
        } catch (unsupported: IllegalArgumentException) {
            // Not every provider knows "truncate"; a plain write replaces the file on those.
            resolver.openOutputStream(uri, "w")
        } ?: throw IOException("could not write ${path.joinToString("/")}")
    }

    /** The id of the directory at [path], made if it is not there. */
    private fun directory(path: List<String>): String {
        if (path.isEmpty()) return rootId
        find(path)?.let { return it }
        val parent = directory(path.dropLast(1))
        return create(parent, path.last(), Document.MIME_TYPE_DIR, path)
    }

    private fun create(parentId: String, name: String, mime: String, path: List<String>): String {
        val made = DocumentsContract.createDocument(resolver, documentUri(parentId), mime, name)
            ?: throw IOException("could not make ${path.joinToString("/")}")
        val id = DocumentsContract.getDocumentId(made)
        ids[path] = id
        return id
    }

    /** The document id at [path], or null when there is nothing there. */
    private fun find(path: List<String>): String? {
        if (path.isEmpty()) return rootId
        ids[path]?.let { return it }
        val parentPath = path.dropLast(1)
        val parent = find(parentPath) ?: return null
        children(parentPath, parent)
        return ids[path]
    }

    /** What is in a directory, remembering the id of each name in it. */
    private fun children(path: List<String>, id: String): List<Child> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, id)
        val found = ArrayList<Child>()
        resolver.query(uri, PROJECTION, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val childId = cursor.getString(0) ?: continue
                val name = cursor.getString(1) ?: continue
                val mime = cursor.getString(2)
                val modified = if (cursor.isNull(3)) 0L else cursor.getLong(3)
                val size = if (cursor.isNull(4)) 0L else cursor.getLong(4)
                found += Child(childId, name, mime == Document.MIME_TYPE_DIR, modified, size)
            }
        }
        // What was remembered under this directory may be out of date; what was just read is not.
        ids.keys.removeAll { it.size == path.size + 1 && it.subList(0, path.size) == path }
        for (child in found) ids[path + child.name] = child.id
        return found
    }

    private fun forget(path: List<String>) {
        ids.keys.removeAll { it.size >= path.size && it.subList(0, path.size) == path }
    }

    private fun documentUri(id: String): Uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, id)

    /** Runs [block]; if a remembered id had gone stale, forgets everything and runs it once more. */
    private fun <T> retrying(block: () -> T): T = try {
        block()
    } catch (stale: FileNotFoundException) {
        ids.clear()
        block()
    } catch (stale: IllegalArgumentException) {
        ids.clear()
        block()
    }

    private fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "json" -> "application/json"
        "txt" -> "text/plain"
        "pdf" -> "application/pdf"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        else -> "application/octet-stream"
    }

    private companion object {
        val PROJECTION = arrayOf(
            Document.COLUMN_DOCUMENT_ID,
            Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE,
            Document.COLUMN_LAST_MODIFIED,
            Document.COLUMN_SIZE,
        )
    }
}
