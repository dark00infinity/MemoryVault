package com.memoryvault.app.feature_home

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.memoryvault.app.R
import com.memoryvault.app.core.common.navigation.Route
import com.memoryvault.app.core.common.text.Highlighter
import com.memoryvault.app.core.common.ui.EmptyState
import com.memoryvault.app.core.common.ui.PlatformFormats
import com.memoryvault.app.core.common.ui.memoryTypeIcon
import com.memoryvault.app.core.common.util.TempFiles
import com.memoryvault.app.core.common.ui.rememberWithNotificationPermission
import com.memoryvault.app.core.domain.model.MemoryItem
import com.memoryvault.app.core.domain.model.MemoryOrigin
import com.memoryvault.app.core.domain.model.MemoryType
import com.memoryvault.app.core.domain.model.Source
import com.memoryvault.app.feature_upload.UploadViewModel
import com.memoryvault.app.ml.model.AiModelState
import java.io.File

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
    val downloadAi = rememberWithNotificationPermission(viewModel::downloadAiModel)
    val aiOptions by viewModel.aiModelOptions.collectAsStateWithLifecycle()
    val useGeneralFile = rememberWithNotificationPermission(viewModel::useGeneralModelFile)
    if (aiOptions.needsFallbackChoice) {
        GpuFallbackDialog(
            generalFilePresent = aiOptions.generalFilePresent,
            onGeneralFile = useGeneralFile,
            onSearchOnly = viewModel::useSearchOnly,
        )
    }
    
    var showUploadMenu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    // The camera writes a plaintext original into the app's private cache before it is copied into the encrypted vault.
    // Its path is kept across the activity being recreated or the process being stopped while the camera app is in front
    // (common on phones with little memory), so the photo is still imported and its plaintext copy always deleted.
    var pendingCameraPath by rememberSaveable { mutableStateOf<String?>(null) }
    fun discardCameraFile() {
        pendingCameraPath?.let { File(it).delete() }
        pendingCameraPath = null
    }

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
        val photo = pendingCameraPath?.let(::File)
        if (success && photo != null && photo.length() > 0) {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photo)
            uploadViewModel.uploadFile(uri, photo.name, "image/jpeg")
        } else {
            // Cancelled, or the camera wrote nothing: nothing to import, and no plaintext file may stay behind.
            discardCameraFile()
        }
    }

    val scanDocument = com.memoryvault.app.feature_upload.rememberDocumentScanner { pdf ->
        val stamp = java.text.SimpleDateFormat("d MMM yyyy HH.mm", java.util.Locale.getDefault()).format(java.util.Date())
        uploadViewModel.uploadFile(pdf, "Scan $stamp.pdf", "application/pdf")
    }

    fun takePhoto() {
        val photoFile = TempFiles.newCameraFile(context)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", photoFile)
        pendingCameraPath = photoFile.absolutePath
        cameraLauncher.launch(uri)
    }

    // A failed import must not leave the plaintext photo behind either.
    LaunchedEffect(uploadState.error) {
        if (uploadState.error != null) discardCameraFile()
    }

    // Navigate to AddNote when upload completes
    LaunchedEffect(uploadState.uploadedMemoryId) {
        uploadState.uploadedMemoryId?.let { memoryId ->
            // The encrypted vault copy now exists — the plaintext external original,
            // if this upload came from the in-app camera, is no longer needed.
            discardCameraFile()
            uploadViewModel.resetState()
            navController.navigate(Route.AddNote.createRoute(memoryId))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.Bookmark, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(stringResource(R.string.home_tagline), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { navController.navigate(Route.Settings.route) }) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings))
                    }
                },
            )
        },
        floatingActionButton = {
            if (recentMemories.isNotEmpty() || searchUiState.query.isNotEmpty() || uploadState.isUploading) {
                ExtendedFloatingActionButton(
                    onClick = { showUploadMenu = true },
                    icon = { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.cd_upload)) },
                    text = { Text(stringResource(R.string.action_add)) },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
        ) {
            TextField(
                value = searchUiState.query,
                onValueChange = searchViewModel::onQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text(stringResource(R.string.search_placeholder)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchUiState.query.isNotEmpty()) {
                        IconButton(onClick = { searchViewModel.onQueryChange("") }) {
                            Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.action_clear))
                        }
                    }
                },
                shape = RoundedCornerShape(28.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                ),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            )

            var confirmNewVault by remember { mutableStateOf(false) }
            if (viewModel.canStartNewVault) {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            stringResource(R.string.vault_lost_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Text(
                            stringResource(R.string.vault_lost_text),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Button(onClick = { confirmNewVault = true }) { Text(stringResource(R.string.vault_lost_action)) }
                    }
                }
            } else if (viewModel.databaseProblem) {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            stringResource(R.string.database_problem_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Text(
                            stringResource(R.string.database_problem_text),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }

            if (confirmNewVault) {
                AlertDialog(
                    onDismissRequest = { confirmNewVault = false },
                    title = { Text(stringResource(R.string.vault_lost_confirm_title)) },
                    text = { Text(stringResource(R.string.vault_lost_confirm_text)) },
                    confirmButton = {
                        TextButton(onClick = { confirmNewVault = false; viewModel.startNewVault() }) { Text(stringResource(R.string.vault_lost_action)) }
                    },
                    dismissButton = { TextButton(onClick = { confirmNewVault = false }) { Text(stringResource(R.string.action_cancel)) } },
                )
            }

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
                        onClick = { focusManager.clearFocus(); searchViewModel.askCurrentQuestion() },
                        enabled = !searchUiState.isAnswering,
                    ) {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(if (searchUiState.isAnswering) R.string.action_answering else R.string.action_ask))
                    }
                    if (searchUiState.quickAnswer.isNotBlank() || searchUiState.answerError != null || searchUiState.isAnswering) {
                        TextButton(onClick = searchViewModel::clearAnswer) {
                            Text(stringResource(R.string.action_clear_answer))
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (searchUiState.quickAnswer.isNotBlank() || searchUiState.answerError != null || searchUiState.isAnswering) {
                        item {
                            QuickAnswerCard(
                                uiState = searchUiState,
                                navController = navController,
                                onReport = searchViewModel::reportAnswer,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    if (searchUiState.isSearching) {
                        item { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) }
                    } else if (searchUiState.searchFailed) {
                        item {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(24.dp)) {
                                Text(stringResource(R.string.search_failed))
                                TextButton(onClick = { searchViewModel.search(searchUiState.query) }) {
                                    Text(stringResource(R.string.action_try_again))
                                }
                            }
                        }
                    } else if (searchUiState.results.isEmpty() && searchUiState.query.length >= 2) {
                        item {
                            EmptyState(
                                title = stringResource(R.string.no_matching_memories),
                                subtitle = stringResource(R.string.no_matching_memories_hint),
                            )
                        }
                    } else {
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
                if ((recentMemories.isNotEmpty() || uploadState.isUploading) && aiState !is AiModelState.Ready && aiState !is AiModelState.SearchOnly) {
                    AiModelBanner(
                        state = aiState,
                        sizeBytes = viewModel.aiModelSizeBytes,
                        onDownload = downloadAi,
                        onCancel = viewModel::cancelAiDownload,
                        onUseMobileData = viewModel::useMobileDataNow,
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
                            Text(stringResource(R.string.uploading), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                if (recentMemories.isEmpty() && !uploadState.isUploading) {
                    HomeWelcome(onAdd = { showUploadMenu = true }, modifier = Modifier.weight(1f)) {
                        if (aiState !is AiModelState.Ready && aiState !is AiModelState.SearchOnly) {
                            AiModelBanner(
                                state = aiState,
                                sizeBytes = viewModel.aiModelSizeBytes,
                                onDownload = downloadAi,
                                onCancel = viewModel::cancelAiDownload,
                                onUseMobileData = viewModel::useMobileDataNow,
                            )
                        }
                    }
                } else if (recentMemories.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.recent_uploads),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    )
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 100.dp),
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
                Text(stringResource(R.string.add_sheet_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp))
                UploadOption(stringResource(R.string.add_take_photo), Icons.Filled.CameraAlt) {
                    showUploadMenu = false
                    takePhoto()
                }
                UploadOption(stringResource(R.string.add_scan_document), Icons.Filled.CameraAlt) {
                    showUploadMenu = false
                    scanDocument()
                }
                UploadOption(stringResource(R.string.add_choose_file), Icons.Filled.AttachFile) {
                    showUploadMenu = false
                    filePicker.launch("*/*")
                }
            }
        }
    }

    if (uploadState.error != null) {
        AlertDialog(
            onDismissRequest = { uploadViewModel.resetState() },
            title = { Text(stringResource(R.string.upload_failed_title)) },
            text = { Text(stringResource(uploadState.error!!.res, "")) },
            confirmButton = {
                TextButton(onClick = { uploadViewModel.resetState() }) { Text(stringResource(R.string.action_ok)) }
            },
        )
    }
}

@Composable
private fun HomeWelcome(onAdd: () -> Unit, modifier: Modifier = Modifier, modelBanner: @Composable () -> Unit) {
    androidx.compose.foundation.lazy.LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                Column(modifier = Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.BookmarkBorder, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.home_library_label), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    Text(stringResource(R.string.welcome_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text(stringResource(R.string.welcome_description), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Button(onClick = onAdd) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.welcome_action))
                    }
                }
            }
        }
        item {
            Text(stringResource(R.string.welcome_search_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
        }
        item { modelBanner() }
    }
}

