package com.memoryvault.app.core.common.error

import com.memoryvault.app.core.common.ui.PlatformFormats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UserMessageTest {

    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun `every message has a real string resource`() {
        for (message in UserMessage.values()) {
            val text = context.getString(message.res, "42")
            assertTrue("${message.name} is blank", text.isNotBlank())
        }
    }

    @Test
    fun `placeholders are filled in`() {
        assertTrue(context.getString(UserMessage.DOWNLOAD_HTTP_ERROR.res, "503").contains("503"))
        assertTrue(context.getString(UserMessage.DOWNLOAD_NO_SPACE.res, "3.3").contains("3.3"))
    }

    @Test
    fun `codes round trip`() {
        for (message in UserMessage.values()) {
            assertEquals(message, UserMessage.fromCode(message.name))
        }
    }

    @Test
    fun `text that is not a code is not a message`() {
        assertNull(UserMessage.fromCode("some old english error"))
        assertNull(UserMessage.fromCode(""))
        assertNull(UserMessage.fromCode("file_not_found"))
    }

    @Test
    fun `an exception carries its message and detail`() {
        val e = UserFacingException(UserMessage.DOWNLOAD_HTTP_ERROR, "404")
        assertEquals(UserMessage.DOWNLOAD_HTTP_ERROR, e.kind)
        assertEquals("404", e.detail)
        assertEquals("DOWNLOAD_HTTP_ERROR", e.message)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlatformFormatsTest {

    private val context get() = RuntimeEnvironment.getApplication()
    private val oct11 = Calendar.getInstance().apply { clear(); set(2026, Calendar.OCTOBER, 11, 14, 30) }.timeInMillis

    @Test
    fun `a date includes the day and the year`() {
        val text = PlatformFormats.date(context, oct11)
        assertTrue(text, text.contains("11") && text.contains("2026"))
    }

    @Test
    fun `a date and time is longer than a date`() {
        assertTrue(PlatformFormats.dateTime(context, oct11).length > PlatformFormats.date(context, oct11).length)
    }

    @Test
    fun `file sizes use the platform units`() {
        assertTrue(PlatformFormats.fileSize(context, 1_500_000).isNotBlank())
        assertTrue(PlatformFormats.fileSize(context, 0).isNotBlank())
    }

    @Test
    fun `gigabytes have one decimal`() {
        assertEquals("2.9", PlatformFormats.gigabytes(3_106_738_272L).replace(',', '.'))
    }

    @Test
    fun `relative time describes the past`() {
        val now = System.currentTimeMillis()
        assertTrue(PlatformFormats.relative(now - 5 * 60_000, now).isNotBlank())
        assertTrue(PlatformFormats.relative(now - 3 * 24 * 3_600_000L, now).isNotBlank())
    }
}
