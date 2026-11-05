package com.memoryvault.app.quality

import android.content.Context
import androidx.test.platform.app.InstrumentationRegistry
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.room.Room
import com.memoryvault.app.PdfFixtures
import com.memoryvault.app.core.common.date.DateAnnotator
import com.memoryvault.app.core.common.date.DateResolver
import com.memoryvault.app.core.common.date.IcuRelativeDates
import com.memoryvault.app.core.data.prefs.SettingsDataStore
import com.memoryvault.app.core.data.repository.MemoryRepositoryImpl
import com.memoryvault.app.core.data.room.MemoryVaultDatabase
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.MemoryStatus
import com.memoryvault.app.core.domain.model.MemoryType
import com.memoryvault.app.core.domain.model.ModelInfo
import com.memoryvault.app.core.domain.model.ModelKind
import com.memoryvault.app.core.domain.repository.FileStorageRepository
import com.memoryvault.app.core.domain.repository.ModelRepository
import com.memoryvault.app.ml.embedding.TextEmbedderEngine
import com.memoryvault.app.ml.ocr.OcrService
import com.memoryvault.app.ml.ocr.PdfTextExtractor
import com.memoryvault.app.ml.rag.AnswerRequest
import com.memoryvault.app.core.data.room.toDomain
import com.memoryvault.app.ml.rag.Chunker
import com.memoryvault.app.ml.rag.EvidenceSelector
import com.memoryvault.app.ml.rag.ChunkKeywordSearch
import com.memoryvault.app.ml.rag.EmbeddingService
import com.memoryvault.app.ml.rag.LlmService
import com.memoryvault.app.ml.rag.PromptBuilder
import com.memoryvault.app.ml.rag.RetrievalPipeline
import com.memoryvault.app.ml.storage.ChunkDateIndexer
import com.memoryvault.app.ml.storage.FileProcessingService
import com.memoryvault.app.ml.vector.VectorStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.flow.first
import java.io.File
import java.util.Calendar
import java.util.Locale

/** A fully wired copy of the app's search and answer path over the [Corpus], using the real engines. */
class QualityHarness private constructor(val context: Context, private val docs: List<Doc>, private val embedderFile: File?, private val databaseName: String?) {

    /** The stages of the last answer: model (raw generator output), answer (after the no-answer check), verifier, snapped. */
    private val stages = LinkedHashMap<String, StringBuilder>()

    @Volatile
    private var answerStarted = 0L

    lateinit var db: MemoryVaultDatabase
    lateinit var pipeline: RetrievalPipeline
    lateinit var llm: LlmService
    lateinit var store: VectorStore
    lateinit var engine: TextEmbedderEngine
    lateinit var keywordSearch: ChunkKeywordSearch
    lateinit var promptBuilder: PromptBuilder
    private lateinit var repository: MemoryRepositoryImpl
    private lateinit var service: FileProcessingService

    /** The LiteRT-LM model the app downloads (-e answerModel <file in models/> tries another, such as a larger Gemma). */
    val modelFile: File get() {
        val other = InstrumentationRegistry.getArguments().getString("answerModel")
        return File(context.filesDir, if (other != null) "models/$other" else "models/$MODEL_ID.litertlm")
    }
    val modelAvailable: Boolean get() = modelFile.exists() && modelFile.length() > 1_000_000_000L

