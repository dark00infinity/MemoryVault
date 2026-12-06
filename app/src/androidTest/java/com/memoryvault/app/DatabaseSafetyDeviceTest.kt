package com.memoryvault.app

import android.content.Context
import net.zetetic.database.sqlcipher.SQLiteDatabase
import com.memoryvault.app.core.data.room.DatabaseKey
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.memoryvault.app.core.data.room.DatabaseSafety
import com.memoryvault.app.core.data.room.KeepCorruptFilesFactory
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
import java.io.File
import java.security.MessageDigest

/**
 * What happens when the saved items really cannot be opened, on a real phone's SQLite: a damaged
 * file must be kept (Android deletes it by default), and a failed upgrade must put the old file back.
 * Uses its own database name, never the app's.
 */
@RunWith(AndroidJUnit4::class)
class DatabaseSafetyDeviceTest {

    private lateinit var context: Context
    private val name = "device-safety-test.db"
    private var wasRunningOnRecovery = false

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        RealVaultGuard.require()
        wasRunningOnRecovery = DatabaseSafety.runningOnRecovery
        cleanUp()
    }

    @After
    fun cleanUp() {
        if (!RealVaultGuard.allowed()) return
        val folder = context.getDatabasePath("x").parentFile!!
        folder.listFiles { f -> f.name.startsWith(name) || f.name.startsWith(MemoryVaultDatabase.RECOVERY_DATABASE_NAME) }?.forEach { it.delete() }
        File(folder, "pre-migration").deleteRecursively()
        DatabaseSafety.clearFailure(context)
        DatabaseSafety.runningOnRecovery = wasRunningOnRecovery
    }

    private fun sha(file: File): String =
        MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

    @Test
    fun a_damaged_file_is_set_aside_whole_and_the_app_starts_empty() {
        val file = context.getDatabasePath(name)
        file.parentFile!!.mkdirs()
        // Larger than one page: SQLite treats a file shorter than its header as a new, empty database.
        file.writeBytes(ByteArray(16 * 1024) { (it * 31 + 7).toByte() })
        val before = sha(file)

        val db = DatabaseModule.openSafely(context, name)

        assertTrue(db.isOpen)
        assertNotNull("the problem is recorded for the home screen", DatabaseSafety.lastFailure(context))
        val kept = file.parentFile!!.listFiles { f -> f.name.startsWith("$name.corrupt-") }!!
        assertEquals("exactly one damaged copy is kept", 1, kept.size)
        assertEquals("and it is byte for byte what was there", before, sha(kept.single()))
        db.close()
    }

    @Test
    fun a_failed_upgrade_puts_the_old_file_back_and_leaves_the_items_untouched() {
        // A real database at the current layout, then marked as an older version with a note in it.
        val first = DatabaseModule.build(context, name)
        first.openHelper.writableDatabase.execSQL(
            "INSERT INTO memories (id, filename, title, uploadDate, modifiedDate, mimeType, size, tags, userNote, ocrText, extractedText, " +
                "chunkIds, localPath, status, type, errorMessage, sourceUri, capturedDate, origin, chunkerVersion) " +
                "VALUES ('m1','a.txt','a',1,1,'text/plain',1,'','keep me','','','','','READY','TEXT','','',1,'CAPTURED',1)",
        )
        first.close()
        val file = context.getDatabasePath(name)
        val passphrase = DatabaseKey.appPassphrase(context)
        SQLiteDatabase.openDatabase(file.path, passphrase, null, SQLiteDatabase.OPEN_READWRITE, null, null).use { it.version = MemoryVaultDatabase.VERSION - 1 }

        // The upgrade to the current version is made to fail half way.
        val failing = { c: Context, n: String ->
            Room.databaseBuilder(c, MemoryVaultDatabase::class.java, n)
                .openHelperFactory(com.memoryvault.app.core.data.room.EncryptedOpenHelperFactory(c, passphrase))
                .addMigrations(object : Migration(MemoryVaultDatabase.VERSION - 1, MemoryVaultDatabase.VERSION) {
                    override fun migrate(db: SupportSQLiteDatabase) {
                        db.execSQL("DELETE FROM memories") // damage, to be undone
                        throw IllegalStateException("the upgrade broke")
                    }
                })
                .build()
        }
        val db = DatabaseModule.openSafely(context, name, failing)

        assertNotNull(DatabaseSafety.lastFailure(context))
        assertTrue("nothing new may be added to the recovery database", DatabaseSafety.runningOnRecovery)
        DatabaseSafety.runningOnRecovery = false
        db.close()
        SQLiteDatabase.openDatabase(file.path, passphrase, null, SQLiteDatabase.OPEN_READONLY, null, null).use { restored ->
            assertEquals("back at the old version", MemoryVaultDatabase.VERSION - 1, restored.version)
            restored.rawQuery("SELECT userNote FROM memories WHERE id = 'm1'", arrayOf<String>()).use {
                assertTrue("the item survived", it.moveToFirst())
                assertEquals("keep me", it.getString(0))
            }
        }
    }

    @Test
    fun a_normal_start_records_no_problem_and_keeps_no_copy() {
        val db = DatabaseModule.openSafely(context, name)
        assertNull(DatabaseSafety.lastFailure(context))
        assertFalse(DatabaseSafety.hasSnapshot(context, name))
        assertFalse(DatabaseSafety.runningOnRecovery)
        db.close()
    }
}
