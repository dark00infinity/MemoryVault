package com.memoryvault.app.core.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.memoryvault.app.core.data.room.DatabaseSafety
import com.memoryvault.app.core.data.room.MemoryVaultDatabase
import com.memoryvault.app.di.DatabaseModule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest

/**
 * The copy-aside and restore that protect saved items across an app update. What happens when a
 * database really fails to open depends on Android's own SQLite and is tested on a device
 * (DatabaseSafetyDeviceTest).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseSafetyTest {

    private lateinit var context: Context
    private val name = "safety-test.db"

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        cleanUp()
    }

    @After
    fun cleanUp() {
        listOf(name, MemoryVaultDatabase.RECOVERY_DATABASE_NAME, MemoryVaultDatabase.DATABASE_NAME).forEach { context.deleteDatabase(it) }
        File(context.getDatabasePath("x").parentFile, "pre-migration").deleteRecursively()
        context.getSharedPreferences("database_safety", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun createDatabase(version: Int, rows: Int = 3, fileName: String = name): File {
        val file = context.getDatabasePath(fileName)
        file.parentFile!!.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY, body TEXT)")
            repeat(rows) { db.execSQL("INSERT INTO notes (body) VALUES ('note $it')") }
            db.version = version
        }
        return file
    }

    private fun countRows(file: File): Int =
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery("SELECT COUNT(*) FROM notes", null).use { it.moveToFirst(); it.getInt(0) }
        }

    private fun sha(file: File): String =
        MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

    // ---- snapshots ----

    @Test
    fun `a database from an older version is copied aside before the upgrade`() {
        createDatabase(version = 5)
        assertEquals(5, DatabaseSafety.snapshotIfUpgrading(context, name, targetVersion = 10))
        assertTrue(DatabaseSafety.hasSnapshot(context, name))
    }

    @Test
    fun `a database that is already current is not copied`() {
        createDatabase(version = 10)
        assertNull(DatabaseSafety.snapshotIfUpgrading(context, name, targetVersion = 10))
        assertFalse(DatabaseSafety.hasSnapshot(context, name))
    }

    @Test
    fun `a newer database than the app expects is not copied or touched`() {
        createDatabase(version = 11)
        assertNull(DatabaseSafety.snapshotIfUpgrading(context, name, targetVersion = 10))
    }

    @Test
    fun `no database yet means nothing to copy`() {
        assertNull(DatabaseSafety.snapshotIfUpgrading(context, name, targetVersion = 10))
    }

    @Test
    fun `a file that is not a database is left alone`() {
        val file = context.getDatabasePath(name)
        file.parentFile!!.mkdirs()
        file.writeBytes("this is not sqlite".toByteArray())
        val before = sha(file)
        assertNull(DatabaseSafety.snapshotIfUpgrading(context, name, targetVersion = 10))
        assertTrue("looking at the file must not delete it", file.exists())
        assertEquals(before, sha(file))
    }

    @Test
    fun `the copy can be put back after the database is damaged`() {
        val file = createDatabase(version = 5, rows = 7)
        DatabaseSafety.snapshotIfUpgrading(context, name, 10)
        file.writeBytes(ByteArray(100) { 1 }) // an upgrade that went wrong
        assertTrue(DatabaseSafety.restoreSnapshot(context, name))
        assertEquals(7, countRows(file))
    }

    @Test
    fun `restoring with no copy reports that and changes nothing`() {
        val file = createDatabase(version = 5)
        val before = sha(file)
        assertFalse(DatabaseSafety.restoreSnapshot(context, name))
        assertEquals(before, sha(file))
    }

    @Test
    fun `a second upgrade replaces the earlier copy`() {
        val file = createDatabase(version = 5, rows = 2)
        DatabaseSafety.snapshotIfUpgrading(context, name, 10)
        file.delete()
        createDatabase(version = 8, rows = 9)
        assertEquals(8, DatabaseSafety.snapshotIfUpgrading(context, name, 10))
        file.writeBytes(ByteArray(10))
        DatabaseSafety.restoreSnapshot(context, name)
        assertEquals(9, countRows(file))
    }

    @Test
    fun `the copy is deleted after two clean starts and not before`() {
        createDatabase(version = 5)
        DatabaseSafety.snapshotIfUpgrading(context, name, 10)
        DatabaseSafety.noteCleanStart(context, name)
        assertTrue(DatabaseSafety.hasSnapshot(context, name))
        DatabaseSafety.noteCleanStart(context, name)
        assertFalse(DatabaseSafety.hasSnapshot(context, name))
    }

    @Test
    fun `clean starts with no copy do nothing`() {
        DatabaseSafety.noteCleanStart(context, name)
        assertFalse(DatabaseSafety.hasSnapshot(context, name))
    }

    @Test
    fun `a recorded failure is kept until it is cleared`() {
        assertNull(DatabaseSafety.lastFailure(context))
        DatabaseSafety.recordFailure(context, "boom")
        assertEquals("boom", DatabaseSafety.lastFailure(context))
        DatabaseSafety.clearFailure(context)
        assertNull(DatabaseSafety.lastFailure(context))
    }

    @Test
    fun `after the person chooses a new vault, the next start opens an empty one and keeps the copy`() {
        val file = context.getDatabasePath(name)
        file.parentFile!!.mkdirs()
        val saved = File(file.parentFile, "$name.corrupt-123").apply { writeText("saved database") }
        try {
            DatabaseSafety.acknowledgeCopies(context, name)
            assertNull("the failure shown for the copy is cleared", DatabaseSafety.lastFailure(context))
            val db = DatabaseModule.openSafely(context, name)
            try {
                assertFalse(DatabaseSafety.runningOnRecovery)
                assertTrue(file.exists())
                assertEquals("saved database", saved.readText())
            } finally {
                db.close()
            }
        } finally {
            DatabaseSafety.runningOnRecovery = false
            saved.delete()
        }
    }

    @Test
    fun `a copy set aside after the choice asks again`() {
        val folder = context.getDatabasePath(name).parentFile!!.apply { mkdirs() }
        val first = File(folder, "$name.corrupt-1").apply { writeText("one") }
        DatabaseSafety.acknowledgeCopies(context, name)
        val second = File(folder, "$name.corrupt-2").apply { writeText("two") }
        try {
            assertEquals(listOf(second.name), DatabaseSafety.unacknowledgedCopies(context, name).map { it.name })
        } finally {
            first.delete()
            second.delete()
        }
    }

    @Test
    fun `only the database file itself counts as a copy, not its journal files`() {
        val folder = context.getDatabasePath(name).parentFile!!.apply { mkdirs() }
        val journal = File(folder, "$name-wal.corrupt-1").apply { writeText("wal") }
        try {
            assertEquals(emptyList<File>(), DatabaseSafety.unacknowledgedCopies(context, name))
        } finally {
            journal.delete()
        }
    }

    @Test
    fun `a later start does not create an empty vault when the original was set aside`() {
        val file = context.getDatabasePath(name)
        file.parentFile!!.mkdirs()
        val saved = File(file.parentFile, "$name.corrupt-123").apply { writeText("saved database") }
        try {
            val db = DatabaseModule.openSafely(context, name)
            try {
                assertTrue(DatabaseSafety.runningOnRecovery)
                assertFalse(file.exists())
                assertEquals("saved database", saved.readText())
                assertNotNull(DatabaseSafety.lastFailure(context))
            } finally {
                db.close()
            }
        } finally {
            DatabaseSafety.runningOnRecovery = false
            saved.delete()
        }
    }
}
