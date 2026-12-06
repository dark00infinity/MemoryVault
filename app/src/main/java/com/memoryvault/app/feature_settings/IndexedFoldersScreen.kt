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
import com.memoryvault.app.core.common.ui.BrutalButton
import com.memoryvault.app.core.common.ui.BrutalSurface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.memoryvault.app.R
import com.memoryvault.app.core.common.ui.EmptyState
import com.memoryvault.app.core.common.ui.PlatformFormats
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
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(stringResource(R.string.folders_title)) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.scanNow() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.folders_scan_now))
                    }
                },
            )
        },
        floatingActionButton = {
            BrutalButton(onClick = { addFolderLauncher.launch(null) }, modifier = Modifier.padding(16.dp)) {
                Icon(Icons.Filled.CreateNewFolder, contentDescription = null)
                Text(stringResource(R.string.folders_add), fontWeight = FontWeight.ExtraBold)
            }
        },
    ) { paddingValues ->
        if (folders.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
                EmptyState(
                    title = stringResource(R.string.folders_empty),
                    subtitle = stringResource(R.string.folders_empty_hint),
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
                        stringResource(R.string.folders_intro),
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
    BrutalSurface(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Folder, contentDescription = null)
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(folder.displayName, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Text(
                    text = if (folder.lastScanDate > 0) {
                        stringResource(R.string.folders_last_scanned, PlatformFormats.relative(folder.lastScanDate))
                    } else {
                        stringResource(R.string.folders_not_scanned)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onRemove) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.action_remove),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
