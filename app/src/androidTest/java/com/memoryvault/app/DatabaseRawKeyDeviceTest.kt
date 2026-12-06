package com.memoryvault.app

import android.content.Context
import android.util.Log
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.memoryvault.app.core.data.room.DatabaseEncryption
import com.memoryvault.app.core.data.room.DatabaseKey
import com.memoryvault.app.core.data.room.EncryptedOpenHelperFactory
import com.memoryvault.app.core.data.room.KeyUpgrade
import com.memoryvault.app.core.data.room.KeyWrapper
import com.memoryvault.app.core.data.room.MemoryVaultDatabase
import com.memoryvault.app.core.data.room.SqlCipherKeyedFile
import net.zetetic.database.sqlcipher.SQLiteDatabase
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Moving a real SQLCipher database from the passphrase of the first versions to a raw key (task P3.2). The research
 * behind that task found no source that says PRAGMA rekey takes a raw-key literal on sqlcipher-android 4.x, so this is
 * the proof on a real phone: the data survives, the file opens with the raw key only, Room can use it, and a file that
 * was in WAL mode with unwritten pages is handled.
 *
 * Uses its own database name and its own preferences, never the app's. (SqlCipherKeyedFile is subclassed so that
 * "set aside related files" does not touch the app's recovery database.)
 */
@RunWith(AndroidJUnit4::class)
class DatabaseRawKeyDeviceTest {

    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val name = "raw-key-test.db"
    private val prefsName = "raw-key-test-prefs"

    private class ReversingWrapper : KeyWrapper {
        override fun wrap(plain: ByteArray) = plain.reversedArray()
        override fun unwrap(wrapped: ByteArray) = wrapped.reversedArray()
    }

    private inner class TestFile : SqlCipherKeyedFile(context, name) {
        var setAsideCalls = 0
        override fun setAsideRelatedFiles() { setAsideCalls++ }
    }

    private fun key() = DatabaseKey(context.getSharedPreferences(prefsName, Context.MODE_PRIVATE), ReversingWrapper(), sleep = { })

    @Before
    fun clean() {
        RealVaultGuard.require()
        DatabaseEncryption.load()
        deleteFiles()
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        if (!RealVaultGuard.allowed()) return
        deleteFiles()
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun deleteFiles() {
        val file = context.getDatabasePath(name)
        listOf("", "-wal", "-shm", "-journal").forEach { File(file.path + it).delete() }
        File(file.parentFile, "pre-rekey").deleteRecursively()
    }

    /** A database made the way the first versions made it: keyed with the Base64 passphrase, in WAL mode, with rows left in the log. */
    private fun makeLegacyDatabase(passphrase: ByteArray, rows: Int) {
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(file.path, passphrase, null, null, null)
        db.rawQuery("PRAGMA journal_mode = WAL", arrayOf<String>()).use { it.moveToFirst() }
        db.execSQL("CREATE TABLE memories (id TEXT PRIMARY KEY, note TEXT)")
        for (i in 1..rows) db.execSQL("INSERT INTO memories VALUES ('m$i', 'secret note number $i')")
        db.version = 12
        // Not closed with a checkpoint on purpose: the last rows may only be in the write-ahead log.
        db.close()
    }

    private fun count(passphrase: ByteArray): Int =
        SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, passphrase, null, SQLiteDatabase.OPEN_READONLY, null, null).use { db ->
            db.rawQuery("SELECT COUNT(*) FROM memories", arrayOf<String>()).use { it.moveToFirst(); it.getInt(0) }
        }

    private fun opens(passphrase: ByteArray): Boolean = runCatching { count(passphrase) }.isSuccess

    @Test
    fun an_existing_database_moves_to_a_raw_key_with_all_its_rows() {
        val legacy = key().passphrase()
        makeLegacyDatabase(legacy, rows = 250)
        val file = TestFile()

        val result = KeyUpgrade(key(), file).passphrase()

        assertTrue("the result is a raw key", DatabaseKey.isRawForm(result))
        assertEquals(250, count(result))
        assertFalse("the old passphrase no longer opens the file", opens(legacy))
        assertEquals(12, SQLiteDatabase.openDatabase(context.getDatabasePath(name).path, result, null, SQLiteDatabase.OPEN_READONLY, null, null).use { it.version })
        assertEquals(1, file.setAsideCalls)
        assertFalse("the copy made before the change is removed after the check", File(context.getDatabasePath(name).parentFile, "pre-rekey").exists())
        // The next start gets the same key from the saved one and the file opens.
        assertArrayEquals(result, KeyUpgrade(key(), TestFile()).passphrase())
    }

    @Test
    fun the_raw_key_is_not_derived_so_opening_is_faster() {
        val legacy = key().passphrase()
        makeLegacyDatabase(legacy, rows = 20)
        fun openMillis(passphrase: ByteArray): Long {
            val start = System.nanoTime()
            repeat(5) { count(passphrase) }
            return (System.nanoTime() - start) / 5_000_000
        }
        val withPassphrase = openMillis(legacy)
        val raw = KeyUpgrade(key(), TestFile()).passphrase()
        val withRawKey = openMillis(raw)
        Log.i("RAWKEY", "open time: passphrase $withPassphrase ms, raw key $withRawKey ms")
        assertTrue("a raw key must not be slower ($withRawKey ms against $withPassphrase ms)", withRawKey <= withPassphrase + 50)
    }

    @Test
    fun room_opens_the_database_with_the_raw_key_and_runs_its_migrations() {
        // A database created by Room itself with the passphrase, as the app did; then moved and opened again.
        val legacy = key().passphrase()
        val first = Room.databaseBuilder(context, MemoryVaultDatabase::class.java, name)
            .openHelperFactory(EncryptedOpenHelperFactory(context, legacy))
            .build()
        first.openHelper.writableDatabase
        first.close()

        val raw = KeyUpgrade(key(), TestFile()).passphrase()
        val second = Room.databaseBuilder(context, MemoryVaultDatabase::class.java, name)
            .openHelperFactory(EncryptedOpenHelperFactory(context, raw))
            .build()
        val db = second.openHelper.writableDatabase
        assertFalse(db.isReadOnly)
        assertEquals(MemoryVaultDatabase.VERSION, db.version)
        second.close()
    }

    @Test
    fun a_database_that_cannot_be_opened_is_left_alone() {
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        file.writeBytes(ByteArray(8192) { (it * 31).toByte() }) // random-looking bytes: not a database for any key
        val legacy = key().passphrase()

        val result = KeyUpgrade(key(), TestFile()).passphrase()

        assertArrayEquals("the old passphrase stays; recovery is the caller's job", legacy, result)
        assertNotNull(file)
        assertEquals(8192L, file.length())
    }

    @Test
    fun the_attach_statement_for_a_raw_key_is_accepted_by_sqlcipher() {
        // encryptIfPlaintext writes the raw key into ATTACH ... KEY "x'...'".
        val plain = context.getDatabasePath(name)
        plain.parentFile?.mkdirs()
        val raw = DatabaseKey.rawForm(ByteArray(32) { (it + 1).toByte() })
        SQLiteDatabase.openOrCreateDatabase(plain.path, "", null, null, null).use { db ->
            db.execSQL("CREATE TABLE memories (id TEXT PRIMARY KEY, note TEXT)")
            db.execSQL("INSERT INTO memories VALUES ('a', 'plain text note')")
        }
        assertTrue(DatabaseEncryption.isPlaintext(plain))

        DatabaseEncryption.encryptIfPlaintext(context, name, raw)

        assertFalse(DatabaseEncryption.isPlaintext(plain))
        assertEquals(1, count(raw))
    }
}
