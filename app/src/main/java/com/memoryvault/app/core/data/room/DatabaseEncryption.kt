package com.memoryvault.app.core.data.room

import android.content.Context
import android.util.Log
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.io.File
import java.io.RandomAccessFile

/**
 * Encryption of the database file with SQLCipher (AES-256). The saved items' text, notes and search
 * vectors live in this file, so without it anyone who could copy the file could read them.
 */
object DatabaseEncryption {

    private const val TAG = "DatabaseEncryption"
    private const val ENCRYPTING = ".encrypting"
    private const val PLAINTEXT_ASIDE = ".plaintext"
    private val PLAIN_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    private val IGNORE_ERRORS = net.zetetic.database.DatabaseErrorHandler { _, _ -> }

    @Volatile
    private var loaded = false

    /** Loads the native library once. Must run before any SQLCipher call. */
    fun load() {
        if (loaded) return
        synchronized(this) {
            if (!loaded) {
                System.loadLibrary("sqlcipher")
                loaded = true
            }
        }
    }

    /** True when [file] starts with the header every unencrypted SQLite file has. An encrypted file looks like random bytes. */
    fun isPlaintext(file: File): Boolean {
        if (!file.exists() || file.length() < PLAIN_HEADER.size) return false
        val head = ByteArray(PLAIN_HEADER.size)
        file.inputStream().use { if (it.read(head) < head.size) return false }
        return head.contentEquals(PLAIN_HEADER)
    }

    /**
     * Opens the file to read its stored version number, with the key; null if it cannot be opened
     * with that key. The do-nothing error handler matters: a look at the version must never delete
     * or rename the file.
     */
    fun storedVersion(file: File, passphrase: ByteArray): Int? = try {
        load()
        SQLiteDatabase.openDatabase(file.path, passphrase, null, SQLiteDatabase.OPEN_READONLY, IGNORE_ERRORS, null).use { it.version }
    } catch (e: Exception) {
        Log.w(TAG, "Could not read the encrypted database version", e)
        null
    }

    /**
     * Turns an existing unencrypted database into an encrypted one in place. The data is exported
     * into a new file, which is checked (it must open with the key and hold the same number of rows
     * in every table) before it takes the place of the unencrypted file, which is then overwritten with zeros and removed
     * (see [replacePlaintext]). Does nothing when the file is missing or already encrypted. If anything goes wrong, the
     * original is left as it was.
     */
    fun encryptIfPlaintext(context: Context, name: String, passphrase: ByteArray) {
        val file = context.getDatabasePath(name)
        if (!isPlaintext(file)) return
        load()
        val target = File(file.path + ENCRYPTING)
        listOf("", "-wal", "-shm", "-journal").forEach { File(target.path + it).delete() }
        // The attached file is opened with the flags of the main connection, which cannot create a file.
        check(target.createNewFile()) { "The new file could not be created" }
        val attach = attachSql(target.path, passphrase)
        val counts: Map<String, Long>
        val version: Int
        SQLiteDatabase.openDatabase(file.path, "", null, SQLiteDatabase.OPEN_READWRITE, null, null).use { plain ->
            version = plain.version
            counts = rowCounts(plain)
            plain.rawExecSQL(attach)
            plain.rawExecSQL("SELECT sqlcipher_export('encrypted')")
            plain.rawExecSQL("DETACH DATABASE encrypted")
        }
        SQLiteDatabase.openDatabase(target.path, passphrase, null, SQLiteDatabase.OPEN_READWRITE, null, null).use { it.version = version }
        val copied = SQLiteDatabase.openDatabase(target.path, passphrase, null, SQLiteDatabase.OPEN_READONLY, null, null).use { enc ->
            check(enc.version == version) { "The encrypted copy has the wrong version" }
            rowCounts(enc)
        }
        check(copied == counts) { "The encrypted copy does not hold the same rows" }

        replacePlaintext(file, target)
        Log.i(TAG, "The database is now encrypted")
    }

    /**
     * Puts the checked, encrypted [target] where the unencrypted [file] is. The unencrypted file is first renamed and is
     * destroyed only once the encrypted one is in place, so that a process stopped at any point leaves a complete copy
     * under a name [recoverInterrupted] knows.
     */
    internal fun replacePlaintext(file: File, target: File) {
        val aside = File(file.path + PLAINTEXT_ASIDE)
        check(file.renameTo(aside)) { "The unencrypted file could not be moved aside" }
        // These belong to the unencrypted file, and must be gone before another file takes its name.
        listOf("-wal", "-shm", "-journal").forEach { File(file.path + it).delete() }
        if (!target.renameTo(file)) {
            aside.renameTo(file)
            error("The encrypted file could not be put in place")
        }
        wipe(aside)
    }

    /**
     * Finishes or undoes a conversion that the process did not survive. Must run before anything looks for the database
     * or its key: while the file is missing, both would take this for a new install and start empty.
     */
    fun recoverInterrupted(context: Context, name: String) {
        val file = context.getDatabasePath(name)
        val aside = File(file.path + PLAINTEXT_ASIDE)
        // Earlier versions removed the unencrypted file before renaming the checked copy, which could leave only the copy.
        val copy = File(file.path + ENCRYPTING)
        when {
            file.exists() -> if (aside.exists()) wipe(aside)
            aside.exists() -> check(aside.renameTo(file)) { "The database could not be put back" }
            copy.exists() && copy.length() > 0 -> check(copy.renameTo(file)) { "The encrypted database could not be put in place" }
        }
    }

    private fun wipe(file: File) {
        overwriteWithZeros(file)
        if (!file.delete()) Log.w(TAG, "An unencrypted copy of the database could not be removed")
    }

    /**
     * The statement that attaches the new encrypted file with its key. A passphrase goes in single quotes and must not
     * hold a quote itself; a raw key (x'<64 hex digits>') goes in double quotes, because the single quotes are part of it.
     */
    internal fun attachSql(targetPath: String, passphrase: ByteArray): String {
        val key = String(passphrase, Charsets.US_ASCII)
        require('\'' !in targetPath) { "The file path must not contain a quote" }
        return if (DatabaseKey.isRawForm(passphrase)) {
            "ATTACH DATABASE '$targetPath' AS encrypted KEY \"$key\""
        } else {
            require(key.none { it == '\'' || it == '"' }) { "The key must not contain a quote" }
            "ATTACH DATABASE '$targetPath' AS encrypted KEY '$key'"
        }
    }

    internal fun rowCounts(db: SQLiteDatabase): Map<String, Long> {
        val tables = db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' ORDER BY name", arrayOf<String>()).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }
        return tables.associateWith { table ->
            db.rawQuery("SELECT COUNT(*) FROM `$table`", arrayOf<String>()).use { c -> c.moveToFirst(); c.getLong(0) }
        }
    }

    private fun overwriteWithZeros(file: File) {
        runCatching {
            RandomAccessFile(file, "rw").use { raf ->
                val zeros = ByteArray(64 * 1024)
                var left = raf.length()
                raf.seek(0)
                while (left > 0) {
                    val n = minOf(left, zeros.size.toLong()).toInt()
                    raf.write(zeros, 0, n)
                    left -= n
                }
                raf.fd.sync()
            }
        }
    }
}
