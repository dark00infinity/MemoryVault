package com.memoryvault.app.core.data

import android.content.Context
import com.memoryvault.app.core.data.room.DatabaseKey
import com.memoryvault.app.core.data.room.KeyWrapper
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
        var broken = false
        override fun wrap(plain: ByteArray) = plain.reversedArray()
        override fun unwrap(wrapped: ByteArray): ByteArray {
            if (broken) throw IllegalStateException("key permanently invalidated")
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
    )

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
}
