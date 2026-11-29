package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.common.text.WordTokenizer
import com.memoryvault.app.core.data.room.ChunkDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fixes a mistyped question word using only the words the user has actually saved, so there is
 * no dictionary or word list and it works for any language that has word boundaries.
 *
 * A word is only touched when it appears nowhere in the saved text (a word that is there is never
 * "corrected"), and only to a saved word that is one edit away: a letter inserted, left out,
 * changed, or two neighbouring letters swapped. Candidates must start with the same letter, as
 * search engines require, and the most frequent one wins. Words under six letters and anything
 * containing a digit are left alone, because one edit changes their meaning too often ("plane" is
 * not a typo of "plan", "5521" is not "5522"). Tested on a held-out set, correcting short words
 * did more harm than good. The exception is two neighbouring letters swapped ("htoel", "phoen"),
 * the commonest typing slip: it is corrected from five letters, since a swap that turns an unknown
 * word into a saved word is rarely a coincidence.
 *
 * The lookup uses the "symmetric delete" idea: every saved word is stored under each spelling
 * with one letter removed, so a mistyped word finds its neighbours by removing one letter itself,
 * without comparing against the whole vocabulary.
 */
class SpellCorrector(frequencies: Map<String, Int>) {

    private val frequencies: Map<String, Int> = frequencies
    private val byDeletion = HashMap<String, MutableList<String>>()

    init {
        for (word in frequencies.keys) {
            if (word.length < MIN_INDEXED_LENGTH || word.any { it.isDigit() }) continue
            byDeletion.getOrPut(word) { ArrayList(1) }.add(word)
            for (variant in deletions(word)) byDeletion.getOrPut(variant) { ArrayList(1) }.add(word)
        }
    }

    /** The saved word [word] was probably meant to be, or null when it should be left as typed. */
    fun correction(word: String): String? {
        if (word.length < MIN_SWAPPED_LENGTH || word in frequencies || word.any { it.isDigit() }) return null
        swapped(word)?.let { return it }
        if (word.length < MIN_TYPED_LENGTH) return null
        val candidates = HashSet<String>()
        byDeletion[word]?.let { candidates.addAll(it) }
        for (variant in deletions(word)) byDeletion[variant]?.let { candidates.addAll(it) }
        return candidates
            .filter { it[0] == word[0] && withinOneEdit(word, it) }
            .sortedWith(compareByDescending<String> { frequencies.getValue(it) }.thenBy { it })
            .firstOrNull()
    }

    /** The most frequent saved word that is [word] with two neighbouring letters swapped. */
    private fun swapped(word: String): String? {
        var best: String? = null
        for (i in 0 until word.length - 1) {
            if (word[i] == word[i + 1]) continue
            val chars = word.toCharArray()
            val t = chars[i]; chars[i] = chars[i + 1]; chars[i + 1] = t
            val candidate = String(chars)
            if (candidate[0] != word[0] || candidate !in frequencies) continue
            if (best == null || frequencies.getValue(candidate) > frequencies.getValue(best)) best = candidate
        }
        return best
    }

    private fun deletions(word: String): List<String> =
        word.indices.map { word.removeRange(it, it + 1) }

    companion object {
        /** Shorter typed words are never changed: many real words are one edit from another ("plane", "plan"). */
        const val MIN_TYPED_LENGTH = 6

        /** A word with two neighbouring letters swapped is corrected from this length. */
        const val MIN_SWAPPED_LENGTH = 5

        /** Saved words shorter than this are not offered as corrections. */
        const val MIN_INDEXED_LENGTH = 5

        /** True when [a] and [b] differ by one insertion, deletion, substitution or adjacent swap. */
        fun withinOneEdit(a: String, b: String): Boolean {
            if (a == b) return false
            val diff = a.length - b.length
            if (diff > 1 || diff < -1) return false
            if (diff == 0) {
                val mismatches = a.indices.filter { a[it] != b[it] }
                return when (mismatches.size) {
                    1 -> true
                    2 -> mismatches[1] == mismatches[0] + 1 &&
                        a[mismatches[0]] == b[mismatches[1]] && a[mismatches[1]] == b[mismatches[0]]
                    else -> false
                }
            }
            val (longer, shorter) = if (diff > 0) a to b else b to a
            var i = 0
            while (i < shorter.length && longer[i] == shorter[i]) i++
            return longer.substring(i + 1) == shorter.substring(i)
        }
    }
}

