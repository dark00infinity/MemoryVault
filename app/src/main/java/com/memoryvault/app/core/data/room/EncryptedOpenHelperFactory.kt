package com.memoryvault.app.core.data.room

import android.content.Context
import android.util.Log
import androidx.sqlite.db.SupportSQLiteOpenHelper
import net.zetetic.database.DatabaseErrorHandler
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SQLiteOpenHelper
import java.io.File

/**
 * Opens Room's database with SQLCipher, using the same care as [KeepCorruptFilesFactory].
 *
 * SQLCipher's own Room adapter hands SQLite no error handler, which makes SQLite delete a file it
 * finds damaged (here, also one it cannot open because the key is gone). This factory passes a
 * handler that renames the file instead and records the problem for the home screen, so a bad
 * page or a lost key never destroys anything. Everything else is Room's and SQLCipher's behaviour.
 */
class EncryptedOpenHelperFactory(
    private val context: Context,
    private val passphrase: ByteArray,
) : SupportSQLiteOpenHelper.Factory {

    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
        val room = configuration.callback
        return object : SQLiteOpenHelper(
            configuration.context,
            configuration.name,
            passphrase,
            null,
            room.version,
            0, // never let the library discard a database for being "too old"
            DatabaseErrorHandler { db, _ ->
                val path = db.path
                Log.e(TAG, "SQLite reports the database as corrupt or unreadable: $path")
                DatabaseSafety.recordFailure(context, "The database file is damaged or its key was lost. A copy was kept.")
                if (path != null) CorruptFiles.setAside(path)
            },
            null,
            true,
        ) {
            override fun onConfigure(db: SQLiteDatabase) = room.onConfigure(db)
            override fun onCreate(db: SQLiteDatabase) = room.onCreate(db)
            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = room.onUpgrade(db, oldVersion, newVersion)
            override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = room.onDowngrade(db, oldVersion, newVersion)
            override fun onOpen(db: SQLiteDatabase) = room.onOpen(db)
        }
    }

    private companion object {
        const val TAG = "EncryptedOpenHelper"
    }
}

/** Keeps a damaged database file (and its journal files) under a new name instead of deleting it. */
object CorruptFiles {
    fun setAside(path: String) {
        val stamp = System.currentTimeMillis()
        for (suffix in listOf("", "-wal", "-shm", "-journal")) {
            val file = File(path + suffix)
            if (file.exists()) file.renameTo(File("$path$suffix.corrupt-$stamp"))
        }
    }
}
