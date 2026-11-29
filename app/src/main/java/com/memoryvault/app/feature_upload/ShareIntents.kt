package com.memoryvault.app.feature_upload

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Parcelable

/** One thing another app shared with MemoryVault: a file to copy in, or a piece of text to keep as a note. */
sealed interface SharedItem {
    data class File(val uri: Uri, val mimeType: String, val filename: String) : SharedItem
    data class Text(val text: String) : SharedItem
}

/**
 * Reads what another app sent to the share sheet entry of MemoryVault. This activity is open to every app on the phone,
 * so it only trusts what it can check:
 *  - only `content://` addresses are followed (a `file://` address from another app could name a file inside this app's
 *    own private folder, and the app would read it with its own rights);
 *  - the app's own provider is refused for the same reason;
 *  - only images, PDFs and plain text are kept, and no more than [MAX_ITEMS] at a time.
 */
object ShareIntents {

    const val MAX_ITEMS = 20

    /**
     * @param typeOf the type the content provider reports for an address (null if it reports none)
     * @param nameOf the file name the provider reports for an address (null if it reports none)
     * @param ownAuthorityPrefix the start of the authorities of this app's own providers
     */
    fun parse(
        intent: Intent,
        ownAuthorityPrefix: String,
        typeOf: (Uri) -> String?,
        nameOf: (Uri) -> String?,
    ): List<SharedItem> {
        val items = ArrayList<SharedItem>()
        when (intent.action) {
            Intent.ACTION_SEND -> {
                streamOf(intent)?.let { addFile(items, it, intent.type, ownAuthorityPrefix, typeOf, nameOf) }
                    ?: intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() && textType(intent.type) }?.let { items.add(SharedItem.Text(it)) }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                streamsOf(intent).forEach { addFile(items, it, intent.type, ownAuthorityPrefix, typeOf, nameOf) }
            }
        }
        return items.take(MAX_ITEMS)
    }

    private fun addFile(
        into: MutableList<SharedItem>,
        uri: Uri,
        intentType: String?,
        ownAuthorityPrefix: String,
        typeOf: (Uri) -> String?,
        nameOf: (Uri) -> String?,
    ) {
        if (uri.scheme != "content") return
        if (uri.authority.orEmpty().startsWith(ownAuthorityPrefix)) return
        val type = typeOf(uri)?.takeIf { it.isNotBlank() && it != "*/*" } ?: intentType ?: return
        if (!supported(type)) return
        val name = nameOf(uri)?.takeIf { it.isNotBlank() } ?: ("shared" + extensionFor(type))
        into.add(SharedItem.File(uri, type, name))
    }

    fun supported(mimeType: String): Boolean =
        mimeType.startsWith("image/") || mimeType == "application/pdf" || mimeType == "text/plain"

    private fun textType(type: String?) = type == null || type == "text/plain" || type.startsWith("text/")

    private fun extensionFor(mimeType: String) = when {
        mimeType == "application/pdf" -> ".pdf"
        mimeType == "text/plain" -> ".txt"
        mimeType == "image/png" -> ".png"
        mimeType.startsWith("image/") -> ".jpg"
        else -> ""
    }

    @Suppress("DEPRECATION")
    private fun streamOf(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else intent.getParcelableExtra<Parcelable>(Intent.EXTRA_STREAM) as? Uri

    @Suppress("DEPRECATION")
    private fun streamsOf(intent: Intent): List<Uri> =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        else intent.getParcelableArrayListExtra<Parcelable>(Intent.EXTRA_STREAM).orEmpty().filterIsInstance<Uri>()
}
