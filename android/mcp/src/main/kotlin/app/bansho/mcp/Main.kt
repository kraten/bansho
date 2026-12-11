package app.bansho.mcp

import app.bansho.model.folder.FileTree
import java.io.File
import java.io.OutputStreamWriter
import kotlin.system.exitProcess

/**
 * Starts the connector on the folder Bansho is linked to:
 *
 * ```
 * bansho-mcp --folder /path/to/the/linked/folder
 * ```
 *
 * The folder can also be given as the BANSHO_FOLDER environment variable.
 */
fun main(args: Array<String>) {
    val folder = folderFrom(args) ?: System.getenv("BANSHO_FOLDER")?.takeIf { it.isNotBlank() }
    if (folder == null || args.contains("--help")) {
        System.err.println(
            """
            Usage: bansho-mcp --folder <folder>

            <folder> is the folder Bansho on your tablet is linked to (its library menu, Linked folder),
            as it is synced to this computer. The folder can also be set in BANSHO_FOLDER.
            """.trimIndent(),
        )
        exitProcess(if (args.contains("--help")) 0 else 2)
    }
    val root = File(folder).absoluteFile
    if (!root.isDirectory) System.err.println("bansho-mcp: ${root.path} is not a folder yet; tools will say so until it is.")
    System.err.println("bansho-mcp ${Server.VERSION}: notebooks in ${root.path}")
    val server = Server(Tools(Notes(FileTree(root))))
    server.serve(System.`in`.bufferedReader(Charsets.UTF_8), OutputStreamWriter(System.out, Charsets.UTF_8))
}

private fun folderFrom(args: Array<String>): String? {
    val at = args.indexOf("--folder")
    if (at >= 0) return args.getOrNull(at + 1)
    return args.firstOrNull { it.startsWith("--folder=") }?.substringAfter("=")
}
