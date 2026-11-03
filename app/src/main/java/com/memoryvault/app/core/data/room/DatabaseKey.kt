package com.memoryvault.app.core.data.room

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Seals a small secret so that only this app on this phone can open it again. */
interface KeyWrapper {
    fun wrap(plain: ByteArray): ByteArray
    fun unwrap(wrapped: ByteArray): ByteArray
}

/** The Keystore no longer holds the key that sealed a secret (the Keystore was reset). */
class MissingKeyException(alias: String) : GeneralSecurityException("No key named $alias in the Keystore")

/**
 * The sealed key could not be opened, but nothing says it is gone: the Keystore can fail for a while after a reboot or
 * an update. The database must not be replaced in that case; the next start tries again.
 */
class KeyUnavailableException(cause: Throwable) : Exception("The database key could not be read right now", cause)

/** [KeyWrapper] backed by an AES key that never leaves the Android Keystore. */
class KeystoreKeyWrapper(private val alias: String = "memoryvault_database_key") : KeyWrapper {

    /** The key under [alias]; made when [create] is true and there is none, otherwise [MissingKeyException]. */
    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        if (!create) throw MissingKeyException(alias)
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
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, key(create = true)) }
        return cipher.iv + cipher.doFinal(plain)
    }

    override fun unwrap(wrapped: ByteArray): ByteArray {
        // Opening must never make a new Keystore key: that would hide a lost key behind a wrong-key error.
        val iv = wrapped.copyOfRange(0, IV_BYTES)
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(128, iv)) }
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
 *
 * Only an error that says the key is gone for good (the Keystore no longer has it, or it opens to the wrong bytes)
 * counts as a lost key. Then [onKeyLost] is called and a new key is made: the old database cannot be read any more,
 * and the app sets it aside and starts empty. The old sealed key is kept under another name, never overwritten, so a
 * mistaken judgement can still be undone. Any other error is retried a few times and then reported as
 * [KeyUnavailableException] without changing anything, because the Keystore can fail for a while after a reboot or an
 * update and replacing the key then would lose every saved item.
 */
class DatabaseKey(
    private val prefs: SharedPreferences,
    private val wrapper: KeyWrapper,
    private val onKeyLost: () -> Unit = {},
    private val random: () -> ByteArray = { ByteArray(KEY_BYTES).also { SecureRandom().nextBytes(it) } },
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
) {
    /** The passphrase as the bytes SQLCipher takes (ASCII, so it can also be written into SQL). */
    @Synchronized
    fun passphrase(): ByteArray {
        val stored = prefs.getString(PREF_KEY, null)
        if (stored != null) {
            var attempt = 0
            while (true) {
                try {
                    return wrapper.unwrap(Base64.decode(stored, Base64.NO_WRAP))
                } catch (e: Exception) {
                    if (isGoneForGood(e)) {
                        Log.e(TAG, "The sealed database key cannot be opened any more", e)
                        break
                    }
                    attempt++
                    if (attempt >= ATTEMPTS) throw KeyUnavailableException(e)
                    Log.w(TAG, "The database key could not be read (attempt $attempt), trying again", e)
                    sleep(RETRY_DELAY_MS * attempt)
                }
            }
            // Kept, not overwritten: costs a few bytes and is the only way back if the judgement above was wrong.
            check(prefs.edit().putString(PREF_LOST_PREFIX + System.currentTimeMillis(), stored).commit()) {
                "The old database key could not be kept"
            }
            onKeyLost()
        }
        val fresh = Base64.encodeToString(random(), Base64.NO_WRAP).toByteArray(Charsets.US_ASCII)
        check(prefs.edit().putString(PREF_KEY, Base64.encodeToString(wrapper.wrap(fresh), Base64.NO_WRAP)).commit()) {
            "The database key could not be saved"
        }
        return fresh
    }

    companion object {
        private const val TAG = "DatabaseKey"
        private const val PREFS = "database_key"
        private const val PREF_KEY = "sealed_key"
        internal const val PREF_LOST_PREFIX = "lost_sealed_key_"
        private const val KEY_BYTES = 32
        internal const val ATTEMPTS = 3
        private const val RETRY_DELAY_MS = 150L

        /**
         * True when [error] (or what caused it) says the sealed key will never open again: the Keystore has no such key,
         * the key was invalidated, the key opens the data to a failed integrity check (a different key), or the stored
         * text itself is damaged. Anything else may pass.
         */
        fun isGoneForGood(error: Throwable): Boolean =
            generateSequence(error) { it.cause }.take(8).any {
                it is MissingKeyException ||
                    it is KeyPermanentlyInvalidatedException ||
                    it is UnrecoverableKeyException ||
                    it is AEADBadTagException ||
                    it is IllegalArgumentException ||
                    it is IndexOutOfBoundsException
            }

        @Volatile
        private var appPassphrase: ByteArray? = null

        fun forApp(context: Context): DatabaseKey = DatabaseKey(
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE),
            KeystoreKeyWrapper(),
            onKeyLost = { DatabaseSafety.recordFailure(context, "The key that protects your saved items was lost. The old data was kept but cannot be opened.") },
        )

        /**
         * The app's passphrase, read from the Keystore once per process. The database is opened in more than one step
         * (conversion, version check, Room), and each would otherwise ask the Keystore again and could meet a passing
         * failure half way through. Throws [KeyUnavailableException] when the Keystore does not answer.
         */
        fun appPassphrase(context: Context): ByteArray =
            appPassphrase ?: synchronized(this) {
                appPassphrase ?: forApp(context.applicationContext).passphrase().also { appPassphrase = it }
            }
    }
}
