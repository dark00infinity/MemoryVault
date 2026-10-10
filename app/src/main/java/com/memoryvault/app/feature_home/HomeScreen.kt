package com.memoryvault.app.feature_home

import android.net.Uri
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.memoryvault.app.core.common.navigation.Route
import com.memoryvault.app.core.common.ui.EmptyState
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.MemoryType
import com.memoryvault.app.core.domain.model.Source
import com.memoryvault.app.feature_upload.UploadViewModel
import com.memoryvault.app.ml.model.AiModelState
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(navController: NavController) {
    val viewModel: HomeViewModel = hiltViewModel()
    val uploadViewModel: UploadViewModel = hiltViewModel()
    val searchViewModel: SearchViewModel = hiltViewModel()
    
    val recentMemories by viewModel.recentMemories.collectAsStateWithLifecycle()
    val uploadState by uploadViewModel.uiState.collectAsStateWithLifecycle()
    val searchUiState by searchViewModel.uiState.collectAsStateWithLifecycle()
    val aiState by viewModel.aiModelState.collectAsStateWithLifecycle()
    
    var showUploadMenu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    var currentPhotoUri by remember { mutableStateOf<Uri?>(null) }
    // The camera writes a plaintext original to external app storage before it gets
    // copied into the encrypted vault; tracked here so it can be deleted once that
    // encrypted copy succeeds, instead of leaving a permanent unencrypted duplicate.
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri: Uri? ->
        uri?.let {
            val filename = queryFilename(it, context)
            val mimeType = context.contentResolver.getType(it) ?: "*/*"
            uploadViewModel.uploadFile(it, filename, mimeType)
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { success ->
        if (success) {
            currentPhotoUri?.let { uri ->
                val filename = "camera_${System.currentTimeMillis()}.jpg"
                uploadViewModel.uploadFile(uri, filename, "image/jpeg")
            }
        }
    }

    fun takePhoto() {
        val photoFile = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "camera_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
        currentPhotoUri = uri
        pendingCameraFile = photoFile
        cameraLauncher.launch(uri)
    }

    // Navigate to AddNote when upload completes
    LaunchedEffect(uploadState.uploadedMemoryId) {
        uploadState.uploadedMemoryId?.let { memoryId ->
            // The encrypted vault copy now exists — the plaintext external original,
            // if this upload came from the in-app camera, is no longer needed.
            pendingCameraFile?.delete()
            pendingCameraFile = null
            uploadViewModel.resetState()
            navController.navigate(Route.AddNote.createRoute(memoryId))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "MemoryVault",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                },
                actions = {
                    IconButton(onClick = { navController.navigate(Route.Settings.route) }) {
                        Icon(Icons.Filled.Settings, contentDescription = "Settings")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showUploadMenu = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = "Upload") },
                text = { Text("Add") },
            )
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
        ) {
            OutlinedTextField(
                value = searchUiState.query,
                onValueChange = searchViewModel::onQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text("Search or ask your memories") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchUiState.query.isNotEmpty()) {
                        IconButton(onClick = { searchViewModel.onQueryChange("") }) {
                            Icon(Icons.Filled.Clear, contentDescription = "Clear")
                        }
                    }
                },
                shape = RoundedCornerShape(28.dp),
                singleLine = true,
            )

            if (searchUiState.query.isNotEmpty()) {
                // Search UI
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalButton(
                        onClick = searchViewModel::askCurrentQuestion,
                        enabled = !searchUiState.isAnswering,
                    ) {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (searchUiState.isAnswering) "Answering" else "Ask")
                    }
                    if (searchUiState.quickAnswer.isNotBlank() || searchUiState.answerError != null || searchUiState.isAnswering) {
                        TextButton(onClick = searchViewModel::clearAnswer) {
                            Text("Clear answer")
                        }
                    }
                }

                if (searchUiState.quickAnswer.isNotBlank() || searchUiState.answerError != null || searchUiState.isAnswering) {
                    QuickAnswerCard(
                        uiState = searchUiState,
                        navController = navController,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 12.dp),
                    )
                }

                if (searchUiState.isSearching) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else if (searchUiState.results.isEmpty() && searchUiState.query.length >= 2) {
                    EmptyState(
                        title = "No matching memories",
                        subtitle = "Ask from the same box or try different words",
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(searchUiState.results) { result ->
                            SearchResultCard(
                                result = result,
                                onClick = {
                                    navController.navigate(Route.Viewer.createRoute(result.memoryItem.id))
                                },
                            )
                        }
                    }
                }
            } else {
                // Home UI
                if (aiState !is AiModelState.Ready) {
                    AiModelBanner(
                        state = aiState,
                        sizeBytes = viewModel.aiModelSizeBytes,
                        onDownload = viewModel::downloadAiModel,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                if (uploadState.isUploading) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("Uploading...", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                if (recentMemories.isEmpty() && !uploadState.isUploading) {
                    EmptyState(
                        title = "No memories yet",
                        subtitle = "Tap + to upload your first file",
                        icon = { Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(48.dp)) },
                    )
                } else if (recentMemories.isNotEmpty()) {
                    Text(
                        text = "Recent Uploads",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(recentMemories) { memory ->
                            MemoryCard(
                                memory = memory,
                                onClick = {
                                    navController.navigate(Route.Viewer.createRoute(memory.id))
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showUploadMenu) {
        ModalBottomSheet(onDismissRequest = { showUploadMenu = false }) {
            Column(modifier = Modifier.padding(bottom = 24.dp)) {
                UploadOption("Take a photo", Icons.Filled.CameraAlt) {
                    showUploadMenu = false
                    takePhoto()
                }
                UploadOption("Choose a photo or file", Icons.Filled.AttachFile) {
                    showUploadMenu = false
                    filePicker.launch("*/*")
                }
            }
        }
    }

    if (uploadState.error != null) {
        AlertDialog(
            onDismissRequest = { uploadViewModel.resetState() },
            title = { Text("Upload Failed") },
            text = { Text(uploadState.error!!) },
            confirmButton = {
                TextButton(onClick = { uploadViewModel.resetState() }) { Text("OK") }
            },
        )
    }
}

@Composable
private fun AiModelBanner(
    state: AiModelState,
    sizeBytes: Long,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    "Get smart answers",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            when (state) {
                is AiModelState.Downloading -> {
                    LinearProgressIndicator(progress = { state.progress / 100f }, modifier = Modifier.fillMaxWidth())
                    Text(
                        "Downloading� ${state.progress}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                else -> {
                    val gb = String.format(Locale.getDefault(), "%.1f", sizeBytes / 1_073_741_824.0)
                    Text(
                        if (state is AiModelState.Failed) state.message
                        else "Download the on-device AI once ($gb GB, Wi-Fi recommended). Search already works without it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Button(onClick = onDownload) {
                        Text(if (state is AiModelState.Failed) "Try again" else "Download")
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickAnswerCard(
    uiState: SearchUiState,
    navController: NavController,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Answer", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            }

            when {
                uiState.answerError != null -> {
                    Text(
                        text = uiState.answerError,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                uiState.isRetrievingAnswer -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Searching memories...", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                uiState.quickAnswer.isBlank() && uiState.isAnswering -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Writing answer...", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                else -> {
                    Text(text = uiState.quickAnswer, style = MaterialTheme.typography.bodyMedium)
                }
            }

            if (uiState.answerSources.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Sources",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    uiState.answerSources.forEach { source ->
                        SourceRow(
                            source = source,
                            onClick = { navController.navigate(Route.Viewer.createRoute(source.fileId)) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceRow(source: Source, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = when {
                source.mimeType.startsWith("image/") -> Icons.Filled.Image
                source.mimeType == "application/pdf" -> Icons.Filled.PictureAsPdf
                source.mimeType.startsWith("text/") -> Icons.Filled.Description
                else -> Icons.Filled.InsertDriveFile
            },
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = source.filename,
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SearchResultCard(
    result: com.memoryvault.app.core.domain.model.SearchResult,
    onClick: () -> Unit,
) {
    val memory = result.memoryItem
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = when (memory.type) {
                    MemoryType.IMAGE -> Icons.Filled.Image
                    MemoryType.PDF -> Icons.Filled.PictureAsPdf
                    MemoryType.TEXT -> Icons.Filled.Description
                    MemoryType.OTHER -> Icons.Filled.InsertDriveFile
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp),
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = memory.title.ifBlank { memory.filename },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (result.matchedSnippet.isNotBlank()) {
                    Text(
                        text = result.matchedSnippet,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun UploadOption(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        leadingContent = { Icon(icon, contentDescription = null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

@Composable
fun MemoryCard(memory: MemoryItem, onClick: () -> Unit) {
    val dateFormat = remember { SimpleDateFormat("MMM dd, yyyy", Locale.getDefault()) }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = when (memory.type) {
                    MemoryType.IMAGE -> Icons.Filled.Image
                    MemoryType.PDF -> Icons.Filled.PictureAsPdf
                    MemoryType.TEXT -> Icons.Filled.Description
                    MemoryType.OTHER -> Icons.Filled.InsertDriveFile
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp),
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = memory.title.ifBlank { memory.filename },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (memory.userNote.isNotBlank()) {
                    Text(
                        text = memory.userNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = dateFormat.format(Date(memory.uploadDate)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (memory.status == com.memoryvault.app.core.domain.model.MemoryStatus.PROCESSING) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        }
    }
}

private fun queryFilename(uri: Uri, context: android.content.Context): String {
    val cursor = context.contentResolver.query(uri, null, null, null, null)
    var name = "file_${System.currentTimeMillis()}"
    cursor?.use {
        val nameIndex = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
        if (nameIndex >= 0 && it.moveToFirst()) {
            name = it.getString(nameIndex)
        }
    }
    return name
}
