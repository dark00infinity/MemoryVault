package com.memoryvault.app.core.data

import android.content.Context
import com.memoryvault.app.core.data.room.DatabaseKey
import com.memoryvault.app.core.data.room.KeyUnavailableException
import com.memoryvault.app.core.data.room.KeyWrapper
import com.memoryvault.app.core.data.room.MissingKeyException
import android.security.keystore.KeyPermanentlyInvalidatedException
import java.security.KeyStoreException
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseKeyTest {

    /** Stands in for the Keystore: "sealing" reverses the bytes, and it can be made to forget how to open them. */
    private class FakeWrapper : KeyWrapper {
        /** Opens to a failed integrity check, as when the Keystore key is a different one: the key is gone for good. */
        var broken = false
        /** How many more unwraps fail as a busy or not yet started Keystore does. */
        var passingFailures = 0
        var unwraps = 0
        override fun wrap(plain: ByteArray) = plain.reversedArray()
        override fun unwrap(wrapped: ByteArray): ByteArray {
            unwraps++
            if (broken) throw AEADBadTagException("mac check in GCM failed")
            if (passingFailures > 0) {
                passingFailures--
                throw IllegalStateException("keystore not ready", KeyStoreException("system error"))
            }
            return wrapped.reversedArray()
        }
    }

    private val wrapper = FakeWrapper()
    private lateinit var context: Context
    private var lost = 0
    private var counter = 0

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("key-test", Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun key() = DatabaseKey(
        context.getSharedPreferences("key-test", Context.MODE_PRIVATE),
        wrapper,
        onKeyLost = { lost++ },
        random = { ByteArray(32) { (it + ++counter).toByte() } },
        sleep = { sleeps.add(it) },
    )

    private val sleeps = ArrayList<Long>()
    private fun prefs() = context.getSharedPreferences("key-test", Context.MODE_PRIVATE)

    @Test
    fun `the key is made once and is the same every time after`() {
        val first = key().passphrase()
        assertEquals(44, first.size) // 32 random bytes as base64 text
        assertArrayEquals(first, key().passphrase())
        assertArrayEquals(first, key().passphrase())
        assertEquals(0, lost)
    }

    @Test
    fun `the key is stored sealed and not as it is used`() {
        val used = key().passphrase()
        val stored = context.getSharedPreferences("key-test", Context.MODE_PRIVATE).getString("sealed_key", "")!!
        assertFalse("the stored text must not contain the key", stored.contains(String(used, Charsets.US_ASCII)))
    }

    @Test
    fun `the key is plain ASCII with no quote, so it can be written into SQL`() {
        val used = String(key().passphrase(), Charsets.US_ASCII)
        assertTrue(used.all { it.code in 32..126 && it != '\'' })
    }

    @Test
    fun `when the sealed key can no longer be opened a new one is made and the loss is reported`() {
        val first = key().passphrase()
        wrapper.broken = true
        val second = key().passphrase() // reports the loss and makes a new key
        assertEquals(1, lost)
        assertFalse(first.contentEquals(second))
        wrapper.broken = false
        // the new key was saved sealed in the same way, so it is found again afterwards
        assertArrayEquals(second, key().passphrase())
        assertEquals(1, lost)
    }

    @Test
    fun `two different phones get different keys`() {
        val a = key().passphrase()
        context.getSharedPreferences("key-test", Context.MODE_PRIVATE).edit().clear().commit()
        val b = key().passphrase()
        assertFalse(a.contentEquals(b))
    }

    @Test
    fun `a passing Keystore failure is retried and the same key comes back`() {
        val first = key().passphrase()
        wrapper.passingFailures = DatabaseKey.ATTEMPTS - 1
        assertArrayEquals(first, key().passphrase())
        assertEquals(0, lost)
        assertEquals(DatabaseKey.ATTEMPTS - 1, sleeps.size)
    }

    @Test
    fun `a Keystore that keeps failing is reported and the key is not replaced`() {
        val first = key().passphrase()
        val sealed = prefs().getString("sealed_key", null)
        wrapper.passingFailures = 100
        try {
            key().passphrase()
            fail("expected KeyUnavailableException")
        } catch (e: KeyUnavailableException) {
            // expected
        }
        assertEquals(0, lost)
        assertEquals(sealed, prefs().getString("sealed_key", null))
        // Once the Keystore answers again, the very same key opens.
        wrapper.passingFailures = 0
        assertArrayEquals(first, key().passphrase())
    }

    @Test
    fun `a key that is gone for good is kept under another name before a new one is made`() {
        key().passphrase()
        val sealed = prefs().getString("sealed_key", null)
        wrapper.broken = true
        key().passphrase()
        val kept = prefs().all.filterKeys { it.startsWith(DatabaseKey.PREF_LOST_PREFIX) }.values
        assertEquals(listOf(sealed), kept.toList())
        assertEquals(1, lost)
    }

    @Test
    fun `only errors that say the key is gone count as a lost key`() {
        assertTrue(DatabaseKey.isGoneForGood(AEADBadTagException("bad tag")))
        assertTrue(DatabaseKey.isGoneForGood(MissingKeyException("alias")))
        // Android throws this when the Keystore service fails too, so alone it does not say the key is gone.
        assertFalse(DatabaseKey.isGoneForGood(UnrecoverableKeyException("keystore failure")))
        assertTrue(DatabaseKey.isGoneForGood(UnrecoverableKeyException("invalidated").apply { initCause(KeyPermanentlyInvalidatedException("invalidated")) }))
        assertTrue(DatabaseKey.isGoneForGood(KeyPermanentlyInvalidatedException("invalidated")))
        assertTrue(DatabaseKey.isGoneForGood(IllegalStateException("wrapped", AEADBadTagException("bad tag"))))
        assertTrue("damaged stored text", DatabaseKey.isGoneForGood(IllegalArgumentException("bad base-64")))
        assertFalse(DatabaseKey.isGoneForGood(KeyStoreException("system error")))
        assertFalse(DatabaseKey.isGoneForGood(IllegalStateException("keystore not ready")))
        assertFalse(DatabaseKey.isGoneForGood(java.security.ProviderException("keystore busy")))
    }

    @Test
    fun `a first start makes a key without asking the Keystore to open anything`() {
        assertNull(prefs().getString("sealed_key", null))
        key().passphrase()
        assertEquals(0, wrapper.unwraps)
    }
}