    private suspend fun build(): QualityHarness {
        // A name: an encrypted file, as in the app, that outlives the test (restart tests). Otherwise it exists only in memory.
        db = if (databaseName != null) com.memoryvault.app.di.DatabaseModule.build(context, databaseName) else Room.inMemoryDatabaseBuilder(context, MemoryVaultDatabase::class.java).build()
        // -e sharedEngine on: the engine of the app itself, as in real use, instead of a second one beside it.
        val shared = InstrumentationRegistry.getArguments().getString("sharedEngine") == "on"
        engine = if (shared) {
            val app = context.applicationContext as com.memoryvault.app.MemoryVaultApplication
            kotlinx.coroutines.withTimeoutOrNull(30_000L) { app.embeddingModel.state.first { it is com.memoryvault.app.ml.model.EmbeddingModelState.Ready } }
            app.textEmbedder
        } else {
            TextEmbedderEngine(context)
        }
        // -e embedder <file name in the app's files folder> tries another embedding model.
        if (!shared) {
            InstrumentationRegistry.getArguments().getString("embedder")?.let { engine.useModel(File(context.filesDir, it)) }
            embedderFile?.let { engine.useModel(it) }
        }
        // EmbeddingGemma 2 (a .litertlm file) only: -e dim 768|512|256|128 sets the vector length, -e prefix qa uses the question-answering task text for questions.
        InstrumentationRegistry.getArguments().getString("dim")?.toIntOrNull()?.let { engine.outputDimension = it }
        if (InstrumentationRegistry.getArguments().getString("prefix") == "qa") engine.queryPrefix = TextEmbedderEngine.V2_QUERY_PREFIX_QA
        val embeddings = EmbeddingService(engine)
        store = VectorStore(embeddings, db.chunkDao())
        val storage = object : FileStorageRepository {
            override suspend fun copyUriToInternal(uri: Uri, filename: String) = error("unused")
            override suspend fun readFile(path: String) = File(path).readBytes()
            override suspend fun deleteFile(path: String) { File(path).delete() }
            override suspend fun getStorageUsed() = 0L
            override fun getFilesDir() = context.filesDir.absolutePath
        }
        repository = MemoryRepositoryImpl(db, db.memoryDao(), db.chunkDao(), store, storage)
        val ocr = OcrService(context)
        service = FileProcessingService(
            context, db, repository, storage, db.chunkDao(), ocr, PdfTextExtractor(context, ocr),
            // -e chunker tokens: chunks sized to the search model's token limit (task P4.1).
            Chunker().apply { useTokenBudget = InstrumentationRegistry.getArguments().getString("chunker") == "tokens" }, embeddings, store,
            ChunkDateIndexer(DateResolver(IcuRelativeDates(listOf(Locale.ENGLISH)), listOf(Locale.ENGLISH)), db.chunkDao()),
            // -e pacing off: no rests between items, to compare.
            if (InstrumentationRegistry.getArguments().getString("pacing") == "off") com.memoryvault.app.ml.storage.IndexingPacer(pauseMillis = 0) else com.memoryvault.app.ml.storage.IndexingPacer(),
        )

        val dir = File(context.cacheDir, "quality").apply { deleteRecursively(); mkdirs() }
        for (doc in docs) {
            val (bytes, mime, type) = when (doc.kind) {
                Kind.TEXT -> Triple(doc.lines.joinToString("\n").toByteArray(), "text/plain", MemoryType.TEXT)
                Kind.IMAGE -> Triple(png(doc.lines), "image/png", MemoryType.IMAGE)
                Kind.PDF -> Triple(if (doc.fontSize > 0) PdfFixtures.compact(doc.pdfPages, doc.fontSize, doc.leading) else PdfFixtures.simple(*doc.pdfPages.toTypedArray()), "application/pdf", MemoryType.PDF)
                Kind.SCAN_PDF -> Triple(PdfFixtures.scanned(doc.pdfPages), "application/pdf", MemoryType.PDF)
            }
            val file = File(dir, doc.name).apply { writeBytes(bytes) }
            val saved = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, -doc.daysAgo)
                set(Calendar.HOUR_OF_DAY, 12)
            }.timeInMillis
            repository.insertMemory(
                MemoryItem(
                    id = doc.name, filename = doc.name, title = doc.name.substringBeforeLast('.'),
                    uploadDate = saved, modifiedDate = saved, mimeType = mime, size = bytes.size.toLong(),
                    userNote = doc.note, localPath = file.absolutePath, status = MemoryStatus.PROCESSING,
                    type = type, capturedDate = saved,
                ),
            )
            service.processFile(doc.name)
        }

        val locales = listOf(Locale.ENGLISH)
        val dates = IcuRelativeDates(locales)
        val resolver = DateResolver(dates, locales)
        keywordSearch = ChunkKeywordSearch(db.chunkDao(), db.memoryDao())

        val models = object : ModelRepository {
            override fun getModels(): Flow<List<ModelInfo>> = emptyFlow()
            override suspend fun getActiveModel(kind: ModelKind) = getModelById(MODEL_ID)
            override suspend fun setActiveModel(modelId: String, kind: ModelKind) = Unit
            override suspend fun updateModel(model: ModelInfo) = Unit
            override suspend fun getModelById(id: String) = ModelInfo(
                id = id, name = "Gemma 4", description = "", ramRequirement = "", sizeBytes = modelFile.length(),
                downloadUrl = "", localPath = modelFile.absolutePath,
            )
            override fun getAvailableModels() = emptyList<ModelInfo>()
        }
        val settings = SettingsDataStore(context)
        settings.setActiveModel(MODEL_ID)
        llm = LlmService(context, models, settings)
        // -e constrain on makes the one-word judgements answer under an enforced format (regex), to measure it.
        llm.constrainedJudgements = InstrumentationRegistry.getArguments().getString("constrain") == "on"
        // -e greedy off: judgements sampled as before patch 05. -e evidence prompt: values checked against the whole prompt as before patch 01.
        // Runtime tuning (task P5.3): -e temperature 0 | 0.3 | 1.0, -e maxTokens 2048, -e speculative on|off, -e bench on (logs LiteRtBench).
        InstrumentationRegistry.getArguments().let { args ->
            args.getString("temperature")?.toDoubleOrNull()?.let { com.memoryvault.app.ml.llm.LiteRtGenerator.temperature = it }
            args.getString("maxTokens")?.toIntOrNull()?.let { com.memoryvault.app.ml.llm.LiteRtGenerator.maxContextTokens = it }
            when (args.getString("speculative")) { "on" -> true; "off" -> false; else -> null }
                .let { com.memoryvault.app.ml.llm.LiteRtGenerator.speculativeDecoding = it }
            com.memoryvault.app.ml.llm.LiteRtGenerator.benchmark = args.getString("bench") == "on"
            // -e backend cpu: LiteRT-LM on the CPU only (the path a phone without a usable GPU takes).
            com.memoryvault.app.ml.llm.LiteRtGenerator.forceCpu = args.getString("backend") == "cpu"
            // -e activation f32 | f16: the number type of the activations (the GPU's precision; see LiteRtGenerator.activationDataType).
            com.memoryvault.app.ml.llm.LiteRtGenerator.activationDataType = when (args.getString("activation")) {
                "f32" -> com.google.ai.edge.litertlm.ActivationDataType.FLOAT32
                "f16" -> com.google.ai.edge.litertlm.ActivationDataType.FLOAT16
                else -> null
            }
        }
        // -e levels on: labels answers found / possibly right (task P5.2), to measure what the slot check catches.
        llm.answerLevels = InstrumentationRegistry.getArguments().getString("levels") == "on"
        llm.greedyJudgements = InstrumentationRegistry.getArguments().getString("greedy") != "off"
        llm.verifyEvidenceOnly = InstrumentationRegistry.getArguments().getString("evidence") != "prompt"
        // -e snap on: a garbled number is repaired to the value of the saved text before the answer is checked (ValueSnapper).
        llm.snapValues = InstrumentationRegistry.getArguments().getString("snap") == "on"
        // -e trace on: every stage of the answer text goes to the log (tag STREAM), to find where letters are lost.
        // Every run keeps the stages of the last answer (see OutcomeLog.stageSource); -e trace on also writes them to the log.
        val traceOn = InstrumentationRegistry.getArguments().getString("trace") == "on"
        llm.streamTrace = { stage, text ->
            if (stage != "typed") synchronized(stages) {
                // Time to the first token of the answer, from the start of its generation (see answer()).
                if (stage == "model" && "model" !in stages && answerStarted > 0) stages["ttftMs"] = StringBuilder((System.nanoTime() - answerStarted).div(1_000_000).toString())
                stages.getOrPut(stage) { StringBuilder() }.append(text)
            }
            if (traceOn) android.util.Log.i("STREAM", "$stage|" + text.replace("\n", "\\n"))
        }
        OutcomeLog.stageSource = { synchronized(stages) { stages.mapValues { it.value.toString() } } }
        if (traceOn) com.memoryvault.app.ml.llm.LiteRtGenerator.trace = { event -> android.util.Log.i("STREAM", "library|$event") }
        promptBuilder = PromptBuilder(DateAnnotator(resolver, dates))
        // -e notice off: the instructions without the sentence that says the saved text is data (task P3.1).
        promptBuilder.dataNotice = InstrumentationRegistry.getArguments().getString("notice") != "off"
        // -e header on: each chunk after an item's first carries the item's first line in its source line.
        promptBuilder.headerLine = InstrumentationRegistry.getArguments().getString("header") == "on"
        // -e ungroup on: amounts without grouping commas in the prompt, grouped again in the shown answer.
        promptBuilder.ungroupAmounts = InstrumentationRegistry.getArguments().getString("ungroup") == "on"
        llm.regroupAmounts = promptBuilder.ungroupAmounts
        pipeline = RetrievalPipeline(
            store, db.memoryDao(), db.chunkDao(), keywordSearch,
            promptBuilder, resolver, llm,
            com.memoryvault.app.ml.rag.VocabularyIndex(db.chunkDao()),
        )
        // -e top 5 measures the earlier five-chunk prompt.
        InstrumentationRegistry.getArguments().getString("top")?.toIntOrNull()?.let { pipeline.topChunks = it }
        // -e dates off measures the app without the dates written inside the items.
        pipeline.datesInItems = InstrumentationRegistry.getArguments().getString("dates") != "off"
        // -e expansion off stops the model from rewriting questions that share no rare word with the saved text;
        // -e correctedDense off drops the second semantic search on the spell-corrected question (both for the near-miss ablation).
        pipeline.useExpansion = InstrumentationRegistry.getArguments().getString("expansion") != "off"
        pipeline.useCorrectedDense = InstrumentationRegistry.getArguments().getString("correctedDense") != "off"
        // -e pointers on: answers are written through value pointers (the model names values by tag number, the app writes them from the saved text).
        pipeline.useValuePointers = InstrumentationRegistry.getArguments().getString("pointers") == "on"
        // -e contextTokens N | off: another context budget in estimated tokens, or the earlier 4,000 characters.
        InstrumentationRegistry.getArguments().getString("contextTokens")?.let { pipeline.contextTokenBudget = it.toIntOrNull() }
        // -e perFile off | N: how many chunks of one file may reach the answer (default 2, task P6.2).
        InstrumentationRegistry.getArguments().getString("perFile")?.let { pipeline.perFileLimit = it.toIntOrNull() }
        return this
    }

    /** The background re-embedding the app runs after the search model changed (FileProcessingService.reindexIfNeeded). */
    suspend fun reindex() = service.reindexIfNeeded()

    /** An item as the app saves it before reading it: [file] kept, status PROCESSING. */
    suspend fun addPending(file: File, type: MemoryType, mime: String) {
        val now = System.currentTimeMillis()
        repository.insertMemory(
            MemoryItem(
                id = file.name, filename = file.name, title = file.name.substringBeforeLast('.'), uploadDate = now, modifiedDate = now,
                mimeType = mime, size = file.length(), userNote = "", localPath = file.absolutePath, status = MemoryStatus.PROCESSING,
                type = type, capturedDate = now,
            ),
        )
    }

    /** Reads an item that was saved earlier, as the background work does. */
    suspend fun process(id: String) = service.processFile(id)

    /** Saves a real image file as an item, saved at [savedMillis], and reads it as the app does. */
    suspend fun addImage(file: File, savedMillis: Long) {
        repository.insertMemory(
            MemoryItem(
                id = file.name, filename = file.name, title = file.name.substringBeforeLast('.'),
                uploadDate = savedMillis, modifiedDate = savedMillis, mimeType = "image/jpeg", size = file.length(),
                userNote = "", localPath = file.absolutePath, status = MemoryStatus.PROCESSING,
                type = MemoryType.IMAGE, capturedDate = savedMillis,
            ),
        )
        service.processFile(file.name)
    }

    /**
     * Saves [bytes] as an item of the given kind and runs the real processing on it; returns the item as it ended up
     * (READY, or ERROR with its message). For files that are not what their name says.
     */
    suspend fun addRaw(name: String, bytes: ByteArray, mime: String, type: MemoryType): MemoryItem {
        val dir = File(context.cacheDir, "quality").apply { mkdirs() }
        val file = File(dir, name).apply { writeBytes(bytes) }
        val now = System.currentTimeMillis()
        repository.insertMemory(
            MemoryItem(
                id = name, filename = name, title = name.substringBeforeLast('.'),
                uploadDate = now, modifiedDate = now, mimeType = mime, size = bytes.size.toLong(),
                localPath = file.absolutePath, status = MemoryStatus.PROCESSING, type = type, capturedDate = now,
            ),
        )
        service.processFile(name)
        return repository.getMemoryById(name)!!
    }

    /** What the user would see for [question]: the retrieval result and the model's streamed answer. */
    suspend fun answer(question: String): Pair<com.memoryvault.app.core.domain.model.RetrievalResult, String> {
        val trimmed = question.trim()
        synchronized(stages) { stages.clear() }
        llm.ensureModelLoaded()
        val retrieval = pipeline.retrieve(trimmed)
        val text = StringBuilder()
        var request = AnswerRequest(retrieval.augmentedPrompt, trimmed, retrieval.chunks, retrieval.listing, retrieval.several, retrieval.itemNames, retrieval.datesChecked, retrieval.highlightWords, retrieval.evidence, retrieval.pointers)
        // -e mode select: first choose the lines that hold the answer (several asks, shuffled), then answer from those only.
        // -e mode gate: the same choice only decides whether to answer; the answer is then written from the full text.
        val mode = InstrumentationRegistry.getArguments().getString("mode")
        val select = mode == "select" || mode == "gate"
        if (select && retrieval.listing == null && retrieval.dateNote == null && retrieval.chunks.isNotEmpty()) {
            val memories = retrieval.chunks.map { it.fileId }.distinct().mapNotNull { db.memoryDao().getMemoryById(it)?.toDomain() }
            val selection = EvidenceSelector { prompt, tokens -> llm.complete(prompt, tokens) }
                .select(trimmed, retrieval.chunks, memories.associate { it.id to it.filename })
            android.util.Log.i("SELECT", "${trimmed} | votes=${selection.votes} | abstained=${selection.abstained} | " +
                selection.lines.joinToString(" // ") { "${it.sourceName}: ${it.text}" })
            if (selection.abstained) return retrieval to llm.notFoundMessage
            if (mode == "select") {
                val chosen = selection.lines.map { it.chunk.copy(text = it.text) }
                request = AnswerRequest(promptBuilder.buildPrompt(trimmed, chosen, memories), trimmed, chosen, null, evidence = promptBuilder.buildEvidence(trimmed, chosen, memories))
            }
        }
        answerStarted = System.nanoTime()
        llm.generateStream(request).collect { text.append(it) }
        // The prompt as sent, in characters, next to the time to first token.
        synchronized(stages) {
            stages["promptChars"] = StringBuilder(request.prompt.length.toString())
            // The whole answer, from the start of its generation to its last word (time to first token plus writing).
            stages["answerMs"] = StringBuilder(((System.nanoTime() - answerStarted) / 1_000_000).toString())
        }
        return retrieval to text.toString()
    }

    fun png(lines: List<String>): ByteArray {
        val bitmap = Bitmap.createBitmap(1200, 150 + lines.size * 90, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val paint = Paint().apply {
            color = Color.BLACK
            textSize = 56f
            isAntiAlias = true
        }
        lines.forEachIndexed { i, line -> canvas.drawText(line, 40f, 100f + i * 90f, paint) }
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    companion object {
        const val MODEL_ID = "gemma-4-e2b-it-litertlm"

        suspend fun create(context: Context, docs: List<Doc> = Corpus.docs, embedderFile: File? = null, databaseName: String? = null): QualityHarness = QualityHarness(context, docs, embedderFile, databaseName).build()

        /**
         * Does [answer] contain what [expected] says, however it is written? Amounts and times are compared
         * without grouping commas and leading zeros ("9,600" is "9600", "07:15" is "7:15"), and when the
         * expected text has several words they may come in any order, so "17 november 2026" is found in
         * "November 17 2026". A wrong value or a missing one still fails.
         */
        fun contains(answer: String, expected: String): Boolean {
            val a = normalise(answer)
            val e = normalise(expected)
            if (a.contains(e)) return true
            val answerWords = words(a).toSet()
            val expectedWords = words(e)
            return expectedWords.isNotEmpty() && answerWords.containsAll(expectedWords)
        }

        private val GROUPING = Regex("""(?<=\d),(?=\d)""")
        private val NOT_WORD = Regex("""[^\p{L}\p{N}]+""")

        private fun normalise(text: String): String =
            GROUPING.replace(text.lowercase().replace('\u00a0', ' '), "")

        /** The words of [text]; a number loses its leading zeros so "07" and "7" agree. */
        private fun words(text: String): List<String> =
            text.split(NOT_WORD).filter { it.isNotEmpty() }.map { w ->
                if (w.all { it.isDigit() }) w.trimStart('0').ifEmpty { "0" } else w
            }

        /** Does [answer] satisfy [case]? Returns the reasons it does not (empty means it passes). */
        fun judge(case: Case, answer: String, notFoundMessage: String): List<String> {
            val text = answer.lowercase().replace(' ', ' ')
            val said = text.contains("couldn't find") || answer.trim() == notFoundMessage
            val problems = ArrayList<String>()
            when {
                case.notFound -> if (!said) problems.add("should say nothing was found")
                case.emptyDay -> {
                    val ok = said || listOf("nothing", "no items", "didn't", "did not", "not saved", "no documents", "haven't")
                        .any { text.contains(it) }
                    if (!ok) problems.add("should say nothing was saved")
                }
                else -> {
                    if (said) problems.add("said nothing was found")
                    if (case.any.isNotEmpty() && case.any.none { contains(text, it) }) {
                        problems.add("missing any of ${case.any}")
                    }
                    case.all.filter { !contains(text, it) }.forEach { problems.add("missing \"$it\"") }
                }
            }
            case.none.filter { text.contains(it.lowercase()) }.forEach { problems.add("must not contain \"$it\"") }
            if (text.length > 600) problems.add("answer too long (${text.length} characters)")
            return problems
        }
    }
}
