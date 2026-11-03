package com.memoryvault.app.feature_upload

import android.content.Intent
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ShareIntentsTest {

    private val own = "com.memoryvault.app"

    private fun parse(intent: Intent, types: Map<String, String?> = emptyMap(), names: Map<String, String?> = emptyMap()) =
        ShareIntents.parse(intent, own, typeOf = { types[it.toString()] }, nameOf = { names[it.toString()] })

    private fun send(type: String?, stream: Uri? = null, text: String? = null) = Intent(Intent.ACTION_SEND).apply {
        this.type = type
        stream?.let { putExtra(Intent.EXTRA_STREAM, it) }
        text?.let { putExtra(Intent.EXTRA_TEXT, it) }
    }

    @Test
    fun `a shared screenshot becomes a file with the name and type the sender gave`() {
        val uri = Uri.parse("content://media/external/images/media/42")
        val items = parse(send("image/*", uri), types = mapOf(uri.toString() to "image/png"), names = mapOf(uri.toString() to "Screenshot_1.png"))
        assertEquals(listOf(SharedItem.File(uri, "image/png", "Screenshot_1.png")), items)
    }

    @Test
    fun `a shared pdf keeps its type and gets a name when the sender gives none`() {
        val uri = Uri.parse("content://com.example.files/doc/7")
        val items = parse(send("application/pdf", uri), types = mapOf(uri.toString() to "application/pdf"))
        assertEquals(SharedItem.File(uri, "application/pdf", "shared.pdf"), items.single())
    }

    @Test
    fun `a wildcard type from the sender falls back to the type of the intent`() {
        val uri = Uri.parse("content://x/1")
        val items = parse(send("image/jpeg", uri), types = mapOf(uri.toString() to "*/*"))
        assertEquals("image/jpeg", (items.single() as SharedItem.File).mimeType)
    }

    @Test
    fun `shared text becomes a note`() {
        val items = parse(send("text/plain", text = "Flat 1203, Palm Heights, Gurgaon"))
        assertEquals(listOf(SharedItem.Text("Flat 1203, Palm Heights, Gurgaon")), items)
    }

    @Test
    fun `blank text is ignored`() {
        assertTrue(parse(send("text/plain", text = "   \n")).isEmpty())
    }

    @Test
    fun `several shared images become several files`() {
        val a = Uri.parse("content://m/a")
        val b = Uri.parse("content://m/b")
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(a, b))
        }
        val items = parse(intent, types = mapOf(a.toString() to "image/png", b.toString() to "image/jpeg"))
        assertEquals(listOf("image/png", "image/jpeg"), items.map { (it as SharedItem.File).mimeType })
    }

    @Test
    fun `a file address from another app is never followed`() {
        // A file:// address could name a file inside this app's own private folder.
        val uri = Uri.parse("file:///data/data/com.memoryvault.app/databases/memoryvault.db")
        assertTrue(parse(send("image/*", uri), types = mapOf(uri.toString() to "image/png")).isEmpty())
    }

    @Test
    fun `this app's own provider is refused`() {
        val uri = Uri.parse("content://com.memoryvault.app.fileprovider/camera/camera_1.jpg")
        assertTrue(parse(send("image/*", uri), types = mapOf(uri.toString() to "image/jpeg")).isEmpty())
    }

    @Test
    fun `types the app cannot read are ignored`() {
        val video = Uri.parse("content://m/video")
        val apk = Uri.parse("content://m/apk")
        val items = parse(
            Intent(Intent.ACTION_SEND_MULTIPLE).apply { putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(video, apk)) },
            types = mapOf(video.toString() to "video/mp4", apk.toString() to "application/vnd.android.package-archive"),
        )
        assertTrue(items.isEmpty())
    }

    @Test
    fun `no more than twenty items are taken from one share`() {
        val uris = (1..35).map { Uri.parse("content://m/$it") }
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        assertEquals(ShareIntents.MAX_ITEMS, parse(intent, types = uris.associate { it.toString() to "image/png" }).size)
    }

    @Test
    fun `other actions share nothing`() {
        assertTrue(parse(Intent(Intent.ACTION_VIEW).apply { type = "image/png" }).isEmpty())
    }
}
