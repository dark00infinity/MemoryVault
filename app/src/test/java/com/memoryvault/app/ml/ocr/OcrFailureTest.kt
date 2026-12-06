package com.memoryvault.app.ml.ocr

import android.graphics.Bitmap
import com.google.android.gms.tasks.OnFailureListener
import com.google.android.gms.tasks.OnSuccessListener
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.memoryvault.app.core.common.error.UserFacingException
import com.memoryvault.app.core.common.error.UserMessage
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream

/** An image the recognizer could not read is an error; an image with no text in it is not. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class OcrFailureTest {

    private val recognizer = mockk<TextRecognizer>()
    private lateinit var service: OcrService

    private val picture: ByteArray = ByteArrayOutputStream().also {
        Bitmap.createBitmap(20, 10, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
    }.toByteArray()

    @Before
    fun setUp() {
        // Both need ML Kit to be set up on a phone.
        mockkStatic(TextRecognition::class, InputImage::class)
        every { InputImage.fromBitmap(any<Bitmap>(), any()) } returns mockk()
        every { TextRecognition.getClient(any<TextRecognizerOptions>()) } returns recognizer
        service = OcrService(RuntimeEnvironment.getApplication())
        service.setReadsDevanagari(false)
    }

    @After
    fun tearDown() = unmockkAll()

    /** A finished recognition: it calls the success listener with [result], or the failure listener when there is none. */
    private fun finished(result: Text?): Task<Text> {
        val task = mockk<Task<Text>>()
        every { task.addOnSuccessListener(any<OnSuccessListener<in Text>>()) } answers {
            if (result != null) firstArg<OnSuccessListener<in Text>>().onSuccess(result)
            task
        }
        every { task.addOnFailureListener(any<OnFailureListener>()) } answers {
            if (result == null) firstArg<OnFailureListener>().onFailure(IllegalStateException("recognizer failed"))
            task
        }
        return task
    }

    @Test
    fun `a failed recognition is reported`() = runTest {
        every { recognizer.process(any<InputImage>()) } answers { finished(null) }
        val failure = runCatching { service.recognizeText(picture) }.exceptionOrNull()
        assertEquals(UserMessage.OCR_FAILED, (failure as? UserFacingException)?.kind)
    }

    @Test
    fun `a picture without text gives empty text`() = runTest {
        val nothing = mockk<Text> {
            every { text } returns ""
            every { textBlocks } returns emptyList()
        }
        every { recognizer.process(any<InputImage>()) } answers { finished(nothing) }
        assertEquals("", service.recognizeText(picture))
    }
}
