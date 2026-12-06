package com.memoryvault.app.core.data.repository

import android.content.Context
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.StreamingAead
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import com.google.crypto.tink.streamingaead.StreamingAeadConfig
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Encrypts the stored files with Tink's streaming AEAD (AES-256-GCM with HKDF, in 4 KB segments), the same primitive
 * that androidx.security-crypto's `EncryptedFile` used. That library is deprecated; this class reads and writes the
 * very same format, so files saved by earlier versions of the app are still read without being converted:
 *
 *  - the keyset is the one `EncryptedFile` made, kept in the same preferences file under the same name, and sealed by the
 *    same Android Keystore key (`_androidx_security_master_key_`);
 *  - each file is bound to its own name (the file name is the "associated data"), so a stored file that is renamed, or
 *    copied over another, no longer decrypts.
 *
 * FileCipherCompatibilityTest (on a phone) writes with the old library and reads with this class and the other way round.
 */
class FileCipher(private val context: Context) {

    private val streamingAead: StreamingAead by lazy {
        StreamingAeadConfig.register()
        AndroidKeysetManager.Builder()
            .withSharedPref(context, KEYSET_NAME, KEYSET_PREFS)
            .withKeyTemplate(KeyTemplates.get("AES256_GCM_HKDF_4KB"))
            .withMasterKeyUri("android-keystore://$MASTER_KEY_ALIAS")
            .build()
            .keysetHandle
            .getPrimitive(StreamingAead::class.java)
    }

    /** A stream that encrypts what is written to [file]. The file must not exist yet (an existing one is never overwritten). */
    fun openOutput(file: File): OutputStream {
        require(!file.exists()) { "Refusing to overwrite ${file.name}" }
        return streamingAead.newEncryptingStream(FileOutputStream(file), associatedData(file))
    }

    /** A stream that decrypts [file]; reading fails if the file was changed, renamed or encrypted under another key. */
    fun openInput(file: File): InputStream =
        streamingAead.newDecryptingStream(FileInputStream(file), associatedData(file))

    private fun associatedData(file: File): ByteArray = file.name.toByteArray(Charsets.UTF_8)

    companion object {
        // The names androidx.security-crypto uses; changing any of them would make earlier files unreadable.
        const val KEYSET_NAME = "__androidx_security_crypto_encrypted_file_keyset__"
        const val KEYSET_PREFS = "__androidx_security_crypto_encrypted_file_pref__"
        const val MASTER_KEY_ALIAS = "_androidx_security_master_key_"
    }
}
