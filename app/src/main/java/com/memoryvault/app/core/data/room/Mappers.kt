package com.memoryvault.app.core.data.room


import com.memoryvault.app.core.domain.model.Chunk
import com.memoryvault.app.core.domain.model.IndexedFolder
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.MemoryOrigin
import com.memoryvault.app.core.domain.model.MemoryStatus
import com.memoryvault.app.core.domain.model.MemoryType
import com.memoryvault.app.core.domain.model.ModelInfo
import com.memoryvault.app.core.domain.model.ModelKind
import com.memoryvault.app.core.domain.model.ModelStatus
import com.memoryvault.app.core.domain.model.Source
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

fun MemoryEntity.toDomain(): MemoryItem = MemoryItem(
    id = id,
    filename = filename,
    title = title,
    uploadDate = uploadDate,
    modifiedDate = modifiedDate,
    mimeType = mimeType,
    size = size,
    tags = parseStringList(tags),
    userNote = userNote,
    ocrText = ocrText,
    extractedText = extractedText,
    chunkIds = parseStringList(chunkIds),
    localPath = localPath,
    status = runCatching { MemoryStatus.valueOf(status) }.getOrDefault(MemoryStatus.PROCESSING),
    type = runCatching { MemoryType.valueOf(type) }.getOrDefault(MemoryType.OTHER),
    errorMessage = errorMessage,
    sourceUri = sourceUri,
    capturedDate = if (capturedDate > 0L) capturedDate else uploadDate,
    origin = runCatching { MemoryOrigin.valueOf(origin) }.getOrDefault(MemoryOrigin.CAPTURED),
    chunkerVersion = chunkerVersion,
)

fun MemoryItem.toEntity(): MemoryEntity = MemoryEntity(
    id = id,
    filename = filename,
    title = title,
    uploadDate = uploadDate,
    modifiedDate = modifiedDate,
    mimeType = mimeType,
    size = size,
    tags = listToString(tags),
    userNote = userNote,
    ocrText = ocrText,
    extractedText = extractedText,
    chunkIds = listToString(chunkIds),
    localPath = localPath,
    status = status.name,
    type = type.name,
    errorMessage = errorMessage,
    sourceUri = sourceUri,
    capturedDate = capturedDate,
    origin = origin.name,
    chunkerVersion = chunkerVersion,
)

fun ChunkEntity.toDomain(): Chunk = Chunk(
    id = id,
    text = text,
    fileId = fileId,
    chunkIndex = chunkIndex,
)

fun Chunk.toEntity(): ChunkEntity = ChunkEntity(
    id = id,
    text = text,
    fileId = fileId,
    chunkIndex = chunkIndex,
)


fun ModelEntity.toDomain(): ModelInfo = ModelInfo(
    id = id,
    name = name,
    description = description,
    ramRequirement = ramRequirement,
    sizeBytes = sizeBytes,
    downloadUrl = downloadUrl,
    status = runCatching { ModelStatus.valueOf(status) }.getOrDefault(ModelStatus.AVAILABLE),
    isActive = isActive,
    localPath = localPath,
    downloadProgress = downloadProgress,
    kind = runCatching { ModelKind.valueOf(kind) }.getOrDefault(ModelKind.LLM),
)

fun ModelInfo.toEntity(): ModelEntity = ModelEntity(
    id = id,
    name = name,
    description = description,
    ramRequirement = ramRequirement,
    sizeBytes = sizeBytes,
    downloadUrl = downloadUrl,
    status = status.name,
    isActive = isActive,
    localPath = localPath,
    downloadProgress = downloadProgress,
    kind = kind.name,
)

fun IndexedFolderEntity.toDomain(): IndexedFolder = IndexedFolder(
    uri = uri,
    displayName = displayName,
    addedDate = addedDate,
    lastScanDate = lastScanDate,
)

fun IndexedFolder.toEntity(): IndexedFolderEntity = IndexedFolderEntity(
    uri = uri,
    displayName = displayName,
    addedDate = addedDate,
    lastScanDate = lastScanDate,
)

private fun parseStringList(value: String): List<String> {
    if (value.isBlank()) return emptyList()
    return runCatching {
        json.parseToJsonElement(value).jsonArray.map { it.jsonPrimitive.contentOrNull.orEmpty() }
    }.getOrDefault(emptyList())
}

private fun listToString(list: List<String>): String {
    return buildJsonArray { list.forEach { add(JsonPrimitive(it)) } }.toString()
}

private fun parseSources(value: String): List<Source> {
    if (value.isBlank()) return emptyList()
    return runCatching {
        json.parseToJsonElement(value).jsonArray.map { obj ->
            val o = obj.jsonObject
            Source(
                fileId = o["fileId"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                filename = o["filename"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                mimeType = o["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                snippet = o["snippet"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                score = o["score"]?.jsonPrimitive?.contentOrNull?.toFloatOrNull() ?: 0f,
            )
        }
    }.getOrDefault(emptyList())
}

private fun sourcesToJson(sources: List<Source>): String {
    return buildJsonArray {
        sources.forEach { s ->
            add(kotlinx.serialization.json.buildJsonObject {
                put("fileId", JsonPrimitive(s.fileId))
                put("filename", JsonPrimitive(s.filename))
                put("mimeType", JsonPrimitive(s.mimeType))
                put("snippet", JsonPrimitive(s.snippet))
                put("score", JsonPrimitive(s.score))
            })
        }
    }.toString()
}


