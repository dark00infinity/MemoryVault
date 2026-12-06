package com.memoryvault.app.core.data.room

import android.util.Log

/** The app's database file, as the key upgrade needs to see it. The real one is [SqlCipherKeyedFile]; tests use a fake. */
interface KeyedDatabaseFile {
    fun exists(): Boolean

    /** True when the file opens with [passphrase] and its tables can be read. Must never change or delete the file. */
    fun opensWith(passphrase: ByteArray): Boolean

    /**
     * What the file holds when opened with [passphrase]: its version and the number of rows in every table, or null when
     * it cannot be opened or fails SQLCipher's integrity check. Two equal fingerprints mean the same data.
     */
    fun fingerprint(passphrase: ByteArray): String?

    /** Changes the key of the file from [from] to [to] (SQLCipher's PRAGMA rekey). Throws when it did not work. */
    fun rekey(from: ByteArray, to: ByteArray)

    /** Copies the file aside before it is changed. */
    fun backup()

    /** Puts the copy made by [backup] back in place of the file. */
    fun restoreBackup()

    fun deleteBackup()

    /** Files that were keyed like this one and cannot be opened with another key (the recovery database, an older upgrade copy). They are renamed, not deleted. */
    fun setAsideRelatedFiles()
}

/**
 * Moves the database from the passphrase of the first versions (44 characters of Base64 text, run through 256,000
 * rounds of PBKDF2 at every open) to a raw 256-bit key, which SQLCipher uses as it is. Opening the database then costs
 * the open itself and no key derivation.
 *
 * Re-keying rewrites every page of the file, so it is done with the same care as the other changes to the saved
 * items: the new key is saved (sealed in the Keystore) *before* the file is changed, a copy of the file is made first,
 * the result is opened with the new key and must hold exactly the same rows, and only then does the new key replace the
 * old one. If anything fails the copy is put back and the old passphrase stays in use, so the app starts as before. A
 * crash half way is recognised at the next start by the saved new key.
 */
class KeyUpgrade(private val key: DatabaseKey, private val file: KeyedDatabaseFile) {

    /** The passphrase to open the database with now (after an upgrade, if one was due and worked). */
    fun passphrase(): ByteArray {
        if (key.hasRawKey()) return key.rawPassphrase()
        if (!key.hasLegacyKey()) return key.rawPassphrase() // a new install

        // A key of the first versions is saved and the database has not been moved to the raw key (yet).
        if (!file.exists()) {
            // Nothing to move. Whatever else was keyed with the old passphrase is set aside, and a raw key is made.
            file.setAsideRelatedFiles()
            key.retireLegacy()
            key.dropPending()
            return key.rawPassphrase()
        }

        val pending = key.pendingRawPassphrase()
        if (pending != null && file.opensWith(pending)) {
            // The file was already changed to the pending key but the app stopped before saying so.
            Log.w(TAG, "Finishing a key upgrade that was interrupted")
            key.promotePending()
            file.setAsideRelatedFiles()
            file.deleteBackup()
            return pending
        }

        val legacy = key.passphrase()
        if (!file.opensWith(legacy)) return legacy // damaged, or the key is gone: the caller's recovery handles it

        val before = file.fingerprint(legacy)
        if (before == null) {
            Log.w(TAG, "The database did not pass its check before the upgrade; leaving the key alone")
            return legacy
        }
        val raw = key.startPendingRawKey()
        try {
            file.backup()
            file.rekey(legacy, raw)
            val after = file.fingerprint(raw)
            check(after == before) { "The re-keyed database does not hold the same data ($before / $after)" }
        } catch (e: Exception) {
            Log.e(TAG, "The key upgrade failed; the database stays on the old passphrase", e)
            runCatching { file.restoreBackup() }.onFailure { Log.e(TAG, "The copy made before the upgrade could not be put back", it) }
            runCatching { key.dropPending() }
            return legacy
        }
        key.promotePending()
        file.setAsideRelatedFiles()
        file.deleteBackup()
        Log.i(TAG, "The database now uses a raw key")
        return raw
    }

    private companion object {
        const val TAG = "KeyUpgrade"
    }
}
