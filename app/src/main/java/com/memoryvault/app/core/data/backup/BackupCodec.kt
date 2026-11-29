package com.memoryvault.app.core.data.backup

import com.google.crypto.tink.subtle.AesGcmHkdfStreaming
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** One saved item as it is written to a backup: what is known about it, and its original file. */
data class BackupItem(
    val id: String,
    val filename: String,
    val title: String,
    val mimeType: String,
    val tags: List<String>,
    val userNote: String,
    val ocrText: String,
    val extractedText: String,
    val capturedDate: Long,
    val uploadDate: Long,
    val origin: String,
    val type: String,
    /** The original file. Read back one item at a time; when writing it may be left empty and supplied by `contentOf`. */
    val content: ByteArray = ByteArray(0),
)

/** The backup cannot be read: the wrong passphrase, a damaged or cut file, or a file made by a newer version. */
class BackupException(val reason: Reason, message: String, cause: Throwable? = null) : IOException(message, cause) {
    enum class Reason { NOT_A_BACKUP, NEWER_VERSION, WRONG_PASSPHRASE_OR_DAMAGED, TRUNCATED }
}

/**
 * The file format of "Export vault": everything needed to rebuild the saved items on another phone, protected by a
 * passphrase the person chooses.
 *
 *   header   "MVBK", version (1 byte), salt (16 bytes), PBKDF2 iterations (4 bytes)
 *   body     AES-256-GCM in 4 KB segments (Tink streaming AEAD), keyed from the passphrase with PBKDF2-HMAC-SHA256 and
 *            bound to the header, holding a ZIP of: manifest.json first (the items' details), then files/<id> for each
 *
 * The search vectors are not in the backup: they are made again on the new phone from the text, by the model it uses.
 * A wrong passphrase and a damaged file look the same from outside (the authentication of the first segment fails), which
 * is what an attacker should learn too.
 */
object BackupCodec {

    private val MAGIC = "MVBK".toByteArray(Charsets.US_ASCII)
    const val VERSION = 1
    const val SALT_BYTES = 16

    /** OWASP's 2023 figure for PBKDF2-HMAC-SHA256. Slow on purpose (about half a second on a phone). */
    const val DEFAULT_ITERATIONS = 600_000
    private const val KEY_BYTES = 32
    private const val SEGMENT_BYTES = 4096

    /** The most items one backup may hold; a manifest bigger than this is refused rather than read into memory. */
    const val MAX_ITEMS = 100_000

    /**
     * [contentOf] gives an item's file when its turn comes, so a vault is written one file at a time and never held in
     * memory whole (the items then carry no content themselves). An item it gives null for has no file in the backup,
     * and is passed over when the backup is read.
     */
    fun write(
        out: OutputStream,
        passphrase: CharArray,
        items: Sequence<BackupItem>,
        iterations: Int = DEFAULT_ITERATIONS,
        contentOf: (BackupItem) -> ByteArray? = { it.content },
    ) {
        require(passphrase.isNotEmpty()) { "A backup needs a passphrase" }
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val header = header(salt, iterations)
        out.write(header)
        val streaming = streaming(passphrase, salt, iterations)
        streaming.newEncryptingStream(out, header).use { encrypted ->
            ZipOutputStream(encrypted).use { zip ->
                // Items are written to the archive first; the manifest has to come first in it, so it is built from the list.
                val list = items.toList()
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write(manifest(list).toString().toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                for (item in list) {
                    val content = contentOf(item) ?: continue
                    zip.putNextEntry(ZipEntry("files/${item.id}"))
                    zip.write(content)
                    zip.closeEntry()
                }
            }
        }
    }

    /**
     * Reads a backup, calling [onItem] for each item in turn, so a big vault is never held in memory whole. Throws
     * [BackupException] if the file is not a backup, is from a newer version, or cannot be decrypted or is cut short.
     */
    fun read(input: InputStream, passphrase: CharArray, onItem: (BackupItem) -> Unit): Int {
        val data = DataInputStream(input)
        val magic = ByteArray(MAGIC.size)
        try {
            data.readFully(magic)
        } catch (e: EOFException) {
            throw BackupException(BackupException.Reason.NOT_A_BACKUP, "The file is too short to be a backup", e)
        }
        if (!magic.contentEquals(MAGIC)) throw BackupException(BackupException.Reason.NOT_A_BACKUP, "Not a MemoryVault backup")
        val version = data.read()
        if (version > VERSION) throw BackupException(BackupException.Reason.NEWER_VERSION, "Made by a newer version of the app (format $version)")
        if (version < 1) throw BackupException(BackupException.Reason.NOT_A_BACKUP, "Unknown format $version")
        val salt = ByteArray(SALT_BYTES)
        val iterations: Int
        try {
            data.readFully(salt)
            iterations = data.readInt()
        } catch (e: EOFException) {
            throw BackupException(BackupException.Reason.TRUNCATED, "The file ends inside its header", e)
        }
        if (iterations !in 1_000..10_000_000) throw BackupException(BackupException.Reason.NOT_A_BACKUP, "Implausible key settings")

        val streaming = streaming(passphrase, salt, iterations)
        var count = 0
        try {
            streaming.newDecryptingStream(data, header(salt, iterations, version)).use { decrypted ->
                ZipInputStream(decrypted).use { zip ->
                    val entry = zip.nextEntry ?: throw BackupException(BackupException.Reason.TRUNCATED, "The backup holds nothing")
                    if (entry.name != "manifest.json") throw BackupException(BackupException.Reason.NOT_A_BACKUP, "The manifest is missing")
                    val items = parseManifest(zip.readBytesCapped(MAX_MANIFEST_BYTES))
                    val byId = items.associateBy { it.id }
                    while (true) {
                        val file = zip.nextEntry ?: break
                        val id = file.name.removePrefix("files/")
                        val meta = byId[id] ?: continue
                        onItem(meta.copy(content = zip.readBytesCapped(MAX_ITEM_BYTES)))
                        count++
                    }
                }
            }
        } catch (e: BackupException) {
            throw e
        } catch (e: GeneralSecurityException) {
            throw BackupException(BackupException.Reason.WRONG_PASSPHRASE_OR_DAMAGED, "Wrong passphrase, or the file is damaged", e)
        } catch (e: IOException) {
            // The streaming primitive reports a failed check as an IOException wrapping a GeneralSecurityException.
            val cause = generateSequence<Throwable>(e) { it.cause }.firstOrNull { it is GeneralSecurityException }
            val truncated = e.message.orEmpty().contains("truncated", ignoreCase = true) || e is EOFException
            throw when {
                cause != null -> BackupException(BackupException.Reason.WRONG_PASSPHRASE_OR_DAMAGED, "Wrong passphrase, or the file is damaged", e)
                truncated -> BackupException(BackupException.Reason.TRUNCATED, "The file is cut short", e)
                else -> BackupException(BackupException.Reason.WRONG_PASSPHRASE_OR_DAMAGED, "The file could not be read", e)
            }
        }
        return count
    }

    // ---- details ----

    private fun header(salt: ByteArray, iterations: Int, version: Int = VERSION): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use {
            it.write(MAGIC)
            it.write(version)
            it.write(salt)
            it.writeInt(iterations)
        }
        return bytes.toByteArray()
    }

