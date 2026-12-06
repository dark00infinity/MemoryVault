package com.memoryvault.app.core.data

import android.content.Context
import android.content.SharedPreferences
import com.memoryvault.app.core.data.room.DatabaseEncryption
import com.memoryvault.app.core.data.room.DatabaseKey
import com.memoryvault.app.core.data.room.KeyUpgrade
import com.memoryvault.app.core.data.room.KeyWrapper
import com.memoryvault.app.core.data.room.KeyedDatabaseFile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The move from the passphrase of the first versions to a raw key, with a fake database file (SQLCipher itself needs a phone). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class KeyUpgradeTest {

    /** A database file that is "encrypted" with a key: it opens only with that key and holds [rows] rows. */
    private class FakeFile(var present: Boolean = true, var keyedWith: ByteArray? = null, var rows: Int = 7) : KeyedDatabaseFile {
        var rekeys = 0
        var backups = 0
        var restores = 0
        var backupDeleted = 0
        var setAside = 0
        var failRekey = false
        var corruptAfterRekey = false
        var integrityFails = false
        private var saved: Pair<ByteArray?, Int>? = null

        override fun exists() = present
        override fun opensWith(passphrase: ByteArray) = present && keyedWith?.contentEquals(passphrase) == true
        override fun fingerprint(passphrase: ByteArray): String? =
            if (!opensWith(passphrase) || integrityFails) null else "version=13;memories=$rows"

        override fun rekey(from: ByteArray, to: ByteArray) {
            rekeys++
            check(opensWith(from)) { "wrong key" }
            if (failRekey) throw IllegalStateException("rekey failed")
            keyedWith = to
            if (corruptAfterRekey) rows -= 1
        }

        override fun backup() { backups++; saved = keyedWith to rows }
        override fun restoreBackup() { restores++; saved?.let { keyedWith = it.first; rows = it.second } }
        override fun deleteBackup() { backupDeleted++; saved = null }
        override fun setAsideRelatedFiles() { setAside++ }
    }

    /** "Sealing" reverses the bytes; enough to tell sealed from plain. */
    private class ReversingWrapper : KeyWrapper {
        override fun wrap(plain: ByteArray) = plain.reversedArray()
        override fun unwrap(wrapped: ByteArray) = wrapped.reversedArray()
    }

    private lateinit var prefs: SharedPreferences
    private var counter = 0

    @Before
    fun setUp() {
        val context: Context = RuntimeEnvironment.getApplication()
        prefs = context.getSharedPreferences("key-upgrade-test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        counter = 0
    }

    private fun key() = DatabaseKey(
        prefs, ReversingWrapper(),
        random = { ByteArray(32) { (++counter).toByte() } },
        sleep = { },
    )

    /** An install made by the first versions: the passphrase is saved and the file is keyed with it. */
    private fun legacyInstall(file: FakeFile): ByteArray {
        val legacy = key().passphrase()
        file.keyedWith = legacy
        return legacy
    }

    private fun lostKeys() = prefs.all.keys.filter { it.startsWith("lost_sealed_key_") }

    @Test
    fun `a new install gets a raw key and keeps it`() {
        val file = FakeFile(present = false)
        val first = KeyUpgrade(key(), file).passphrase()
        assertTrue(DatabaseKey.isRawForm(first))
        assertArrayEquals(first, KeyUpgrade(key(), file).passphrase())
        assertEquals(0, file.rekeys)
        assertFalse(prefs.contains("sealed_key"))
    }

    @Test
    fun `a database on a raw key is opened as it is`() {
        val file = FakeFile(present = true)
        val raw = KeyUpgrade(key(), file).passphrase()
        file.keyedWith = raw
        assertArrayEquals(raw, KeyUpgrade(key(), file).passphrase())
        assertEquals(0, file.rekeys)
        assertEquals(0, file.backups)
    }

    @Test
    fun `an existing database is moved to a raw key after a check`() {
        val file = FakeFile()
        val legacy = legacyInstall(file)

        val result = KeyUpgrade(key(), file).passphrase()

        assertTrue(DatabaseKey.isRawForm(result))
        assertEquals(1, file.rekeys)
        assertEquals(1, file.backups)
        assertTrue("the file must now open with the new key", file.opensWith(result))
        assertFalse("and no longer with the old one", file.opensWith(legacy))
        // The backup is removed once the result has been checked; related files are set aside.
        assertEquals(1, file.backupDeleted)
        assertEquals(1, file.setAside)
        // The old passphrase is kept under another name; the new key is the one in use.
        assertFalse(prefs.contains("sealed_key"))
        assertTrue(prefs.contains("sealed_key_v2"))
        assertFalse(prefs.contains("pending_sealed_key_v2"))
        assertEquals(1, lostKeys().size)
        // The next start reads the saved key and does not touch the file again.
        assertArrayEquals(result, KeyUpgrade(key(), file).passphrase())
        assertEquals(1, file.rekeys)
    }

    @Test
    fun `a failed rekey puts the copy back and keeps the old passphrase`() {
        val file = FakeFile().apply { failRekey = true }
        val legacy = legacyInstall(file)

        val result = KeyUpgrade(key(), file).passphrase()

        assertArrayEquals("the old passphrase stays in use", legacy, result)
        assertEquals(1, file.restores)
        assertTrue(file.opensWith(legacy))
        assertTrue(prefs.contains("sealed_key"))
        assertFalse(prefs.contains("sealed_key_v2"))
        assertFalse("the unused new key is forgotten", prefs.contains("pending_sealed_key_v2"))
        assertEquals(0, lostKeys().size)
        assertEquals(0, file.setAside)
    }

    @Test
    fun `a result that does not hold the same rows is rejected and undone`() {
        val file = FakeFile().apply { corruptAfterRekey = true }
        val legacy = legacyInstall(file)

        val result = KeyUpgrade(key(), file).passphrase()

        assertArrayEquals(legacy, result)
        assertEquals(1, file.restores)
        assertEquals("the copy brought the row back", 7, file.rows)
        assertTrue(file.opensWith(legacy))
        assertFalse(prefs.contains("sealed_key_v2"))
    }

    @Test
    fun `a database that fails its integrity check is not touched`() {
        val file = FakeFile().apply { integrityFails = true }
        val legacy = legacyInstall(file)

        val result = KeyUpgrade(key(), file).passphrase()

        assertArrayEquals(legacy, result)
        assertEquals(0, file.rekeys)
        assertEquals(0, file.backups)
        assertFalse(prefs.contains("pending_sealed_key_v2"))
    }

    @Test
    fun `a database the old passphrase cannot open is left to the normal recovery`() {
        val file = FakeFile(keyedWith = ByteArray(5) { 9 })
        val legacy = key().passphrase()

        val result = KeyUpgrade(key(), file).passphrase()

        assertArrayEquals(legacy, result)
        assertEquals(0, file.rekeys)
        assertTrue(prefs.contains("sealed_key"))
    }

    @Test
    fun `an upgrade that stopped half way is finished at the next start`() {
        val file = FakeFile()
        legacyInstall(file)
        // The file was changed to the pending key, then the app stopped before saying so.
        val pending = key().startPendingRawKey()
        file.keyedWith = pending

        val result = KeyUpgrade(key(), file).passphrase()

        assertArrayEquals(pending, result)
        assertEquals("nothing is re-keyed again", 0, file.rekeys)
        assertTrue(prefs.contains("sealed_key_v2"))
        assertFalse(prefs.contains("pending_sealed_key_v2"))
        assertFalse(prefs.contains("sealed_key"))
        assertEquals(1, lostKeys().size)
    }

    @Test
    fun `a pending key that the file does not use is ignored`() {
        val file = FakeFile()
        val legacy = legacyInstall(file)
        key().startPendingRawKey() // saved, but the file was never changed

        val result = KeyUpgrade(key(), file).passphrase()

        // It upgrades normally, with a fresh pending key.
        assertTrue(DatabaseKey.isRawForm(result))
        assertFalse(file.opensWith(legacy))
        assertTrue(file.opensWith(result))
    }

    @Test
    fun `an old passphrase with no database to move is retired`() {
        val file = FakeFile(present = false)
        legacyInstall(file)

        val result = KeyUpgrade(key(), file).passphrase()

        assertTrue(DatabaseKey.isRawForm(result))
        assertEquals(0, file.rekeys)
        assertEquals("the recovery database and the old copy are set aside", 1, file.setAside)
        assertFalse(prefs.contains("sealed_key"))
        assertEquals(1, lostKeys().size)
    }

    @Test
    fun `a raw key looks like what SQLCipher takes as a key`() {
        val raw = DatabaseKey.rawForm(ByteArray(32) { it.toByte() })
        val text = String(raw, Charsets.US_ASCII)
        assertEquals("x'000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f'", text)
        assertTrue(DatabaseKey.isRawForm(raw))
        assertFalse(DatabaseKey.isRawForm("abc".toByteArray()))
        assertFalse(DatabaseKey.isRawForm("x'00'".toByteArray()))
        try {
            DatabaseKey.rawForm(ByteArray(5))
            fail("a raw key is 32 bytes")
        } catch (expected: IllegalArgumentException) {
        }
    }

    @Test
    fun `the statement that attaches the new file writes a raw key in double quotes`() {
        val raw = DatabaseKey.rawForm(ByteArray(32) { 1 })
        assertEquals(
            "ATTACH DATABASE '/data/x.encrypting' AS encrypted KEY \"x'" + "01".repeat(32) + "'\"",
            DatabaseEncryption.attachSql("/data/x.encrypting", raw),
        )
        assertEquals(
            "ATTACH DATABASE '/data/x.encrypting' AS encrypted KEY 'abcDEF=='",
            DatabaseEncryption.attachSql("/data/x.encrypting", "abcDEF==".toByteArray()),
        )
    }

    @Test
    fun `a quote in a passphrase or a path is refused`() {
        for (bad in listOf("it's", "say\"hi")) {
            try {
                DatabaseEncryption.attachSql("/data/x", bad.toByteArray())
                fail("$bad should have been refused")
            } catch (expected: IllegalArgumentException) {
            }
        }
        try {
            DatabaseEncryption.attachSql("/data/it's", DatabaseKey.rawForm(ByteArray(32)))
            fail("a quote in the path should have been refused")
        } catch (expected: IllegalArgumentException) {
        }
    }

    @Test
    fun `the legacy passphrase and the raw key are separate secrets`() {
        val first = key()
        val legacy = first.passphrase()
        val raw = first.rawPassphrase()
        assertFalse(legacy.contentEquals(raw))
        assertNotNull(prefs.getString("sealed_key", null))
        assertNotNull(prefs.getString("sealed_key_v2", null))
        assertNull(prefs.getString("pending_sealed_key_v2", null))
    }
}
