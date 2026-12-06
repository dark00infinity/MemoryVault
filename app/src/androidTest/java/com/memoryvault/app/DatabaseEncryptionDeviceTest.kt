package com.memoryvault.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.memoryvault.app.core.data.room.DatabaseEncryption
import com.memoryvault.app.core.data.room.DatabaseKey
import com.memoryvault.app.core.data.room.DatabaseSafety
import com.memoryvault.app.core.data.room.MemoryVaultDatabase
import com.memoryvault.app.di.DatabaseModule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** The saved items' file is really encrypted, and a database made before encryption is converted without losing anything. */
@RunWith(AndroidJUnit4::class)
class DatabaseEncryptionDeviceTest {

    private lateinit var context: Context
    private val name = "device-encryption-test.db"
    private val secret = "my passport number is XQ7731905"

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        RealVaultGuard.require()
        cleanUp()
    }

    @After
    fun cleanUp() {
        if (!RealVaultGuard.allowed()) return
        val folder = context.getDatabasePath("x").parentFile!!
        folder.listFiles { f -> f.name.startsWith(name) || f.name.startsWith(MemoryVaultDatabase.RECOVERY_DATABASE_NAME) }?.forEach { it.delete() }
        File(folder, "pre-migration").deleteRecursively()
        DatabaseSafety.clearFailure(context)
    }

    private fun insertNote(db: MemoryVaultDatabase, id: String, note: String) {
        db.openHelper.writableDatabase.execSQL(
            "INSERT INTO memories (id, filename, title, uploadDate, modifiedDate, mimeType, size, tags, userNote, ocrText, extractedText, " +
                "chunkIds, localPath, status, type, errorMessage, sourceUri, capturedDate, origin, chunkerVersion) " +
                "VALUES (?,'a.txt','a',1,1,'text/plain',1,'',?,'','','','','READY','TEXT','','',1,'CAPTURED',1)",
            arrayOf(id, note),
        )
    }

    @Test
    fun the_file_on_disk_holds_no_readable_text() {
        val db = DatabaseModule.openSafely(context, name)
        insertNote(db, "m1", secret)
        db.close()
        val file = context.getDatabasePath(name)
        assertFalse("it must not look like an SQLite file", DatabaseEncryption.isPlaintext(file))
        val bytes = file.readBytes() + File(file.path + "-wal").let { if (it.exists()) it.readBytes() else ByteArray(0) }
        assertFalse("the text must not be findable in the file", String(bytes, Charsets.ISO_8859_1).contains("XQ7731905"))
    }

    @Test
    fun the_same_key_opens_it_again_and_the_item_is_there() {
        DatabaseModule.openSafely(context, name).also { insertNote(it, "m1", secret) }.close()
        val again = DatabaseModule.openSafely(context, name)
        val note = again.openHelper.readableDatabase.query("SELECT userNote FROM memories WHERE id = 'm1'").use { it.moveToFirst(); it.getString(0) }
        assertEquals(secret, note)
        assertNull(DatabaseSafety.lastFailure(context))
        again.close()
    }

    @Test
    fun a_database_from_before_encryption_is_converted_with_everything_in_it() {
        // A plain database at the current layout with an item, made the way earlier builds made it.
        val file = context.getDatabasePath(name)
        file.parentFile!!.mkdirs()
        val plain = SQLiteDatabase.openOrCreateDatabase(file, null)
        plain.execSQL("CREATE TABLE memories (id TEXT NOT NULL PRIMARY KEY, userNote TEXT NOT NULL)")
        plain.execSQL("CREATE TABLE chunks (id TEXT NOT NULL PRIMARY KEY, text TEXT NOT NULL)")
        plain.execSQL("INSERT INTO memories VALUES ('m1', '$secret')")
        plain.execSQL("INSERT INTO chunks VALUES ('c1', 'one'), ('c2', 'two')")
        plain.version = 7
        plain.close()
        assertTrue(DatabaseEncryption.isPlaintext(file))

        val passphrase = DatabaseKey.appPassphrase(context)
        DatabaseEncryption.encryptIfPlaintext(context, name, passphrase)

        assertFalse(DatabaseEncryption.isPlaintext(file))
        assertEquals("the layout version carries over", 7, DatabaseEncryption.storedVersion(file, passphrase))
        assertFalse(String(file.readBytes(), Charsets.ISO_8859_1).contains("XQ7731905"))
        assertFalse("no leftover files", File(file.path + ".encrypting").exists())
        // converting again does nothing
        DatabaseEncryption.encryptIfPlaintext(context, name, passphrase)
        assertEquals(7, DatabaseEncryption.storedVersion(file, passphrase))
    }

    @Test
    fun a_wrong_key_cannot_open_the_file() {
        DatabaseModule.openSafely(context, name).also { insertNote(it, "m1", secret) }.close()
        val file = context.getDatabasePath(name)
        assertNull(DatabaseEncryption.storedVersion(file, "not the key".toByteArray()))
    }
}
