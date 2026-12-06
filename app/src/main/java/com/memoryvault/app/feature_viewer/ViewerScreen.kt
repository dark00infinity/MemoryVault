package com.memoryvault.app.feature_viewer

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.memoryvault.app.R
import com.memoryvault.app.core.common.error.UserMessage
import com.memoryvault.app.core.common.ui.LoadingScreen
import com.memoryvault.app.core.common.ui.PlatformFormats
import com.memoryvault.app.core.domain.model.MemoryStatus
import com.memoryvault.app.core.domain.model.MemoryType

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewerScreen(navController: NavController, memoryId: String) {
    val viewModel: ViewerViewModel = hiltViewModel()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showDeleteDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(uiState.memory?.title ?: stringResource(R.string.viewer_title)) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    val memory = uiState.memory
                    if (memory != null && memory.status != MemoryStatus.PROCESSING) {
                        IconButton(onClick = viewModel::reindex) {
                            Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.action_reindex))
                        }
                    }
                    IconButton(onClick = { showDeleteDialog = true }) {
                        Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.action_delete))
                    }
                },
            )
        },
    ) { paddingValues ->
        when {
            uiState.isLoading -> LoadingScreen()
            uiState.memory == null -> {
                Box(Modifier.fillMaxSize().padding(paddingValues), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.memory_not_found))
                }
            }
            else -> {
                val memory = uiState.memory!!
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (memory.type == MemoryType.IMAGE && uiState.imageBytes != null) {
                        val bitmap = remember(uiState.imageBytes) {
                            decodeSampledBitmap(uiState.imageBytes!!, reqSize = 1024)
                        }
                        if (bitmap != null) {
                            Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                                Image(
                                    bitmap = bitmap.asImageBitmap(),
                                    contentDescription = memory.title,
                                    modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp),
                                    contentScale = ContentScale.Fit,
                                )
                            }
                        }
                    }

                    if (memory.status == MemoryStatus.PROCESSING) {
                        Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                Spacer(modifier = Modifier.width(12.dp))
                                Text(stringResource(R.string.processing), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }

                    if (memory.status == MemoryStatus.ERROR) {
                        Card(
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            val error = UserMessage.fromCode(memory.errorMessage) ?: UserMessage.PROCESSING_FAILED
                            Text(
                                text = stringResource(error.res, ""),
                                modifier = Modifier.padding(16.dp),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }

                    if (memory.userNote.isNotBlank()) {
                        DetailCard(stringResource(R.string.detail_note), memory.userNote)
                    }
                    if (memory.tags.isNotEmpty()) {
                        DetailCard(stringResource(R.string.detail_tags), memory.tags.joinToString(", "))
                    }
                    if (memory.ocrText.isNotBlank()) {
                        DetailCard(stringResource(R.string.detail_recognised_text), memory.ocrText)
                    }
                    if (memory.extractedText.isNotBlank()) {
                        DetailCard(stringResource(R.string.detail_extracted_text), memory.extractedText.take(2000))
                    }
                    Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text(stringResource(R.string.file_details), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            DetailRow(stringResource(R.string.detail_title), memory.title)
                            DetailRow(stringResource(R.string.detail_filename), memory.filename)
                            DetailRow(stringResource(R.string.detail_type), memory.mimeType)
                            DetailRow(stringResource(R.string.detail_size), PlatformFormats.fileSize(context, memory.size))
                            DetailRow(stringResource(R.string.detail_saved), PlatformFormats.dateTime(context, memory.capturedDate.takeIf { it > 0 } ?: memory.uploadDate))
                            if (memory.chunkIds.isNotEmpty()) {
                                DetailRow(stringResource(R.string.detail_chunks), pluralStringResource(R.plurals.chunks_indexed, memory.chunkIds.size, memory.chunkIds.size))
                            }
                        }
                    }
                }
            }
        }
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
private fun DetailRow(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun DetailCard(label: String, value: String) {
    Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

/** Decodes at the smallest power-of-two sample size that still covers [reqSize], avoiding a full-resolution decode for large photos. */
private fun decodeSampledBitmap(bytes: ByteArray, reqSize: Int): android.graphics.Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sampleSize = 1
    while (bounds.outWidth / (sampleSize * 2) >= reqSize || bounds.outHeight / (sampleSize * 2) >= reqSize) {
        sampleSize *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.let(com.memoryvault.app.ml.ocr.ImageOrientation.of(bytes)::apply)
}
