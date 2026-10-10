package com.memoryvault.app.feature_settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.memoryvault.app.core.common.ui.EmptyState
import com.memoryvault.app.core.domain.model.IndexedFolder

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IndexedFoldersScreen(navController: NavController) {
    val viewModel: IndexedFoldersViewModel = hiltViewModel()
    val folders by viewModel.folders.collectAsState()

    val addFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        uri?.let { viewModel.addFolder(it) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Auto-Index Folders") },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.scanNow() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Scan now")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { addFolderLauncher.launch(null) },
                icon = { Icon(Icons.Filled.CreateNewFolder, contentDescription = null) },
                text = { Text("Add Folder") },
            )
        },
    ) { paddingValues ->
        if (folders.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
                EmptyState(
                    title = "No folders watched yet",
                    subtitle = "Add a folder (Screenshots, Downloads, ...) and new files there get " +
                        "OCR'd and made searchable automatically, no manual upload needed.",
                    icon = { Icon(Icons.Filled.Folder, contentDescription = null, modifier = Modifier.size(48.dp)) },
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(paddingValues),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Text(
                        "Files added to these folders are automatically OCR'd, embedded, and made " +
                            "searchable in the background — no need to open Upload.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(folders, key = { it.uri }) { folder ->
                    FolderCard(folder = folder, onRemove = { viewModel.removeFolder(folder) })
                }
            }
        }
    }
}

@Composable
private fun FolderCard(folder: IndexedFolder, onRemove: () -> Unit) {
    Card(shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(folder.displayName, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(
                    text = if (folder.lastScanDate > 0) "Last scanned ${formatRelative(folder.lastScanDate)}" else "Not scanned yet",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onRemove) {
                Icon(Icons.Filled.Delete, contentDescription = "Remove", tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}

private fun formatRelative(timestamp: Long): String {
    val diffMinutes = (System.currentTimeMillis() - timestamp) / 60000
    return when {
        diffMinutes < 1 -> "just now"
        diffMinutes < 60 -> "${diffMinutes}m ago"
        diffMinutes < 1440 -> "${diffMinutes / 60}h ago"
        else -> "${diffMinutes / 1440}d ago"
    }
}
