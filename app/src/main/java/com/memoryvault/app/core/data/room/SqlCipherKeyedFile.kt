package com.memoryvault.app.core.data.room

import android.content.Context
import android.util.Log
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.io.File

/** [KeyedDatabaseFile] for the app's SQLCipher database. */
open class SqlCipherKeyedFile(private val context: Context, private val name: String) : KeyedDatabaseFile {

    private val file: File get() = context.getDatabasePath(name)
    private val backupFolder: File get() = File(file.parentFile, BACKUP_DIRECTORY)

    // A look at the file must never delete or rename it, which the default error handler would do for a file it cannot open.
    private val ignoreErrors = net.zetetic.database.DatabaseErrorHandler { _, _ -> }

    override fun exists() = file.exists() && file.length() > 0

    override fun opensWith(passphrase: ByteArray): Boolean = try {
        DatabaseEncryption.load()
        SQLiteDatabase.openDatabase(file.path, passphrase, null, SQLiteDatabase.OPEN_READONLY, ignoreErrors, null).use { db ->
            db.rawQuery("SELECT COUNT(*) FROM sqlite_master", arrayOf<String>()).use { it.moveToFirst() }
        }
    } catch (e: Exception) {
        false
    }

    override fun fingerprint(passphrase: ByteArray): String? = try {
        DatabaseEncryption.load()
        SQLiteDatabase.openDatabase(file.path, passphrase, null, SQLiteDatabase.OPEN_READONLY, ignoreErrors, null).use { db ->
            // Returns one row per problem found, and none when the file is sound.
            val problems = db.rawQuery("PRAGMA cipher_integrity_check", arrayOf<String>()).use { it.count }
            if (problems > 0) null else "version=${db.version};" + DatabaseEncryption.rowCounts(db).entries.joinToString(",") { "${it.key}=${it.value}" }
        }
    } catch (e: Exception) {
        Log.w(TAG, "Could not read the database to compare it", e)
        null
    }

    override fun rekey(from: ByteArray, to: ByteArray) {
        DatabaseEncryption.load()
        require(DatabaseKey.isRawForm(to)) { "The new key must be a raw key" }
        SQLiteDatabase.openDatabase(file.path, from, null, SQLiteDatabase.OPEN_READWRITE, ignoreErrors, null).use { db ->
            // Everything that is still in the write-ahead log goes into the main file first.
            db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", arrayOf<String>()).use { it.moveToFirst() }
            db.rawExecSQL("PRAGMA rekey = \"" + String(to, Charsets.US_ASCII) + "\"")
        }
    }

    override fun backup() {
        deleteBackup()
        backupFolder.mkdirs()
        for (suffix in SUFFIXES) {
            val source = File(file.path + suffix)
            if (source.exists()) source.copyTo(File(backupFolder, name + suffix), overwrite = true)
        }
        check(File(backupFolder, name).length() == file.length()) { "The copy of the database is incomplete" }
    }

    override fun restoreBackup() {
        val saved = File(backupFolder, name)
        check(saved.exists()) { "There is no copy of the database to put back" }
        SUFFIXES.forEach { File(file.path + it).delete() }
        for (suffix in SUFFIXES) {
            val source = File(backupFolder, name + suffix)
            if (source.exists()) source.copyTo(File(file.path + suffix), overwrite = true)
        }
    }

    override fun deleteBackup() {
        backupFolder.listFiles()?.forEach { it.delete() }
        backupFolder.delete()
    }

    override fun setAsideRelatedFiles() {
        val recovery = context.getDatabasePath(MemoryVaultDatabase.RECOVERY_DATABASE_NAME)
        if (recovery.exists()) CorruptFiles.setAside(recovery.path)
        // A copy made before a schema upgrade is keyed with the old passphrase and could not be used any more.
        DatabaseSafety.discardSnapshot(context, name)
    }

    companion object {
        internal const val BACKUP_DIRECTORY = "pre-rekey"
        private const val TAG = "SqlCipherKeyedFile"
        private val SUFFIXES = listOf("", "-wal", "-shm")
    }
}
