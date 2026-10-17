package com.memoryvault.app.core.data.room

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Seals a small secret so that only this app on this phone can open it again. */
interface KeyWrapper {
    fun wrap(plain: ByteArray): ByteArray
    fun unwrap(wrapped: ByteArray): ByteArray
}

/** [KeyWrapper] backed by an AES key that never leaves the Android Keystore. */
class KeystoreKeyWrapper(private val alias: String = "memoryvault_database_key") : KeyWrapper {

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    override fun wrap(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return cipher.iv + cipher.doFinal(plain)
    }

    override fun unwrap(wrapped: ByteArray): ByteArray {
        val iv = wrapped.copyOfRange(0, IV_BYTES)
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }
        return cipher.doFinal(wrapped, IV_BYTES, wrapped.size - IV_BYTES)
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}

/**
 * The passphrase that encrypts the saved items' database.
 *
 * It is random, made once on this phone, and kept only in sealed form (see [KeyWrapper]); it is not
 * tied to the fingerprint, so the vault still opens after the person changes their biometrics.
 * If the sealed key can no longer be opened (the Keystore was reset), [onKeyLost] is called and a
 * new key is made: the old database cannot be read any more, and the app sets it aside and starts empty.
 */
class DatabaseKey(
    private val prefs: SharedPreferences,
    private val wrapper: KeyWrapper,
    private val onKeyLost: () -> Unit = {},
    private val random: () -> ByteArray = { ByteArray(KEY_BYTES).also { SecureRandom().nextBytes(it) } },
) {
    /** The passphrase as the bytes SQLCipher takes (ASCII, so it can also be written into SQL). */
    @Synchronized
    fun passphrase(): ByteArray {
        val stored = prefs.getString(PREF_KEY, null)
        if (stored != null) {
            try {
                return wrapper.unwrap(Base64.decode(stored, Base64.NO_WRAP))
            } catch (e: Exception) {
                onKeyLost()
            }
        }
        val fresh = Base64.encodeToString(random(), Base64.NO_WRAP).toByteArray(Charsets.US_ASCII)
        check(prefs.edit().putString(PREF_KEY, Base64.encodeToString(wrapper.wrap(fresh), Base64.NO_WRAP)).commit()) {
            "The database key could not be saved"
        }
        return fresh
    }

    companion object {
        private const val PREFS = "database_key"
        private const val PREF_KEY = "sealed_key"
        private const val KEY_BYTES = 32

        fun forApp(context: Context): DatabaseKey = DatabaseKey(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
            KeystoreKeyWrapper(),
            onKeyLost = { DatabaseSafety.recordFailure(context, "The key that protects your saved items was lost. The old data was kept but cannot be opened.") },
        )
    }
}
