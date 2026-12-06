package com.memoryvault.app.feature_settings

import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.memoryvault.app.R
import com.memoryvault.app.core.common.navigation.Route
import com.memoryvault.app.core.common.ui.PlatformFormats
import com.memoryvault.app.core.common.theme.ThemeMode
import com.memoryvault.app.ml.model.AiModelState
import com.memoryvault.app.core.common.ui.rememberWithNotificationPermission
import com.memoryvault.app.ml.model.EmbeddingModelState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(navController: NavController) {
    val viewModel: SettingsViewModel = hiltViewModel()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val biometricEnabled by viewModel.biometricEnabled.collectAsStateWithLifecycle()
    val readsDevanagari by viewModel.readsDevanagari.collectAsStateWithLifecycle()
    val reportCount by viewModel.reportCount.collectAsStateWithLifecycle()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val hideScreen by viewModel.hideScreen.collectAsStateWithLifecycle()
    val aiState by viewModel.aiModelState.collectAsStateWithLifecycle()
    val searchState by viewModel.searchModelState.collectAsStateWithLifecycle()
    val reindex by viewModel.reindexProgress.collectAsStateWithLifecycle()
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showRemoveAiDialog by remember { mutableStateOf(false) }
    val backupStatus by viewModel.backupStatus.collectAsStateWithLifecycle()
    val mobileData by viewModel.downloadOnMobileData.collectAsStateWithLifecycle()
    var pendingExport by remember { mutableStateOf<android.net.Uri?>(null) }
    var pendingImport by remember { mutableStateOf<android.net.Uri?>(null) }
    val exportPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri -> pendingExport = uri }
    val importPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> pendingImport = uri }
    val downloadAi = rememberWithNotificationPermission(viewModel::downloadAiModel)
    val useGpuFile = rememberWithNotificationPermission(viewModel::useGpuModelFile)
    val useGeneralFile = rememberWithNotificationPermission(viewModel::useGeneralModelFile)
    val aiOptions by viewModel.aiModelOptions.collectAsStateWithLifecycle()
    val simulateGpu by viewModel.simulateGpuFailure.collectAsStateWithLifecycle()
    var showDeleteUnusedDialog by remember { mutableStateOf(false) }
    if (showDeleteUnusedDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteUnusedDialog = false },
            title = { Text(stringResource(R.string.delete_unused_model_title)) },
            text = { Text(stringResource(R.string.delete_unused_model_text, PlatformFormats.gigabytes(aiOptions.unusedFileBytes))) },
            confirmButton = {
                TextButton(onClick = { showDeleteUnusedDialog = false; viewModel.deleteUnusedModelFile() }) { Text(stringResource(R.string.action_remove)) }
            },
            dismissButton = { TextButton(onClick = { showDeleteUnusedDialog = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { paddingValues ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item { SectionHeader(stringResource(R.string.settings_ai_section)) }
            item {
                AiAssistantCard(
                    state = aiState,
                    sizeBytes = viewModel.aiModelSizeBytes,
                    onDownload = downloadAi,
                    onRemove = { showRemoveAiDialog = true },
                    options = aiOptions,
                    onUseGpuFile = useGpuFile,
                    onUseGeneralFile = useGeneralFile,
                    onDeleteUnused = { showDeleteUnusedDialog = true },
                    onCancel = viewModel::cancelAiDownload,
                )
            }
            if (com.memoryvault.app.BuildConfig.DEBUG) {
                item {
                    SwitchRow(
                        icon = Icons.Filled.Info,
                        title = "Debug: simulate GPU failure",
                        subtitle = "The GPU acts as if it cannot start, from the next model load",
                        checked = simulateGpu,
                        onCheckedChange = viewModel::setSimulateGpuFailure,
                    )
                }
            }

            item {
                SwitchRow(
                    icon = Icons.Filled.CloudDownload,
                    title = stringResource(R.string.download_mobile_data),
                    subtitle = stringResource(R.string.download_mobile_data_hint),
                    checked = mobileData,
                    onCheckedChange = viewModel::setDownloadOnMobileData,
                )
            }
            item {
                SearchModelCard(
                    state = searchState,
                    sizeBytes = viewModel.searchModelSizeBytes,
                    reindexed = reindex.first,
                    total = reindex.second,
                    onDownload = viewModel::downloadSearchModel,
                )
            }

            item { SectionHeader(stringResource(R.string.settings_library_section)) }
            item {
                SettingsRow(
                    icon = Icons.Filled.FolderSpecial,
                    title = stringResource(R.string.watched_folders),
                    subtitle = stringResource(R.string.watched_folders_hint),
                    onClick = { navController.navigate(Route.IndexedFolders.route) },
                )
            }

            item {
                SwitchRow(
                    icon = Icons.Filled.Translate,
                    title = stringResource(R.string.ocr_devanagari),
                    subtitle = stringResource(R.string.ocr_devanagari_hint),
                    checked = readsDevanagari,
                    onCheckedChange = viewModel::setReadsDevanagari,
                )
            }

            item { SectionHeader(stringResource(R.string.settings_privacy_section)) }
            item {
                SwitchRow(
                    icon = Icons.Filled.Fingerprint,
                    title = stringResource(R.string.app_lock),
                    subtitle = stringResource(R.string.app_lock_hint),
                    checked = biometricEnabled,
                    onCheckedChange = viewModel::setBiometricEnabled,
                )
            }
            item {
                SwitchRow(
                    icon = Icons.Filled.VisibilityOff,
                    title = stringResource(R.string.hide_screen),
                    subtitle = stringResource(R.string.hide_screen_hint),
                    checked = hideScreen,
                    onCheckedChange = viewModel::setHideScreen,
                )
            }

            item { SectionHeader(stringResource(R.string.settings_appearance_section)) }
            item { ThemeChips(current = themeMode, onSelected = viewModel::setThemeMode) }

            item { SectionHeader(stringResource(R.string.settings_more_section)) }
            item {
                SettingsRow(
                    icon = Icons.Filled.FileUpload,
                    title = stringResource(R.string.backup_export),
                    subtitle = stringResource(R.string.backup_export_hint),
                    onClick = {
                        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
                        exportPicker.launch("MemoryVault $stamp.mvbackup")
                    },
                )
            }
            item {
                SettingsRow(
                    icon = Icons.Filled.FileDownload,
                    title = stringResource(R.string.backup_import),
                    subtitle = stringResource(R.string.backup_import_hint),
                    onClick = { importPicker.launch(arrayOf("*/*")) },
                )
            }
            item { BackupStatusLine(backupStatus, onDismiss = viewModel::clearBackupStatus) }
            item {
                SettingsRow(
                    icon = Icons.Filled.Email,
                    title = stringResource(R.string.reports_send),
                    subtitle = stringResource(R.string.reports_send_hint, reportCount),
                    onClick = {
                        scope.launch {
                            val text = viewModel.reportSummary() ?: return@launch
                            // A draft the person reads and sends (or not) in their mail app; the app sends nothing.
                            val mail = android.content.Intent(android.content.Intent.ACTION_SENDTO).apply {
                                data = android.net.Uri.parse("mailto:")
                                putExtra(android.content.Intent.EXTRA_SUBJECT, "MemoryVault answer reports")
                                putExtra(android.content.Intent.EXTRA_TEXT, text)
                            }
                            runCatching { context.startActivity(mail) }
                        }
                    },
                )
            }
            item {
                SettingsRow(
                    icon = Icons.Filled.Info,
                    title = stringResource(R.string.about),
                    onClick = { navController.navigate(Route.About.route) },
                )
            }
            item {
                SettingsRow(
                    icon = Icons.Filled.DeleteForever,
                    title = stringResource(R.string.delete_all_data),
                    onClick = { showDeleteDialog = true },
                    isDestructive = true,
                )
            }
        }
    }

    pendingExport?.let { uri ->
        PassphraseDialog(
            title = stringResource(R.string.backup_export_title),
            text = stringResource(R.string.backup_export_text),
            confirmTwice = true,
            onDismiss = { pendingExport = null },
            onConfirm = { passphrase ->
                pendingExport = null
                viewModel.exportVault(uri, passphrase)
            },
        )
    }
    pendingImport?.let { uri ->
        PassphraseDialog(
            title = stringResource(R.string.backup_import_title),
            text = null,
            confirmTwice = false,
            onDismiss = { pendingImport = null },
            onConfirm = { passphrase ->
                pendingImport = null
                viewModel.importVault(uri, passphrase)
            },
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(stringResource(R.string.delete_all_title)) },
            text = { Text(stringResource(R.string.delete_all_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteAllMemories()
                        showDeleteDialog = false
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = { TextButton(onClick = { showDeleteDialog = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }

    if (showRemoveAiDialog) {
        AlertDialog(
            onDismissRequest = { showRemoveAiDialog = false },
            title = { Text(stringResource(R.string.remove_ai_title)) },
            text = { Text(stringResource(R.string.remove_ai_text, PlatformFormats.gigabytes(viewModel.aiModelSizeBytes))) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.removeAiModel()
                    showRemoveAiDialog = false
                }) { Text(stringResource(R.string.action_remove)) }
            },
            dismissButton = { TextButton(onClick = { showRemoveAiDialog = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun AiAssistantCard(
    state: AiModelState,
    sizeBytes: Long,
    onDownload: () -> Unit,
    onRemove: () -> Unit,
    options: com.memoryvault.app.ml.model.AnswerModelOptions = com.memoryvault.app.ml.model.AnswerModelOptions(),
    onUseGpuFile: () -> Unit = {},
    onUseGeneralFile: () -> Unit = {},
    onDeleteUnused: () -> Unit = {},
    onCancel: () -> Unit = {},
) {
    Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.ai_model_name), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        when (state) {
                            AiModelState.Ready -> stringResource(R.string.ai_ready)
                            AiModelState.SearchOnly -> stringResource(R.string.ai_search_only)
                            is AiModelState.WaitingForNetwork -> stringResource(R.string.ai_waiting_network, state.progress)
                            AiModelState.NotDownloaded -> stringResource(R.string.ai_not_downloaded, PlatformFormats.gigabytes(sizeBytes))
                            is AiModelState.Downloading -> stringResource(R.string.ai_downloading, state.progress)
                            is AiModelState.Failed -> stringResource(state.error.res, state.detail.orEmpty())
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state is AiModelState.Failed) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            when (state) {
                is AiModelState.Downloading -> {
                    LinearProgressIndicator(progress = { state.progress / 100f }, modifier = Modifier.fillMaxWidth())
                    TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
                }
                is AiModelState.WaitingForNetwork -> TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
                AiModelState.Ready -> OutlinedButton(onClick = onRemove) { Text(stringResource(R.string.action_remove)) }
                AiModelState.SearchOnly ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onUseGeneralFile) { Text(stringResource(R.string.gpu_fallback_use_general_short)) }
                        TextButton(onClick = onUseGpuFile) { Text(stringResource(R.string.ai_gpu_file_switch)) }
                    }
                else ->
                    Button(onClick = onDownload) {
                        Text(stringResource(if (state is AiModelState.Failed) R.string.action_try_again else R.string.action_download))
                    }
            }
            if (state is AiModelState.Ready && options.canSwitchToGpuFile) {
                Text(stringResource(R.string.ai_gpu_file_offer), style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = onUseGpuFile) { Text(stringResource(R.string.ai_gpu_file_switch)) }
            }
            if (options.unusedFileBytes > 0 && state !is AiModelState.Downloading) {
                TextButton(onClick = onDeleteUnused) {
                    Text(stringResource(R.string.ai_delete_unused, PlatformFormats.gigabytes(options.unusedFileBytes)))
                }
            }
        }
    }
}

@Composable
private fun SearchModelCard(
    state: EmbeddingModelState,
    sizeBytes: Long,
    reindexed: Int,
    total: Int,
    onDownload: () -> Unit,
) {
    val updating = state is EmbeddingModelState.Ready && reindexed < total
    Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.search_model_name), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        when {
                            updating -> stringResource(R.string.search_model_reindexing, reindexed, total)
                            state == EmbeddingModelState.Ready -> stringResource(R.string.search_model_ready)
                            state is EmbeddingModelState.Downloading -> stringResource(R.string.ai_downloading, state.progress)
                            state is EmbeddingModelState.Failed -> stringResource(state.error.res, state.detail.orEmpty())
                            else -> stringResource(R.string.search_model_waiting, (sizeBytes / 1_000_000).toString())
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state is EmbeddingModelState.Failed) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            when {
                state is EmbeddingModelState.Downloading ->
                    LinearProgressIndicator(progress = { state.progress / 100f }, modifier = Modifier.fillMaxWidth())
                updating ->
                    LinearProgressIndicator(progress = { reindexed.toFloat() / total }, modifier = Modifier.fillMaxWidth())
                state != EmbeddingModelState.Ready ->
                    OutlinedButton(onClick = onDownload) {
                        Text(stringResource(if (state is EmbeddingModelState.Failed) R.string.action_try_again else R.string.action_download_now))
                    }
            }
        }
    }
}

@Composable
private fun ThemeChips(current: ThemeMode, onSelected: (ThemeMode) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ThemeMode.entries.forEach { mode ->
            FilterChip(
                selected = current == mode,
                onClick = { onSelected(mode) },
                label = { Text(stringResource(themeLabel(mode))) },
            )
        }
    }
}

private fun themeLabel(mode: ThemeMode): Int = when (mode) {
    ThemeMode.SYSTEM -> R.string.theme_system
    ThemeMode.LIGHT -> R.string.theme_light
    ThemeMode.DARK -> R.string.theme_dark
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
    )
}

@Composable
private fun BackupStatusLine(status: SettingsViewModel.BackupStatus, onDismiss: () -> Unit) {
    val text = when (status) {
        SettingsViewModel.BackupStatus.Idle -> return
        SettingsViewModel.BackupStatus.Working -> stringResource(R.string.backup_working)
        is SettingsViewModel.BackupStatus.Exported ->
            if (status.skipped == 0) stringResource(R.string.backup_done_export, status.items)
            else stringResource(R.string.backup_done_export_skipped, status.items, status.skipped)
        is SettingsViewModel.BackupStatus.Imported -> stringResource(R.string.backup_done_import, status.added, status.alreadyThere)
        is SettingsViewModel.BackupStatus.Failed -> stringResource(
            when (status.reason) {
                com.memoryvault.app.core.data.backup.BackupException.Reason.WRONG_PASSPHRASE_OR_DAMAGED -> R.string.backup_failed_wrong
                com.memoryvault.app.core.data.backup.BackupException.Reason.NOT_A_BACKUP -> R.string.backup_failed_not_backup
                com.memoryvault.app.core.data.backup.BackupException.Reason.NEWER_VERSION -> R.string.backup_failed_newer
                com.memoryvault.app.core.data.backup.BackupException.Reason.TRUNCATED -> R.string.backup_failed_truncated
                null -> R.string.backup_failed
            },
        )
    }
    Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (status != SettingsViewModel.BackupStatus.Working) {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) }
        }
    }
}

