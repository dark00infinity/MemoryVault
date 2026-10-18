package com.memoryvault.app.ml.rag

import com.memoryvault.app.core.common.date.DateResolver
import com.memoryvault.app.core.common.text.WordTokenizer
import com.memoryvault.app.core.data.room.ChunkDao
import com.memoryvault.app.core.data.room.MemoryDao
import com.memoryvault.app.core.data.room.toDomain
import com.memoryvault.app.core.domain.model.Chunk
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.RetrievalResult
import com.memoryvault.app.core.domain.model.SavedListing
import com.memoryvault.app.ml.vector.VectorStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Hybrid retrieval:
 * 1. Semantic search over chunk embeddings
 * 2. Keyword search for the question's informative words (chosen from the stored text itself)
 * 3. If the question names a date, the items saved then are added as a third ranking and boosted
 * 4. Reciprocal Rank Fusion of the rankings, then a bounded, de-duplicated context
 *
 * A date in the question is never taken to mean "only that day": "what did I upload today" and
 * "is my bill due today" are told apart by the model reading the context, which holds the items
 * saved that day and the best content matches from any day.
 */
@Singleton
class RetrievalPipeline @Inject constructor(
    private val vectorStore: VectorStore,
    private val memoryDao: MemoryDao,
    private val chunkDao: ChunkDao,
    private val keywordSearch: ChunkKeywordSearch,
    private val promptBuilder: PromptBuilder,
    private val dateResolver: DateResolver,
    private val expander: QueryExpander,
    private val vocabulary: VocabularyIndex,
) {

    suspend fun retrieve(asked: String): RetrievalResult = withContext(Dispatchers.Default) {
        val question = QueryNormalizer.normalize(asked)
        val now = System.currentTimeMillis()
        val mention = dateResolver.resolve(question, now)

        // A word that is in none of the saved text and one typo away from a word that is gets
        // replaced by it ("passprt" becomes "passport"). The words that name the date are left alone.
        val questionWords = WordTokenizer.words(question)
        val vocab = vocabulary.snapshot()
        val spell = vocab.corrector
        val fixed = questionWords.mapIndexed { index, word ->
            val isDate = mention != null && index in mention.firstWord..mention.lastWord
            if (isDate) null else spell.correction(word.text)
        }
        val searchQuestion = if (fixed.all { it == null }) question else applyCorrections(question, questionWords, fixed)

        // The words that name the date ("yesterday", "12 oct") are not content to search for.
        val contentWords = questionWords.mapIndexedNotNull { index, word ->
            if (mention != null && index in mention.firstWord..mention.lastWord) null else fixed[index] ?: word.text
        }

        // The question as typed always gets its own semantic search: a word that is missing from the
        // saved text is often a fine word the user chose ("plane"), not a typo. The corrected
        // question is searched as well and the two rankings are fused.
        val dense = vectorStore.search(question, topK = DENSE_CANDIDATES)
        val correctedDense = if (searchQuestion == question) emptyList() else vectorStore.search(searchQuestion, topK = DENSE_CANDIDATES)
        // Identifiers the text recognition may have misread ("AI-101" saved as "Al-1O1") are searched
        // for under their saved spellings too.
        val misreads = contentWords.flatMap { vocab.confusables.variants(it) }
        val keywordResult = keywordSearch.search(contentWords + misreads)
        val keywordHits = keywordResult.chunks

        // No rare word in common with anything saved (only words like "my" or "where"): ask the
        // model what an answering document would say, and search for those words too. Skipped for
        // day questions and when the plain keyword search found real evidence.
        val expansion = if (!keywordResult.strong && mention == null) expander.expand(question) else emptyList()
        val expandedDense = if (expansion.isEmpty()) emptyList() else vectorStore.search(expansion.joinToString(" "), topK = DENSE_CANDIDATES)
        val expandedKeyword = if (expansion.isEmpty()) emptyList() else keywordSearch.search(expansion).chunks

        val inRangeMemories = mention?.let {
            memoryDao.getMemoriesCapturedBetween(it.range.first, it.range.last + 1, DATE_MEMORIES)
        }.orEmpty()
        val inRangeChunks = inRangeMemories
            .flatMap { chunkDao.getChunksForFile(it.id) }
            .associate { it.id to it.toDomain() }

        val fused = RankFusion.fuse(
            rankings = listOfNotNull(
                dense.map { it.chunkId },
                correctedDense.map { it.chunkId }.takeIf { it.isNotEmpty() },
                keywordHits.map { it.id },
                expandedKeyword.map { it.id }.takeIf { it.isNotEmpty() },
                expandedDense.map { it.chunkId }.takeIf { it.isNotEmpty() },
                // Lets items from the mentioned day surface even when nothing else matched them.
                inRangeChunks.keys.toList().takeIf { it.isNotEmpty() },
            ),
            boostedIds = inRangeChunks.keys,
        )

        // Prompt processing dominates answer latency, so cap both the chunk count and the
        // total characters, and drop chunks whose text is already in the prompt.
        // When a day is asked about and items were saved then, everything else is only support:
        // a couple of the best matches from other days. More than that is filler, and a small
        // model reading filler can answer from it ("saved 12 Aug" is not "12 days ago").
        val inOrder = fused.map { it.first }
        val rankedIds = if (inRangeChunks.isEmpty()) {
            inOrder
        } else {
            val fromThatDay = inOrder.filter { it in inRangeChunks }
            val elsewhere = inOrder.filter { it !in inRangeChunks }.take(MAX_OTHER_CHUNKS_WITH_DATE)
            fromThatDay + inRangeChunks.keys.filter { it !in fromThatDay.toSet() } + elsewhere
        }
        val others = chunkDao.getChunksByIds(rankedIds.take(FINAL_TOP_N * 2).filter { it !in inRangeChunks })
            .associate { it.id to it.toDomain() }
        val selected = ContextSelector.select(
            rankedIds = rankedIds,
            candidates = others + inRangeChunks,
            maxChunks = FINAL_TOP_N,
            charBudget = CONTEXT_CHAR_BUDGET,
            // When a day is asked about, keep one or two chunks per item so every item shows up.
            perFileCap = if (mention != null) 2 else null,
        )

        val dateNote = mention?.let {
            if (inRangeMemories.isNotEmpty()) {
                promptBuilder.savedItemsNote(inRangeMemories.map { memory -> memory.filename })
            } else {
                promptBuilder.nothingSavedNote(it.range)
            }
        }

        // A pure date question with nothing saved then has no real sources: the nearest chunks
        // are only filler. They are left out of the prompt (the model would answer from them) and
        // out of the source list (it would suggest they hold the answer).
        val noEvidence = mention != null && inRangeMemories.isEmpty() && keywordHits.isEmpty()
        // A date and nothing else to look for ("what did I upload today") is a list the database
        // can give exactly; the support chunks from other days would only be noise.
        // A question about a specific thing that matches nothing saved ("which movie did I watch
        // last week") also lands here; the list is then shown with a message saying so.
        val listing = if (mention != null && inRangeMemories.isNotEmpty() && keywordHits.isEmpty()) {
            val onlyAsksForList = contentWords.isEmpty() || expander.asksOnlyForList(question)
            SavedListing(inRangeMemories.map { it.filename }, mention.range, contentNotFound = !onlyAsksForList)
        } else {
            null
        }
        val chunks = when {
            noEvidence -> emptyList()
            listing != null -> selected.filter { it.id in inRangeChunks }
            else -> selected
        }

        val fileIds = chunks.map { it.fileId }.distinct()
        val memories = fileIds.mapNotNull { memoryDao.getMemoryById(it)?.toDomain() }

        // The question's own informative words (chosen from the saved text, so no list), for
        // marking them on screen.
        val highlightWords = keywordResult.keywords.map { it.word }

        RetrievalResult(
            chunks = chunks,
            sources = if (noEvidence) emptyList() else promptBuilder.buildSources(chunks, memories, highlightWords),
            augmentedPrompt = promptBuilder.buildPrompt(question, chunks, memories, dateNote),
            listing = listing,
            highlightWords = highlightWords,
            dateNote = dateNote,
        )
    }

    /** [question] with each corrected word swapped in at its position, the rest untouched. */
    private fun applyCorrections(question: String, words: List<com.memoryvault.app.core.common.text.Word>, fixed: List<String?>): String {
        val out = StringBuilder()
        var last = 0
        words.forEachIndexed { index, word ->
            val replacement = fixed[index] ?: return@forEachIndexed
            out.append(question, last, word.start).append(replacement)
            last = word.end
        }
        return out.append(question, last, question.length).toString()
    }

    fun buildPrompt(question: String, chunks: List<Chunk>, memories: List<MemoryItem>): String {
        return promptBuilder.buildPrompt(question, chunks, memories)
    }

    private companion object {
        const val DENSE_CANDIDATES = 20
        const val FINAL_TOP_N = 5
        const val DATE_MEMORIES = 10
        const val CONTEXT_CHAR_BUDGET = 4000
        const val MAX_OTHER_CHUNKS_WITH_DATE = 2
    }
}
