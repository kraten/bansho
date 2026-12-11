package app.bansho.model.sync

import app.bansho.model.Ids
import app.bansho.model.folder.FolderFormat
import app.bansho.model.folder.MalformedFolderFileException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** A sync store this version of Bansho must not write to: encrypted, say, or from a newer version. */
class UnsupportedStoreException(message: String) : IOException(message)

/**
 * Where each file of a sync store lives. See `docs/spec/sync-format.md`.
 *
 * The store is a flat set of names; `/` only groups them.
 */
object SyncLayout {
    const val STORE = "store.json"
    private const val DEVICES = "devices/"
    private const val LOG = "log/"
    private const val SNAPSHOT = "snapshot/"
    private const val BLOBS = "blobs/"
    const val MANIFEST = "manifest.json"

    fun devicePath(device: String): String = "$DEVICES$device.json"

    fun logPath(device: String, sequence: Long): String = "$LOG$device/${sequence.toString().padStart(12, '0')}.json.gz"

    fun blobPath(hash: String): String = "$BLOBS$hash"

    /** A snapshot's directory name: its stamp, so snapshots sort in the order they were taken, and its writer. */
    fun snapshotName(stamp: Long, device: String): String = "${stamp.toString().padStart(20, '0')}-$device"

    fun manifestPath(snapshot: String): String = "$SNAPSHOT$snapshot/$MANIFEST"

    fun partPath(snapshot: String, part: String): String = "$SNAPSHOT$snapshot/$part"

    fun partName(index: Int): String = "${(index + 1).toString().padStart(4, '0')}.json.gz"

    /** One set of changes in a device's log. */
    data class LogName(val device: String, val sequence: Long)

    /** A file in a snapshot's directory. */
    data class SnapshotFile(val snapshot: String, val stamp: Long, val device: String, val file: String)

    /** Which device's log, and which set in it, [name] is; null for any other name. */
    fun parseLog(name: String): LogName? {
        if (!name.startsWith(LOG) || !name.endsWith(".json.gz")) return null
        val rest = name.substring(LOG.length, name.length - ".json.gz".length)
        val slash = rest.indexOf('/')
        if (slash != DEVICE_LENGTH) return null
        val device = rest.substring(0, slash).takeIf(Ids::isValid) ?: return null
        val digits = rest.substring(slash + 1)
        if (digits.length != 12 || !digits.all { it in '0'..'9' }) return null
        val sequence = digits.toLong().takeIf { it > 0L } ?: return null
        return LogName(device, sequence)
    }

    fun parseSnapshot(name: String): SnapshotFile? {
        if (!name.startsWith(SNAPSHOT)) return null
        val rest = name.substring(SNAPSHOT.length)
        val slash = rest.indexOf('/')
        if (slash < 0) return null
        val snapshot = rest.substring(0, slash)
        val file = rest.substring(slash + 1)
        if (file.isEmpty() || '/' in file) return null
        val dash = snapshot.indexOf('-')
        if (dash != 20) return null
        val digits = snapshot.substring(0, dash)
        if (!digits.all { it in '0'..'9' }) return null
        val device = snapshot.substring(dash + 1).takeIf(Ids::isValid) ?: return null
        return SnapshotFile(snapshot, digits.toLong(), device, file)
    }

    /** The hash a stored file is kept under, or null when [name] is not one. */
    fun parseBlob(name: String): String? {
        if (!name.startsWith(BLOBS)) return null
        val hash = name.substring(BLOBS.length)
        return hash.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
    }

    /** The device a note is about, or null when [name] is not a device's note. */
    fun parseDevice(name: String): String? {
        if (!name.startsWith(DEVICES) || !name.endsWith(".json")) return null
        return name.substring(DEVICES.length, name.length - ".json".length).takeIf(Ids::isValid)
    }

    private const val DEVICE_LENGTH = 36
}

/**
 * The files of a sync store other than its stored pictures and PDFs. Sets of
 * changes are [FolderFormat.Changes], compressed. See `docs/spec/sync-format.md`.
 */
object SyncFormat {
    const val KIND_STORE = "store"
    const val KIND_DEVICE = "device"
    const val KIND_SNAPSHOT = "snapshot"

    /** No encryption: the only kind this version reads and writes. */
    const val ENCRYPTION_NONE = "none"

    /** Largest a compressed file may grow when opened, so a damaged or hostile one cannot fill the memory. */
    const val MAX_UNPACKED_BYTES = 256L * 1024 * 1024

    /**
     * What one device says about itself.
     *
     * @property seen when it last synced, in Unix milliseconds.
     * @property wrote the last set of changes it wrote.
     * @property read for each other device, the last set of changes it has brought in.
     */
    data class DeviceNote(
        val id: String,
        val name: String,
        val platform: String,
        val app: String,
        val seen: Long,
        val wrote: Long,
        val read: Map<String, Long>,
    )