    private fun streaming(passphrase: CharArray, salt: ByteArray, iterations: Int): AesGcmHkdfStreaming {
        val spec = PBEKeySpec(passphrase, salt, iterations, KEY_BYTES * 8)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return AesGcmHkdfStreaming(key, "HmacSha256", KEY_BYTES, SEGMENT_BYTES, 0)
    }

    private fun manifest(items: List<BackupItem>): JSONObject = JSONObject()
        .put("version", VERSION)
        .put(
            "items",
            JSONArray().also { array ->
                items.forEach {
                    array.put(
                        JSONObject()
                            .put("id", it.id).put("filename", it.filename).put("title", it.title).put("mimeType", it.mimeType)
                            .put("tags", JSONArray(it.tags)).put("userNote", it.userNote).put("ocrText", it.ocrText)
                            .put("extractedText", it.extractedText).put("capturedDate", it.capturedDate).put("uploadDate", it.uploadDate)
                            .put("origin", it.origin).put("type", it.type),
                    )
                }
            },
        )

    private fun parseManifest(bytes: ByteArray): List<BackupItem> {
        val root = try {
            JSONObject(String(bytes, Charsets.UTF_8))
        } catch (e: Exception) {
            throw BackupException(BackupException.Reason.NOT_A_BACKUP, "The manifest cannot be read", e)
        }
        val array = root.optJSONArray("items") ?: throw BackupException(BackupException.Reason.NOT_A_BACKUP, "The manifest holds no items")
        if (array.length() > MAX_ITEMS) throw BackupException(BackupException.Reason.NOT_A_BACKUP, "Too many items")
        return (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            BackupItem(
                id = o.getString("id"), filename = o.getString("filename"), title = o.optString("title"), mimeType = o.optString("mimeType"),
                tags = o.optJSONArray("tags")?.let { t -> (0 until t.length()).map { t.getString(it) } }.orEmpty(),
                userNote = o.optString("userNote"), ocrText = o.optString("ocrText"), extractedText = o.optString("extractedText"),
                capturedDate = o.optLong("capturedDate"), uploadDate = o.optLong("uploadDate"),
                origin = o.optString("origin", "CAPTURED"), type = o.optString("type", "OTHER"), content = ByteArray(0),
            )
        }
    }

    private const val MAX_MANIFEST_BYTES = 64L * 1024 * 1024

    /** One file in a backup is at most what the app accepts when adding a file, with some room. */
    private const val MAX_ITEM_BYTES = com.memoryvault.app.core.common.util.FileLimits.MAX_FILE_BYTES + 1024 * 1024

    private fun InputStream.readBytesCapped(limit: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0L
        while (true) {
            val n = read(buffer)
            if (n < 0) break
            total += n
            if (total > limit) throw BackupException(BackupException.Reason.NOT_A_BACKUP, "The manifest is too big")
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }
}
