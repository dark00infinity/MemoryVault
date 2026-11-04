package com.memoryvault.app.core.domain.model

import java.util.UUID

enum class MemoryStatus { PROCESSING, READY, ERROR }

enum class MemoryType {
    IMAGE, PDF, TEXT, OTHER;

    companion object {
        fun fromMime(mimeType: String?): MemoryType = when {
            mimeType == null -> OTHER
            mimeType.startsWith("image/") -> IMAGE
            mimeType == "application/pdf" -> PDF
            mimeType.startsWith("text/") -> TEXT
            else -> OTHER
        }
    }
}

/** How an item came to be saved. Text from files that arrive on their own is held to a lower standard of trust than what the person added. */
enum class MemoryOrigin {
    /** The person took a photo or picked a file in the app. */
    CAPTURED,

    /** Sent to the app from another app's share sheet. */
    SHARED,

    /** Copied in from a watched folder (Screenshots, Downloads): nobody looked at it. */
    AUTO_IMPORTED,

    /** Text the person typed. */
    NOTE,
}

data class MemoryItem(
    val id: String = UUID.randomUUID().toString(),
    val filename: String,
    val title: String,
    val uploadDate: Long = System.currentTimeMillis(),
    val modifiedDate: Long = System.currentTimeMillis(),
    val mimeType: String,
    val size: Long,
    val tags: List<String> = emptyList(),
    val userNote: String = "",
    val ocrText: String = "",
    val extractedText: String = "",
    val chunkIds: List<String> = emptyList(),
    val localPath: String = "",
    val status: MemoryStatus = MemoryStatus.PROCESSING,
    val type: MemoryType = MemoryType.OTHER,
    val errorMessage: String = "",
    val sourceUri: String = "",
    val capturedDate: Long = uploadDate,
    val origin: MemoryOrigin = MemoryOrigin.CAPTURED,
    /** Which chunker made this item's chunks (see ChunkerV2); items with an older one are re-chunked from their stored text. */
    val chunkerVersion: Int = 1,
)

data class Chunk(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val fileId: String,
    val chunkIndex: Int,
    val embedding: FloatArray? = null,
)



data class Source(
    val fileId: String,
    val filename: String,
    val mimeType: String,
    val snippet: String = "",
    val score: Float = 0f,
    /** How the item was saved; a source that arrived on its own is marked as such under the answer. */
    val origin: MemoryOrigin = MemoryOrigin.CAPTURED,
)

data class ModelInfo(
    val id: String,
    val name: String,
    val description: String,
    val ramRequirement: String,
    val sizeBytes: Long,
    val downloadUrl: String,
    val status: ModelStatus = ModelStatus.AVAILABLE,
    val isActive: Boolean = false,
    val localPath: String = "",
    val downloadProgress: Int = 0,
    val kind: ModelKind = ModelKind.LLM,
    // Verified after download, before the file is trusted and loaded into the inference engine. A catalog entry must
    // have one (64 hex digits): the download refuses to start without it. Empty only on rows read back from the database.
    val expectedSha256: String = "",
)

enum class ModelStatus { AVAILABLE, DOWNLOADING, DOWNLOADED }

enum class ModelKind { LLM }

/**
 * The answer to "what did I save on that day": the names of the items saved in [range]. It is
 * a fact read from the database, so it is shown directly instead of asking the language model.
 */
data class SavedListing(
    val filenames: List<String>,
    val range: LongRange,
    /**
     * True when the question named something specific (a topic, a kind of content) that matches
     * nothing saved: the list is then offered as the nearest thing the app can show, with a
     * message saying so, not as the answer.
     */
    val contentNotFound: Boolean = false,
)

/**
 * A prompt in which every amount, date, identifier and quantity of the saved text carries a tag ("Rs 1,184.00 [#12]"), and the
 * values by tag number. The model answers with the tag numbers and the app writes the values from the saved text itself.
 */
class PointerPrompt(val prompt: String, val values: Map<Int, String>)

data class RetrievalResult(
    val chunks: List<Chunk>,
    val sources: List<Source>,
    val augmentedPrompt: String,
    /** Set when the question only asks what was saved in a period; null for content questions. */
    val listing: SavedListing? = null,
    /** The question's words that were used to find the chunks; the screen marks them in the excerpts. */
    val highlightWords: List<String> = emptyList(),
    /** A fact about the period the question names (which items were saved then, or that none were); null when there is no date. */
    val dateNote: String? = null,
    /** True when the question asks for several items (a list) rather than one fact. */
    val several: Boolean = false,
    /** The name of each retrieved item by id. */
    val itemNames: Map<String, String> = emptyMap(),
    /** True when the items were picked for having a date in the period the question names. */
    val datesChecked: Boolean = false,
    /** The part of [augmentedPrompt] that comes from the saved items (see PromptBuilder.buildEvidence); answers are checked against it. */
    val evidence: String = "",
    /** The same question as a value-pointer prompt; set only when the pipeline's useValuePointers flag is on. */
    val pointers: PointerPrompt? = null,
)

data class SearchResult(
    val memoryItem: MemoryItem,
    val score: Float,
    val matchedSnippet: String = "",
)

data class IndexedFolder(
    val uri: String,
    val displayName: String,
    val addedDate: Long = System.currentTimeMillis(),
    val lastScanDate: Long = 0L,
)
