package com.memoryvault.app.feature_settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.memoryvault.app.core.common.navigation.Route
import com.memoryvault.app.core.common.theme.ThemeMode
import com.memoryvault.app.ml.model.AiModelState
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(navController: NavController) {
    val viewModel: SettingsViewModel = hiltViewModel()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val biometricEnabled by viewModel.biometricEnabled.collectAsStateWithLifecycle()
    val aiState by viewModel.aiModelState.collectAsStateWithLifecycle()
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showRemoveAiDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
            item { SectionHeader("AI assistant") }
            item {
                AiAssistantCard(
                    state = aiState,
                    sizeBytes = viewModel.aiModelSizeBytes,
                    onDownload = viewModel::downloadAiModel,
                    onRemove = { showRemoveAiDialog = true },
                )
            }

            item { SectionHeader("Library") }
            item {
                SettingsRow(
                    icon = Icons.Filled.FolderSpecial,
                    title = "Watched folders",
                    subtitle = "Automatically add screenshots, downloads and more",
                    onClick = { navController.navigate(Route.IndexedFolders.route) },
                )
            }

            item { SectionHeader("Privacy") }
            item {
                SwitchRow(
                    icon = Icons.Filled.Fingerprint,
                    title = "App lock",
                    subtitle = "Ask for fingerprint or face to open",
                    checked = biometricEnabled,
                    onCheckedChange = viewModel::setBiometricEnabled,
                )
            }

            item { SectionHeader("Appearance") }
            item { ThemeChips(current = themeMode, onSelected = viewModel::setThemeMode) }

            item { SectionHeader("More") }
            item {
                SettingsRow(
                    icon = Icons.Filled.Info,
                    title = "About",
                    onClick = { navController.navigate(Route.About.route) },
                )
            }
            item {
                SettingsRow(
                    icon = Icons.Filled.DeleteForever,
                    title = "Delete all my data",
                    onClick = { showDeleteDialog = true },
                    isDestructive = true,
                )
            }
        }
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Delete everything?") },
            text = { Text("This permanently deletes all your files, notes and search data. It cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteAllMemories()
                        showDeleteDialog = false
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { showDeleteDialog = false }) { Text("Cancel") } },
        )
    }

    if (showRemoveAiDialog) {
        AlertDialog(
            onDismissRequest = { showRemoveAiDialog = false },
            title = { Text("Remove AI assistant?") },
            text = { Text("Frees about ${gbLabel(viewModel.aiModelSizeBytes)} GB. Search keeps working and you can download it again anytime.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.removeAiModel()
                    showRemoveAiDialog = false
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { showRemoveAiDialog = false }) { Text("Cancel") } },
        )
    }
}

private fun gbLabel(bytes: Long) = String.format(Locale.getDefault(), "%.1f", bytes / 1_073_741_824.0)

@Composable
private fun AiAssistantCard(
    state: AiModelState,
    sizeBytes: Long,
    onDownload: () -> Unit,
    onRemove: () -> Unit,
) {
    Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("Gemma 4 E2B", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        when (state) {
                            AiModelState.Ready -> "Ready, works offline"
                            AiModelState.NotDownloaded -> "Not downloaded (${gbLabel(sizeBytes)} GB)"
                            is AiModelState.Downloading -> "Downloading... ${state.progress}%"
                            is AiModelState.Failed -> state.message
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state is AiModelState.Failed) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            when (state) {
                is AiModelState.Downloading ->
                    LinearProgressIndicator(progress = { state.progress / 100f }, modifier = Modifier.fillMaxWidth())
                AiModelState.Ready ->
                    OutlinedButton(onClick = onRemove) { Text("Remove") }
                else ->
                    Button(onClick = onDownload) { Text(if (state is AiModelState.Failed) "Try again" else "Download") }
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
                label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) },
            )
        }
    }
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
private fun SettingsRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String = "",
    onClick: () -> Unit,
    isDestructive: Boolean = false,
) {
    Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth(), onClick = onClick) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                )
                if (subtitle.isNotBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                if (subtitle.isNotBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}