/** The GPU-only model file could not start on this phone. There is no way out but a choice, and it is remembered. */
@Composable
private fun GpuFallbackDialog(generalFilePresent: Boolean, onGeneralFile: () -> Unit, onSearchOnly: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.gpu_fallback_title)) },
        text = { Text(stringResource(R.string.gpu_fallback_text)) },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = onGeneralFile) {
                Text(stringResource(if (generalFilePresent) R.string.gpu_fallback_use_general else R.string.gpu_fallback_download_general))
            }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onSearchOnly) { Text(stringResource(R.string.gpu_fallback_search_only)) }
        },
    )
}

@Composable
private fun AiModelBanner(
    state: AiModelState,
    sizeBytes: Long,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onUseMobileData: () -> Unit,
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
                    stringResource(R.string.ai_banner_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            when (state) {
                is AiModelState.Downloading -> {
                    LinearProgressIndicator(progress = { state.progress / 100f }, modifier = Modifier.fillMaxWidth())
                    Text(
                        stringResource(R.string.ai_downloading, state.progress),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    androidx.compose.material3.TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
                }
                is AiModelState.WaitingForNetwork -> {
                    LinearProgressIndicator(progress = { state.progress / 100f }, modifier = Modifier.fillMaxWidth())
                    Text(
                        stringResource(R.string.ai_waiting_network, state.progress),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onUseMobileData) { Text(stringResource(R.string.action_use_mobile_data)) }
                        androidx.compose.material3.TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
                    }
                }
                else -> {
                    Text(
                        if (state is AiModelState.Failed) stringResource(state.error.res, state.detail.orEmpty())
                        else stringResource(R.string.ai_banner_offer, PlatformFormats.gigabytes(sizeBytes)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Button(onClick = onDownload) {
                        Text(stringResource(if (state is AiModelState.Failed) R.string.action_try_again else R.string.action_download))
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
    onReport: (com.memoryvault.app.core.data.ReportReason, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var reporting by remember { mutableStateOf(false) }
    if (reporting) {
        ReportAnswerDialog(onDismiss = { reporting = false }, onSend = { reason, note -> reporting = false; onReport(reason, note) })
    }
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // The saved text comes first: it is what the answer is based on and what to trust.
            if (uiState.answerSources.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.answer_sources),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    uiState.answerSources.forEach { source ->
                        SourceRow(
                            source = source,
                            highlightWords = uiState.highlightWords,
                            onClick = { navController.navigate(Route.Viewer.createRoute(source.fileId)) },
                        )
                    }
                    // Nothing the person added themselves stands behind this answer: say so, because a file that arrived on its
                    // own (a downloaded PDF, a screenshot of a message) can contain anything.
                    if (uiState.answerSources.all { it.origin == MemoryOrigin.AUTO_IMPORTED }) {
                        Text(
                            text = stringResource(R.string.answer_only_automatic),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        stringResource(if (uiState.answerSources.isNotEmpty()) R.string.answer_summary_title else R.string.answer_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                when {
                    uiState.answerError != null -> {
                        Text(
                            text = stringResource(uiState.answerError.res, ""),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    uiState.isRetrievingAnswer -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.answer_searching), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    uiState.quickAnswer.isBlank() && uiState.isAnswering -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.answer_writing), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    else -> {
                        Text(text = uiState.quickAnswer, style = MaterialTheme.typography.bodyMedium)
                        if (uiState.answerSources.isNotEmpty() && uiState.quickAnswer.isNotBlank()) {
                            Text(
                                text = stringResource(R.string.answer_disclaimer),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        when (uiState.answerLevel) {
                            com.memoryvault.app.ml.rag.AnswerLevel.FOUND ->
                                Text(stringResource(R.string.answer_level_found), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            com.memoryvault.app.ml.rag.AnswerLevel.CHECK ->
                                Text(stringResource(R.string.answer_level_check), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                            else -> Unit
                        }
                        if (uiState.quickAnswer.isNotBlank() && !uiState.isAnswering) {
                            TextButton(onClick = { reporting = true }) { Text(stringResource(R.string.report_answer)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceRow(source: Source, highlightWords: List<String>, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = memoryTypeIcon(MemoryType.fromMime(source.mimeType)),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = source.filename,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (source.origin == MemoryOrigin.AUTO_IMPORTED) {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.source_added_automatically),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    maxLines = 1,
                )
            }
        }
        if (source.snippet.isNotBlank()) {
            Text(
                text = highlighted(source.snippet, highlightWords),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 24.dp),
            )
        }
    }
}

/** [text] with the words that matched the question in bold on a tinted background. */
@Composable
private fun highlighted(text: String, words: List<String>): AnnotatedString {
    val marker = SpanStyle(
        fontWeight = FontWeight.Bold,
        background = MaterialTheme.colorScheme.primaryContainer,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
    )
    return buildAnnotatedString {
        append(text)
        for (range in Highlighter.ranges(text, words)) {
            addStyle(marker, range.first, range.last + 1)
        }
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
            Box(modifier = Modifier.size(48.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                Icon(imageVector = memoryTypeIcon(memory.type), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(24.dp))
            }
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
                Text(
                    text = stringResource(
                        R.string.saved_on,
                        PlatformFormats.date(LocalContext.current, memory.capturedDate.takeIf { it > 0 } ?: memory.uploadDate),
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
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
    val context = LocalContext.current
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
            Box(modifier = Modifier.size(48.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                Icon(imageVector = memoryTypeIcon(memory.type), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(24.dp))
            }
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
                    text = PlatformFormats.date(context, memory.capturedDate.takeIf { it > 0 } ?: memory.uploadDate),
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
