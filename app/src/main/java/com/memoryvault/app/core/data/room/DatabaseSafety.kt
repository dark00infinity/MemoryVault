package com.memoryvault.app.core.data.room

import android.content.Context
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import java.io.File

/**
 * Keeps the saved items safe across app updates.
 *
 * Before the first launch of a version whose database layout is newer than the file on disk, the
 * database is copied aside. If the upgrade then fails, the copy is put back, so the person's items
 * are exactly as they were and a fixed update can try again. Room never deletes data on a failed
 * upgrade (there is no destructive fallback), but without a copy a half-finished upgrade could still
 * leave the file unreadable.
 *
 * The copy is one generation only and is removed after the new version has started cleanly twice.
 */
object DatabaseSafety {

    private const val TAG = "DatabaseSafety"
    internal const val DIRECTORY = "pre-migration"
    private const val PREFS = "database_safety"
    private const val KEY_CLEAN_STARTS = "clean_starts_since_snapshot"
    private const val KEY_FAILURE = "last_upgrade_failure"
    private const val KEY_ACKNOWLEDGED = "acknowledged_copies"
    private const val CLEAN_STARTS_BEFORE_DELETE = 2

    /** The files that make up an SQLite database in WAL mode. */
    private val SUFFIXES = listOf("", "-wal", "-shm")

    /**
     * True when this run uses the recovery database or a temporary one instead of the person's own (the upgrade or the
     * key failed). Their items are untouched on disk, so nothing new is added while this is set: it would be saved
     * somewhere they cannot see it at the next normal start. Set while the database is opened, before any screen.
     */
    @Volatile
    var runningOnRecovery: Boolean = false

    /**
     * The copies of the database that were set aside as unreadable ("<name>.corrupt-<time>", see CorruptFiles) and that the
     * person has not yet been told about. While there is one and no database, the app does not start a new, empty vault by
     * itself: that would look like the loss of every item. The person chooses ([acknowledgeCopies]) and then it does.
     */
    fun unacknowledgedCopies(context: Context, name: String): List<File> {
        val acknowledged = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY_ACKNOWLEDGED, null).orEmpty()
        return context.getDatabasePath(name).parentFile?.listFiles().orEmpty()
            .filter { it.name.startsWith("$name.corrupt-") && it.name !in acknowledged }
    }

    /** The person chose to start a new vault; the copies stay on the phone (and go with "Delete all my data"). */
    fun acknowledgeCopies(context: Context, name: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val all = prefs.getStringSet(KEY_ACKNOWLEDGED, null).orEmpty() + unacknowledgedCopies(context, name).map { it.name }
        prefs.edit().putStringSet(KEY_ACKNOWLEDGED, all).commit()
        clearFailure(context)
    }

    /** What went wrong the last time an upgrade failed, or null. Shown to the person; kept until an upgrade works. */
    fun lastFailure(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_FAILURE, null)

    fun recordFailure(context: Context, reason: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_FAILURE, reason).commit()
    }

    fun clearFailure(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_FAILURE).commit()
    }

    /**
     * Copies the database aside when its stored version is older than [targetVersion]. Returns the
     * old version when a copy was made, otherwise null (no database yet, or already current).
     */
    fun snapshotIfUpgrading(
        context: Context,
        name: String,
        targetVersion: Int,
        versionReader: (File) -> Int? = ::storedVersion,
    ): Int? {
        val file = context.getDatabasePath(name)
        if (!file.exists()) return null
        val stored = versionReader(file) ?: return null
        if (stored >= targetVersion) return null
        val folder = snapshotFolder(context)
        folder.mkdirs()
        SUFFIXES.forEach { File(folder, name + it).delete() }
        for (suffix in SUFFIXES) {
            val source = File(file.path + suffix)
            if (source.exists()) source.copyTo(File(folder, name + suffix), overwrite = true)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_CLEAN_STARTS, 0).commit()
        Log.i(TAG, "Copied the database (version $stored) before upgrading to $targetVersion")
        return stored
    }

    /** Puts the copy back in place of the database. Returns false when there is no copy. */
    fun restoreSnapshot(context: Context, name: String): Boolean {
        val folder = snapshotFolder(context)
        val saved = File(folder, name)
        if (!saved.exists()) return false
        val target = context.getDatabasePath(name)
        SUFFIXES.forEach { File(target.path + it).delete() }
        for (suffix in SUFFIXES) {
            val source = File(folder, name + suffix)
            if (source.exists()) source.copyTo(File(target.path + suffix), overwrite = true)
        }
        Log.w(TAG, "Restored the database from the copy made before the upgrade")
        return true
    }

    /** Removes the copy from before an upgrade: it is keyed with a key that is no longer in use, so it could not be opened. */
    fun discardSnapshot(context: Context, name: String) {
        SUFFIXES.forEach { File(snapshotFolder(context), name + it).delete() }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_CLEAN_STARTS).commit()
    }

    /** Whether a copy from before an upgrade is being kept. */
    fun hasSnapshot(context: Context, name: String): Boolean = File(snapshotFolder(context), name).exists()

    /** Called after each clean start; after enough of them on the new version the copy is no longer needed. */
    fun noteCleanStart(context: Context, name: String) {
        if (!hasSnapshot(context, name)) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val starts = prefs.getInt(KEY_CLEAN_STARTS, 0) + 1
        if (starts >= CLEAN_STARTS_BEFORE_DELETE) {
            SUFFIXES.forEach { File(snapshotFolder(context), name + it).delete() }
            prefs.edit().remove(KEY_CLEAN_STARTS).commit()
        } else {
            prefs.edit().putInt(KEY_CLEAN_STARTS, starts).commit()
        }
    }

    private fun snapshotFolder(context: Context) = File(context.getDatabasePath("x").parentFile, DIRECTORY)

    /**
     * The version number SQLite keeps in the file, read without changing anything; null if the file
     * cannot be read. The do-nothing error handler matters: Android's default one deletes a
     * database it finds corrupt, and a look at the version must never destroy the file.
     */
    private fun storedVersion(file: File): Int? = try {
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY, DatabaseErrorHandler { }).use { it.version }
    } catch (e: Exception) {
        Log.w(TAG, "Could not read the database version", e)
        null
    }
}