/** Asks for a passphrase; when [confirmTwice] (a new backup) it must be typed twice and be at least 8 characters. */
@Composable
private fun PassphraseDialog(
    title: String,
    text: String?,
    confirmTwice: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit,
) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    val tooShort = confirmTwice && first.isNotEmpty() && first.length < 8
    val differs = confirmTwice && second.isNotEmpty() && first != second
    val ready = first.isNotEmpty() && (!confirmTwice || (first.length >= 8 && first == second))
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (text != null) Text(text, style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = first,
                    onValueChange = { first = it },
                    label = { Text(stringResource(R.string.backup_passphrase)) },
                    singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    isError = tooShort,
                    supportingText = if (tooShort) ({ Text(stringResource(R.string.backup_passphrase_short)) }) else null,
                )
                if (confirmTwice) {
                    OutlinedTextField(
                        value = second,
                        onValueChange = { second = it },
                        label = { Text(stringResource(R.string.backup_passphrase_again)) },
                        singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        isError = differs,
                        supportingText = if (differs) ({ Text(stringResource(R.string.backup_passphrase_differs)) }) else null,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(first.toCharArray()) }, enabled = ready) { Text(stringResource(R.string.action_continue)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun SettingsRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String = "",
    onClick: () -> Unit,
    isDestructive: Boolean = false,
) {
    Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(42.dp).background(if (isDestructive) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(21.dp), tint = if (isDestructive) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            Spacer(modifier = Modifier.width(16.dp))
            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f, fill = false).clickable(onClick = onClick).padding(vertical = 12.dp),
                )
                if (subtitle.isNotBlank()) {
                    SettingInfo(title, subtitle)
                }
            }
            IconButton(onClick = onClick) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = stringResource(R.string.action_open_setting, title), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SwitchRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String = "",
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(21.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Spacer(modifier = Modifier.width(16.dp))
            Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f, fill = false))
                if (subtitle.isNotBlank()) {
                    SettingInfo(title, subtitle)
                }
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
private fun SettingInfo(title: String, description: String) {
    var expanded by remember { mutableStateOf(false) }
    IconButton(onClick = { expanded = true }) {
        Icon(Icons.Outlined.Info, contentDescription = stringResource(R.string.setting_info_description, title), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
    }
    if (expanded) {
        AlertDialog(
            onDismissRequest = { expanded = false },
            title = { Text(title) },
            text = { Text(description) },
            confirmButton = { TextButton(onClick = { expanded = false }) { Text(stringResource(R.string.action_ok)) } },
        )
    }
}
