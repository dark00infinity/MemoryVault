package com.memoryvault.app.core.data.room

import android.content.Context
import android.util.Log
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory

/**
 * Android deletes a database file as soon as SQLite reports it as corrupt, and Room then quietly
 * creates an empty one in its place: a single bad page would erase every saved item without a
 * word. This factory changes that one step: the damaged file is renamed and kept (so it can still
 * be inspected or repaired), the problem is recorded for the home screen, and only then does the
 * app start over with a new empty database. Everything else is Room's own behaviour.
 */
class KeepCorruptFilesFactory(
    private val context: Context,
    private val inner: SupportSQLiteOpenHelper.Factory = FrameworkSQLiteOpenHelperFactory(),
) : SupportSQLiteOpenHelper.Factory {

    override fun create(configuration: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
        val room = configuration.callback
        val guarded = object : SupportSQLiteOpenHelper.Callback(room.version) {
            override fun onConfigure(db: SupportSQLiteDatabase) = room.onConfigure(db)
            override fun onCreate(db: SupportSQLiteDatabase) = room.onCreate(db)
            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
                room.onUpgrade(db, oldVersion, newVersion)
            override fun onDowngrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) =
                room.onDowngrade(db, oldVersion, newVersion)
            override fun onOpen(db: SupportSQLiteDatabase) = room.onOpen(db)

            override fun onCorruption(db: SupportSQLiteDatabase) {
                val path = db.path
                Log.e(TAG, "SQLite reports the database as corrupt: $path")
                DatabaseSafety.recordFailure(context, "The database file is damaged. A copy was kept.")
                if (path != null) CorruptFiles.setAside(path)
            }
        }
        val next = SupportSQLiteOpenHelper.Configuration.builder(configuration.context)
            .name(configuration.name)
            .callback(guarded)
            .noBackupDirectory(configuration.useNoBackupDirectory)
            .allowDataLossOnRecovery(configuration.allowDataLossOnRecovery)
            .build()
        return inner.create(next)
    }


    private companion object {
        const val TAG = "KeepCorruptFiles"
    }
}
