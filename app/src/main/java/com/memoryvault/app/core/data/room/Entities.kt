package com.memoryvault.app.core.data.room

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Fts4
import androidx.room.FtsOptions
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "memories", indices = [Index(value = ["sourceUri"])])
data class MemoryEntity(
    @PrimaryKey val id: String,
    val filename: String,
    val title: String,
    val uploadDate: Long,
    val modifiedDate: Long,
    val mimeType: String,
    val size: Long,
    val tags: String,
    val userNote: String,
    val ocrText: String,
    val extractedText: String,
    val chunkIds: String,
    val localPath: String,
    val status: String,
    val type: String,
    val errorMessage: String,
    val sourceUri: String = "",
    val capturedDate: Long = 0L,
    val origin: String = "CAPTURED",
    val chunkerVersion: Int = 1,
)

/** A report of a wrong, missing or harmful answer, kept on the phone until the person sends it (see AnswerReports). */
@Entity(tableName = "answer_reports")
data class AnswerReportEntity(
    @PrimaryKey val id: String,
    val question: String,
    val answer: String,
    val sourceIds: String,
    val reason: String,
    val note: String,
    val createdAt: Long,
    val appVersion: String,
)

/**
 * A fact read from an item: a value of its text with the role it plays ("due_date", "amount_due") and where it is. The value
 * is always a stretch of the item's own text ([start], [end] are character offsets in the text the item's chunks were made
 * from); the model only chose the role. Facts are never edited: a newer fact of the same document type, role and account or
 * reference number ends the validity of the older one ([validTo], [supersededBy]) and both stay. [normalized] is a date in
 * milliseconds or an amount in minor units. See ml/facts and docs/review-fixes/IMPLEMENTATION_PLAN.md, P11.
 */
@Entity(
    tableName = "facts",
    foreignKeys = [ForeignKey(entity = MemoryEntity::class, parentColumns = ["id"], childColumns = ["memoryId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["memoryId"]), Index(value = ["docType", "role"])],
)
data class FactEntity(
    @PrimaryKey val id: String,
    val memoryId: String,
    val chunkId: String,
    val role: String,
    val docType: String,
    val valueText: String,
    val start: Int,
    val end: Int,
    val normalized: Long?,
    val validFrom: Long,
    val validTo: Long?,
    val supersededBy: String?,
    val createdAt: Long,
)

@Entity(tableName = "chunks")
data class ChunkEntity(
    @PrimaryKey val id: String,
    val text: String,
    val fileId: String,
    val chunkIndex: Int,
    val embeddingBlob: ByteArray? = null,
    /**
     * Which embedding model (and prompt format) produced [embeddingBlob], so vectors of different
     * models are never compared and a model change can be rebuilt without losing the old vectors
     * until the new ones exist. Empty when there is no vector.
     */
    val embeddingModel: String = "",
)




/**
 * Full-text index of the chunks' text (external content: the text itself stays in `chunks`, and Room keeps the index in
 * step with triggers). Keyword search uses it instead of `LIKE '%word%'`, which read every chunk for every word.
 */
@Fts4(contentEntity = ChunkEntity::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "chunks_fts")
data class ChunkFtsEntity(
    val text: String,
)

/** Full-text index of what is searchable about an item: its names, tags, note and text. */
@Fts4(contentEntity = MemoryEntity::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "memories_fts")
data class MemoryFtsEntity(
    val filename: String,
    val title: String,
    val tags: String,
    val userNote: String,
    val ocrText: String,
    val extractedText: String,
)

/**
 * A calendar day written in a chunk's text ("due 28 October 2026"), as local midnight in milliseconds, so a question about
 * a period ("which bills are due this week") can find the chunks whose own dates fall in it. A chunk that has been read and
 * holds no date has one row with [NO_DATE]. Rows go with their chunk.
 */
@Entity(
    tableName = "chunk_dates",
    primaryKeys = ["chunkId", "day"],
    foreignKeys = [ForeignKey(entity = ChunkEntity::class, parentColumns = ["id"], childColumns = ["chunkId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["day"])],
)
data class ChunkDateEntity(
    val chunkId: String,
    val day: Long,
) {
    companion object {
        const val NO_DATE = -1L
    }
}

@Entity(tableName = "models")
data class ModelEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String,
    val ramRequirement: String,
    val sizeBytes: Long,
    val downloadUrl: String,
    val status: String,
    val isActive: Boolean,
    val localPath: String,
    val downloadProgress: Int,
    val kind: String = "LLM",
)

@Entity(tableName = "indexed_folders")
data class IndexedFolderEntity(
    @PrimaryKey val uri: String,
    val displayName: String,
    val addedDate: Long,
    val lastScanDate: Long,
)

/** A saved vector and which chunk and item it belongs to; what the vector store needs to build its index. */
class EmbeddingRow(
    val rowId: Long,
    val id: String,
    val fileId: String,
    val embeddingBlob: ByteArray,
)
