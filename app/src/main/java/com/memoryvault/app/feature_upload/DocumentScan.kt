package com.memoryvault.app.feature_upload

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import com.memoryvault.app.R

/**
 * "Scan a document": Google's ML Kit Document Scanner finds the page in the camera picture, straightens and crops it and
 * returns a clean PDF, which is a much better thing to read text from than a photo taken at an angle. The scanner is a
 * Google Play services feature (about 300 KB in the app, the rest is the scanner screen that Play services provides); on
 * a phone without Play services it is not available and the person is told so. The scan itself never leaves the phone.
 *
 * Returns the function to call when the person taps "Scan a document". The PDF [onScanned] gets goes through the same
 * path as any added file (copied in, encrypted, read).
 */
@Composable
fun rememberDocumentScanner(onScanned: (Uri) -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            GmsDocumentScanningResult.fromActivityResultIntent(result.data)?.pdf?.uri?.let(onScanned)
        }
    }
    return {
        val activity = context.findActivity()
        if (activity == null) {
            Toast.makeText(context, R.string.scan_not_available, Toast.LENGTH_SHORT).show()
        } else {
            val options = GmsDocumentScannerOptions.Builder()
                .setGalleryImportAllowed(false)
                .setPageLimit(SCAN_PAGE_LIMIT)
                .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
                .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                .build()
            GmsDocumentScanning.getClient(options)
                .getStartScanIntent(activity)
                .addOnSuccessListener { sender -> launcher.launch(IntentSenderRequest.Builder(sender).build()) }
                .addOnFailureListener { Toast.makeText(context, R.string.scan_not_available, Toast.LENGTH_LONG).show() }
        }
    }
}

private const val SCAN_PAGE_LIMIT = 10

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