/**
 * Finds other spellings of an identifier that text recognition may have produced. Two words match
 * when they are equal after folding the characters that look alike on a page, so "101" and "1O1"
 * (or "l01") meet. Only words that contain a digit are considered, where such mix-ups happen and
 * where a wrong match costs little.
 *
 * The folding comes from the Unicode confusables data (confusables.txt: capital I, digit 1 and
 * "|" all look like "l"; digit 0 looks like "O"), restricted to the characters that occur in
 * identifiers and applied to lower-cased text.
 */
class ConfusableIndex(words: Collection<String>, private val fold: (String) -> String = ::foldLookAlikes) {

    private val byKey = HashMap<String, MutableList<String>>()

    init {
        for (word in words) {
            if (word.none { it.isDigit() }) continue
            byKey.getOrPut(fold(word)) { ArrayList(1) }.add(word)
        }
    }

    /** Saved words that look like [word] but are spelled differently. */
    fun variants(word: String): List<String> {
        if (word.none { it.isDigit() }) return emptyList()
        return byKey[fold(word)].orEmpty().filter { it != word }
    }

    companion object {
        private val LOOK_ALIKES = mapOf('i' to 'l', '1' to 'l', '|' to 'l', '0' to 'o')

        fun foldLookAlikes(word: String): String =
            word.lowercase().map { LOOK_ALIKES[it] ?: it }.joinToString("")
    }
}

/** What is known about the saved words: how to fix a typo, and which identifiers look alike. */
class Vocabulary(val corrector: SpellCorrector, val confusables: ConfusableIndex)

/**
 * The words in the saved text, kept in memory so questions can be spell-corrected quickly.
 *
 * The saved text is identified by how many chunks there are and the highest row id. When chunks were only added (the count
 * grew by exactly the number of rows after the old highest id), just those are read and their words merged in, so a folder
 * being ingested does not make every question read and tokenise everything. Any other change (a chunk removed, or removed
 * and replaced by the same number, as when an item is re-processed) rebuilds the list from all the text.
 */
@Singleton
class VocabularyIndex @Inject constructor(private val chunkDao: ChunkDao) {

    private val lock = Mutex()
    private var built: Vocabulary? = null
    private var builtCount = -1
    private var builtMaxRowId = -1L
    private val frequencies = HashMap<String, Int>()

    /** How many times the whole saved text has been read to build the list (for tests). */
    var fullRebuilds = 0
        private set

    suspend fun snapshot(): Vocabulary = withContext(Dispatchers.Default) {
        lock.withLock {
            val count = chunkDao.getChunkCount()
            val maxRowId = chunkDao.maxRowId()
            val current = built
            when {
                current != null && count == builtCount && maxRowId == builtMaxRowId -> current
                current != null && count > builtCount && maxRowId > builtMaxRowId && addNewChunks(count) -> publish(count, maxRowId)
                else -> {
                    rebuild()
                    publish(count, chunkDao.maxRowId())
                }
            }
        }
    }

    suspend fun corrector(): SpellCorrector = snapshot().corrector

    private fun publish(count: Int, maxRowId: Long): Vocabulary {
        // The corrector keeps its own copy, so later merges into [frequencies] cannot change an earlier snapshot.
        val vocabulary = Vocabulary(SpellCorrector(HashMap(frequencies)), ConfusableIndex(frequencies.keys.toSet()))
        built = vocabulary
        builtCount = count
        builtMaxRowId = maxRowId
        return vocabulary
    }

    /** Merges the words of the chunks added since the last build; false when the count says something else changed too. */
    private suspend fun addNewChunks(count: Int): Boolean {
        val merged = HashMap(frequencies)
        var after = builtMaxRowId
        var added = 0
        while (true) {
            val rows = chunkDao.getTextsAfter(after, PAGE)
            if (rows.isEmpty()) break
            for (row in rows) addWords(row.text, merged)
            added += rows.size
            after = rows.last().rowId
        }
        if (builtCount + added != count) return false
        frequencies.clear()
        frequencies.putAll(merged)
        return true
    }

    private suspend fun rebuild() {
        fullRebuilds++
        frequencies.clear()
        var after = 0L
        while (true) {
            val rows = chunkDao.getTextsAfter(after, PAGE)
            if (rows.isEmpty()) break
            for (row in rows) addWords(row.text, frequencies)
            after = rows.last().rowId
        }
    }

    private fun addWords(text: String, into: MutableMap<String, Int>) {
        for (word in WordTokenizer.words(text).map { it.text }.toSet()) into.merge(word, 1) { a, b -> a + b }
    }

    private companion object {
        const val PAGE = 500
    }
}
