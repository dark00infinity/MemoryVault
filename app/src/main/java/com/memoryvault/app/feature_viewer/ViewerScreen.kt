package com.memoryvault.app.feature_viewer

import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import com.memoryvault.app.core.common.ui.Bento
import com.memoryvault.app.core.common.ui.BrutalButton
import com.memoryvault.app.core.common.ui.BrutalSurface
import com.memoryvault.app.core.common.ui.Sticker
import com.memoryvault.app.core.common.ui.accentFor
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Highlight
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.memoryvault.app.R
import com.memoryvault.app.core.common.error.UserMessage
import com.memoryvault.app.core.common.navigation.Route
import com.memoryvault.app.core.common.ui.LoadingScreen
import com.memoryvault.app.core.common.ui.MemoryTile
import com.memoryvault.app.core.common.ui.PlatformFormats
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.MemoryOrigin
import com.memoryvault.app.core.domain.model.MemoryStatus
import com.memoryvault.app.core.domain.model.MemoryType
import com.memoryvault.app.feature_home.AnswerActionChipsRow
import com.memoryvault.app.ml.ocr.ImageOrientation
import kotlinx.coroutines.launch

/** What kind of thing an item is, in a word a person would use. */
@Composable
fun memoryKindLabel(memory: MemoryItem): String = stringResource(
    when {
        memory.origin == MemoryOrigin.NOTE -> R.string.type_note
        memory.type == MemoryType.IMAGE -> R.string.type_photo
        memory.type == MemoryType.PDF -> R.string.type_pdf
        memory.type == MemoryType.TEXT -> R.string.type_text
        else -> R.string.type_file
    },
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ViewerScreen(navController: NavController, memoryId: String, highlight: String = "") {
    val viewModel: ViewerViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showShareDialog by remember { mutableStateOf(false) }
    var redactedPreviewBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var zoomed by remember { mutableStateOf(false) }
    val highlightTerms = remember(highlight) { highlight.split('|').filter { it.isNotBlank() } }
    val proofBoxes = remember(uiState.ocrLayout, highlightTerms) {
        ShareRedactor.matchingBoxes(uiState.ocrLayout, highlightTerms)
    }
    var showProof by remember(highlight) { mutableStateOf(highlight.isNotBlank()) }
    var photoQuestionInput by remember { mutableStateOf("") }
    val memory = uiState.memory
    val text = memory?.let { listOf(it.ocrText, it.extractedText).filter(String::isNotBlank).joinToString("\n\n") }.orEmpty()

    Scaffold(
        topBar = {
            TopAppBar(
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = {},
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { paddingValues ->
        when {
            uiState.isLoading -> LoadingScreen()
            memory == null -> {
                Box(Modifier.fillMaxSize().padding(paddingValues), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.memory_not_found))
                }
            }
            else -> {
                val picture = remember(uiState.imageBytes) {
                    uiState.imageBytes?.let { bytes -> decodeSampledBitmap(bytes, reqSize = 1600)?.let(ImageOrientation.of(bytes)::apply) }
                }
                if (zoomed && picture != null) {
                    ZoomDialog(
                        image = picture.asImageBitmap(),
                        description = memory.title,
                        proofBoxes = if (showProof) proofBoxes else emptyList(),
                    ) { zoomed = false }
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (picture != null) {
                        val imgBitmap = remember(picture) { picture.asImageBitmap() }
                        BrutalSurface(modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerHigh, onClick = { zoomed = true }) {
                            ImageWithProofOverlay(
                                image = imgBitmap,
                                description = memory.title,
                                proofBoxes = if (showProof) proofBoxes else emptyList(),
                                modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                            )
                        }
                        if (proofBoxes.isNotEmpty()) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SuggestionChip(
                                    onClick = { showProof = !showProof },
                                    icon = { Icon(Icons.Filled.Highlight, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    label = { Text(stringResource(R.string.viewer_proof_toggle)) },
                                )
                            }
                        }
                    } else if (memory.type != com.memoryvault.app.core.domain.model.MemoryType.TEXT || text.isBlank()) {
                        // A note or text file is shown in full below, so it needs no picture of its own.
                        MemoryTile(memory, size = 72.dp)
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(memory.title.ifBlank { memory.filename }, style = MaterialTheme.typography.headlineMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Sticker(memoryKindLabel(memory), color = accentFor(memory.type, memory.origin == MemoryOrigin.NOTE))
                            Sticker(PlatformFormats.fileSize(context, memory.size), color = MaterialTheme.colorScheme.surface)
                            Sticker(
                                PlatformFormats.date(context, memory.capturedDate.takeIf { it > 0 } ?: memory.uploadDate),
                                color = MaterialTheme.colorScheme.surface,
                            )
                        }
                    }

                    val tight = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 12.dp)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        BrutalButton(onClick = { navController.navigate(Route.AddNote.createRoute(memory.id)) }, modifier = Modifier.weight(1f), color = Bento.Yellow, padding = tight) {
                            Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(stringResource(R.string.action_edit), fontWeight = FontWeight.ExtraBold, maxLines = 1)
                        }
                        if (text.isNotBlank() || picture != null) {
                            BrutalButton(
                                onClick = {
                                    if (picture != null && uiState.sensitiveLines.isNotEmpty()) {
                                        showShareDialog = true
                                    } else if (picture != null) {
                                        scope.launch {
                                            val uri = viewModel.createShareImageUri(redactSensitive = false)
                                            if (uri != null) {
                                                val send = Intent(Intent.ACTION_SEND)
                                                    .setType("image/jpeg")
                                                    .putExtra(Intent.EXTRA_STREAM, uri)
                                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                runCatching { context.startActivity(Intent.createChooser(send, null)) }
                                            }
                                        }
                                    } else {
                                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                                        runCatching { context.startActivity(Intent.createChooser(send, null)) }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                color = Bento.Mint,
                                padding = tight,
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text(stringResource(R.string.action_share), fontWeight = FontWeight.ExtraBold, maxLines = 1)
                            }
                        }
                        BrutalButton(onClick = { showDeleteDialog = true }, modifier = Modifier.weight(1f), color = Bento.Coral, padding = tight) {
                            Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(stringResource(R.string.action_delete), fontWeight = FontWeight.ExtraBold, maxLines = 1)
                        }
                    }

                    when (memory.status) {
                        MemoryStatus.PROCESSING -> StatusCard {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(12.dp))
                            Text(stringResource(R.string.viewer_reading), style = MaterialTheme.typography.bodyMedium)
                        }
                        MemoryStatus.ERROR -> {
                            val error = UserMessage.fromCode(memory.errorMessage) ?: UserMessage.PROCESSING_FAILED
                            BrutalSurface(modifier = Modifier.fillMaxWidth(), color = Bento.Coral) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(stringResource(error.res, ""), style = MaterialTheme.typography.bodyMedium)
                                    Button(onClick = viewModel::reindex) { Text(stringResource(R.string.viewer_read_again)) }
                                }
                            }
                        }
                        MemoryStatus.READY -> Unit
                    }

                    NoteAndTags(memory, onEdit = { navController.navigate(Route.AddNote.createRoute(memory.id)) })

                    if (uiState.facts.isNotEmpty()) {
                        FactsCard(facts = uiState.facts, actions = uiState.actions)
                    }

                    if (uiState.canAskPhoto) {
                        AskPhotoCard(
                            question = photoQuestionInput,
                            onQuestionChange = { photoQuestionInput = it },
                            isAsking = uiState.isAskingPhoto,
                            answer = when {
                                !uiState.photoAnswer.isNullOrBlank() -> uiState.photoAnswer
                                uiState.photoAnswerNotFound -> stringResource(R.string.viewer_ask_photo_not_found)
                                else -> null
                            },
                            onAsk = { viewModel.askPhoto(photoQuestionInput) },
                        )
                    }

                    if (text.isNotBlank()) ExpandableText(title = stringResource(R.string.viewer_text_title), text = text)

                    DetailsSection(memory, onReadAgain = viewModel::reindex)
                }
            }
        }
    }

    if (showShareDialog) {
        AlertDialog(
            onDismissRequest = { showShareDialog = false },
            title = { Text(stringResource(R.string.viewer_share_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BrutalButton(
                        onClick = {
                            showShareDialog = false
                            scope.launch {
                                val next = viewModel.buildRedactedPreview()
                                if (next != null) {
                                    redactedPreviewBitmap = next
                                } else {
                                    val uri = viewModel.createShareImageUri(redactSensitive = true)
                                    if (uri != null) {
                                        val send = Intent(Intent.ACTION_SEND)
                                            .setType("image/jpeg")
                                            .putExtra(Intent.EXTRA_STREAM, uri)
                                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        runCatching { context.startActivity(Intent.createChooser(send, null)) }
                                    }
                                }
                            }
                        },
                        color = Bento.Mint,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.viewer_share_redacted), fontWeight = FontWeight.ExtraBold)
                    }
                    TextButton(
                        onClick = {
                            showShareDialog = false
                            scope.launch {
                                val uri = viewModel.createShareImageUri(redactSensitive = false)
                                if (uri != null) {
                                    val send = Intent(Intent.ACTION_SEND)
                                        .setType("image/jpeg")
                                        .putExtra(Intent.EXTRA_STREAM, uri)
                                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    runCatching { context.startActivity(Intent.createChooser(send, null)) }
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(R.string.viewer_share_original))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showShareDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    redactedPreviewBitmap?.let { preview ->
        AlertDialog(
            onDismissRequest = { redactedPreviewBitmap = null },
            title = { Text(stringResource(R.string.viewer_share_preview_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Image(
                        bitmap = preview.asImageBitmap(),
                        contentDescription = stringResource(R.string.viewer_share_preview_title),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                    )
                    Text(
                        text = stringResource(R.string.viewer_share_preview_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                BrutalButton(
                    onClick = {
                        redactedPreviewBitmap = null
                        scope.launch {
                            val uri = viewModel.createShareImageUri(redactSensitive = true)
                            if (uri != null) {
                                val send = Intent(Intent.ACTION_SEND)
                                    .setType("image/jpeg")
                                    .putExtra(Intent.EXTRA_STREAM, uri)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                runCatching { context.startActivity(Intent.createChooser(send, null)) }
                            }
                        }
                    },
                    color = Bento.Mint,
                ) {
                    Text(stringResource(R.string.viewer_share_now), fontWeight = FontWeight.ExtraBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { redactedPreviewBitmap = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(stringResource(R.string.delete_memory_title)) },
            text = { Text(stringResource(R.string.delete_memory_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        viewModel.deleteMemory { navController.popBackStack() }
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun StatusCard(content: @Composable () -> Unit) {
    BrutalSurface(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) { content() }
    }
}

/** The person's own note and tags, or an invitation to add some. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoteAndTags(memory: MemoryItem, onEdit: () -> Unit) {
    if (memory.userNote.isBlank() && memory.tags.isEmpty()) {
        TextButton(onClick = onEdit) {
            Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.viewer_add_details_hint))
        }
        return
    }
    BrutalSurface(modifier = Modifier.fillMaxWidth(), onClick = onEdit) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (memory.userNote.isNotBlank()) {
                Sticker(stringResource(R.string.viewer_your_note), color = Bento.Beige)
                Text(memory.userNote, style = MaterialTheme.typography.bodyLarge)
            }
            if (memory.tags.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    memory.tags.forEach { tag -> SuggestionChip(onClick = onEdit, label = { Text(tag) }) }
                }
            }
        }
    }
}

/** The text read from the item, a few lines first; the rest on request. */
@Composable
private fun ExpandableText(title: String, text: String) {
    var expanded by remember { mutableStateOf(false) }
    val long = text.lines().size > PREVIEW_LINES || text.length > PREVIEW_CHARS
    BrutalSurface(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Filled.Notes, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (expanded) Int.MAX_VALUE else PREVIEW_LINES,
                overflow = TextOverflow.Ellipsis,
            )
            if (long) {
                TextButton(onClick = { expanded = !expanded }) {
                    Text(stringResource(if (expanded) R.string.viewer_text_show_less else R.string.viewer_text_show_all))
                    Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

/** File name, size and the like, folded away: a person rarely needs them. */
@Composable
private fun DetailsSection(memory: MemoryItem, onReadAgain: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val context = LocalContext.current
    BrutalSurface(modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { open = !open }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.viewer_details),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
            }
            if (open) {
                HorizontalDivider()
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    DetailRow(stringResource(R.string.detail_filename), memory.filename)
                    DetailRow(stringResource(R.string.detail_type), memory.mimeType)
                    DetailRow(stringResource(R.string.detail_size), PlatformFormats.fileSize(context, memory.size))
                    DetailRow(stringResource(R.string.detail_saved), PlatformFormats.dateTime(context, memory.capturedDate.takeIf { it > 0 } ?: memory.uploadDate))
                    if (memory.status == MemoryStatus.READY) {
                        TextButton(onClick = onReadAgain) { Text(stringResource(R.string.viewer_read_again)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Renders an image with pixel-aligned OCR proof boxes drawn cleanly in Fit coordinates. */
@Composable
private fun ImageWithProofOverlay(
    image: ImageBitmap,
    description: String,
    proofBoxes: List<RectF>,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.Center) {
        Image(
            bitmap = image,
            contentDescription = description,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxWidth(),
        )
        if (proofBoxes.isNotEmpty() && image.width > 0 && image.height > 0) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val scale = minOf(size.width / image.width.toFloat(), size.height / image.height.toFloat())
                val drawnW = image.width * scale
                val drawnH = image.height * scale
                val leftOff = (size.width - drawnW) / 2f
                val topOff = (size.height - drawnH) / 2f
                for (box in proofBoxes) {
                    val l = leftOff + box.left * drawnW
                    val t = topOff + box.top * drawnH
                    val w = (box.right - box.left) * drawnW
                    val h = (box.bottom - box.top) * drawnH
                    drawRect(
                        color = Color(0x55FFEB3B),
                        topLeft = Offset(l, t),
                        size = Size(w, h),
                    )
                    drawRect(
                        color = Color(0xFF1A1A1A),
                        topLeft = Offset(l, t),
                        size = Size(w, h),
                        style = Stroke(width = 3f),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FactsCard(
    facts: List<com.memoryvault.app.core.data.room.FactEntity>,
    actions: List<com.memoryvault.app.feature_home.AnswerAction>,
) {
    BrutalSurface(modifier = Modifier.fillMaxWidth(), color = Bento.Beige) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Sticker(stringResource(R.string.viewer_facts_title), color = Bento.Yellow)
                facts.firstOrNull()?.docType?.takeIf { it != "other" && it != "note" }?.let {
                    Sticker(it.replace('_', ' '), color = Bento.Mint)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                facts.distinctBy { "${it.role}:${it.valueText}" }.take(8).forEach { fact ->
                    val label = fact.role.replace('_', ' ')
                    val oldLabel = stringResource(R.string.viewer_fact_old)
                    val superseded = if (fact.validTo != null) " ($oldLabel)" else ""
                    SuggestionChip(
                        onClick = {},
                        label = { Text("$label: ${fact.valueText}$superseded", maxLines = 1) },
                    )
                }
            }
            if (actions.isNotEmpty()) {
                AnswerActionChipsRow(actions = actions)
            }
        }
    }
}

@Composable
private fun AskPhotoCard(
    question: String,
    onQuestionChange: (String) -> Unit,
    isAsking: Boolean,
    answer: String?,
    onAsk: () -> Unit,
) {
    BrutalSurface(modifier = Modifier.fillMaxWidth(), color = Bento.Sky) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.viewer_ask_photo_hint), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = question,
                    onValueChange = onQuestionChange,
                    placeholder = { Text(stringResource(R.string.viewer_ask_photo_hint)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                BrutalButton(onClick = onAsk, enabled = !isAsking && question.isNotBlank(), color = Bento.Yellow) {
                    if (isAsking) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Text(stringResource(R.string.action_ask), fontWeight = FontWeight.ExtraBold)
                    }
                }
            }
            if (!answer.isNullOrBlank()) {
                Text(text = answer, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/** The photo full screen: pinch to zoom, drag to move, tap the cross to leave. */
@Composable
private fun ZoomDialog(
    image: ImageBitmap,
    description: String,
    proofBoxes: List<RectF> = emptyList(),
    onClose: () -> Unit,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        var scale by remember { mutableFloatStateOf(1f) }
        var offsetX by remember { mutableFloatStateOf(0f) }
        var offsetY by remember { mutableFloatStateOf(0f) }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            ImageWithProofOverlay(
                image = image,
                description = description,
                proofBoxes = proofBoxes,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 6f)
                            if (scale == 1f) {
                                offsetX = 0f
                                offsetY = 0f
                            } else {
                                offsetX += pan.x
                                offsetY += pan.y
                            }
                        }
                    }
                    .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offsetX, translationY = offsetY),
            )
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_close), tint = Color.White)
            }
        }
    }
}

private const val PREVIEW_LINES = 6
private const val PREVIEW_CHARS = 400

/** Decodes at the smallest power-of-two sample size that still covers [reqSize], avoiding a full-resolution decode for large photos. */
private fun decodeSampledBitmap(bytes: ByteArray, reqSize: Int): android.graphics.Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sampleSize = 1
    while (bounds.outWidth / (sampleSize * 2) >= reqSize || bounds.outHeight / (sampleSize * 2) >= reqSize) {
        sampleSize *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}
