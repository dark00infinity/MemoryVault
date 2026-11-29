package com.memoryvault.app.core.data

import android.content.Context
import com.memoryvault.app.core.data.room.DatabaseEncryption
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** Whatever moment the process stops at while the database is being encrypted, a complete copy ends up under its name. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class InterruptedEncryptionTest {

    private val context: Context = RuntimeEnvironment.getApplication()
    private val name = "interrupted.db"
    private val file: File get() = context.getDatabasePath(name)
    private val aside: File get() = File(file.path + ".plaintext")
    private val copy: File get() = File(file.path + ".encrypting")

    private val plain = "plain".toByteArray()
    private val encrypted = "encrypted".toByteArray()

    @Before
    fun clean() {
        file.parentFile!!.mkdirs()
        listOf(file, aside, copy).forEach { it.delete() }
    }

    @Test
    fun `the encrypted copy takes the place of the unencrypted file`() {
        file.writeBytes(plain)
        copy.writeBytes(encrypted)
        File(file.path + "-wal").writeBytes(plain)

        DatabaseEncryption.replacePlaintext(file, copy)

        assertArrayEquals(encrypted, file.readBytes())
        assertEquals(listOf(file.name), file.parentFile!!.listFiles()!!.map { it.name }.filter { it.startsWith(name) })
    }

    @Test
    fun `stopped after the unencrypted file was moved aside, it is put back`() {
        aside.writeBytes(plain)
        copy.writeBytes(encrypted)

        DatabaseEncryption.recoverInterrupted(context, name)

        assertArrayEquals(plain, file.readBytes())
        assertFalse(aside.exists())
    }

    @Test
    fun `stopped after the encrypted file was in place, the unencrypted one is removed`() {
        file.writeBytes(encrypted)
        aside.writeBytes(plain)

        DatabaseEncryption.recoverInterrupted(context, name)

        assertArrayEquals(encrypted, file.readBytes())
        assertFalse(aside.exists())
    }

    @Test
    fun `a checked copy left alone by an earlier version is put in place`() {
        copy.writeBytes(encrypted)

        DatabaseEncryption.recoverInterrupted(context, name)

        assertArrayEquals(encrypted, file.readBytes())
    }

    @Test
    fun `an unfinished copy beside the database is not used`() {
        file.writeBytes(plain)
        copy.writeBytes(encrypted)

        DatabaseEncryption.recoverInterrupted(context, name)

        assertArrayEquals(plain, file.readBytes())
    }

    @Test
    fun `a new install is left without a file`() {
        DatabaseEncryption.recoverInterrupted(context, name)

        assertFalse(file.exists())
    }
}