    /**
     * A finished snapshot.
     *
     * @property app the version code of the app that wrote it.
     * @property covers for each device, the set of changes up to which the snapshot holds its changes.
     * @property parts the names of its part files, in its directory.
     */
    data class Manifest(
        val device: String,
        val stamp: Long,
        val app: Int,
        val covers: Map<String, Long>,
        val parts: List<String>,
    )

    fun encodeStore(): ByteArray = FolderFormat.document(KIND_STORE) {
        put("encryption", ENCRYPTION_NONE)
    }

    /** Throws when the store is one this version must leave alone. */
    fun checkStore(bytes: ByteArray) {
        val root = try {
            FolderFormat.open(bytes, KIND_STORE)
        } catch (unreadable: MalformedFolderFileException) {
            throw UnsupportedStoreException(unreadable.message ?: "unreadable store")
        }
        val encryption = (root["encryption"] as? JsonPrimitive)?.content ?: ENCRYPTION_NONE
        if (encryption != ENCRYPTION_NONE) throw UnsupportedStoreException("the store is encrypted ($encryption)")
    }

    fun encodeDevice(note: DeviceNote): ByteArray = FolderFormat.document(KIND_DEVICE) {
        put("id", note.id)
        put("name", note.name)
        put("platform", note.platform)
        put("app", note.app)
        put("seen", note.seen)
        put("wrote", note.wrote)
        put("read", JsonObject(note.read.mapValues { JsonPrimitive(it.value) }))
    }

    fun decodeDevice(bytes: ByteArray): DeviceNote {
        val root = FolderFormat.open(bytes, KIND_DEVICE)
        return DeviceNote(
            id = root.text("id")?.takeIf(Ids::isValid) ?: throw MalformedFolderFileException("no device id"),
            name = root.text("name").orEmpty().take(MAX_NAME),
            platform = root.text("platform").orEmpty().take(MAX_NAME),
            app = root.text("app").orEmpty().take(MAX_NAME),
            seen = root.number("seen") ?: 0L,
            wrote = root.number("wrote") ?: 0L,
            read = root.sequences("read"),
        )
    }

    fun encodeManifest(manifest: Manifest): ByteArray = FolderFormat.document(KIND_SNAPSHOT) {
        put("device", manifest.device)
        put("stamp", manifest.stamp.toString())
        put("app", manifest.app)
        put("covers", JsonObject(manifest.covers.mapValues { JsonPrimitive(it.value) }))
        put("parts", JsonArray(manifest.parts.map(::JsonPrimitive)))
    }

    fun decodeManifest(bytes: ByteArray): Manifest {
        val root = FolderFormat.open(bytes, KIND_SNAPSHOT)
        val parts = (root["parts"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
        if (parts.any { it.isEmpty() || '/' in it }) throw MalformedFolderFileException("a part name is not a file name")
        return Manifest(
            device = root.text("device")?.takeIf(Ids::isValid) ?: throw MalformedFolderFileException("no device"),
            stamp = (root["stamp"] as? JsonPrimitive)?.content?.toLongOrNull() ?: throw MalformedFolderFileException("no stamp"),
            app = (root["app"] as? JsonPrimitive)?.intOrNull ?: 0,
            covers = root.sequences("covers"),
            parts = parts,
        )
    }

    /** A set of changes as a sync store keeps it: compact JSON, compressed. */
    fun encodeChanges(changes: FolderFormat.Changes): ByteArray = gzip(FolderFormat.encodeChanges(changes, compact = true))

    fun decodeChanges(bytes: ByteArray): FolderFormat.Changes = FolderFormat.decodeChanges(gunzip(bytes))

    fun gzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(bytes.size / 4 + 64)
        GZIPOutputStream(out).use { it.write(bytes) }
        return out.toByteArray()
    }

    /** Opens compressed bytes, refusing anything that would open larger than [MAX_UNPACKED_BYTES]. */
    fun gunzip(bytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(bytes.size * 4)
        try {
            GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_UNPACKED_BYTES) throw MalformedFolderFileException("the file opens too large")
                    out.write(buffer, 0, read)
                }
            }
        } catch (broken: IOException) {
            throw MalformedFolderFileException("not a compressed file: ${broken.message}")
        }
        return out.toByteArray()
    }

    private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonObject.number(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull

    /** A map of device id to sequence, skipping anything that is not one. */
    private fun JsonObject.sequences(key: String): Map<String, Long> {
        val obj = this[key] as? JsonObject ?: return emptyMap()
        val out = HashMap<String, Long>()
        for ((device, value) in obj) {
            if (!Ids.isValid(device)) continue
            val sequence = (value as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0L } ?: continue
            out[device] = sequence
        }
        return out
    }

    private const val MAX_NAME = 200
}
