package com.memoryvault.app.core.common.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.graphics.vector.ImageVector

sealed class Route(val route: String) {
    data object Home : Route("home")
    data object NewNote : Route("new_note")
    data object AddNote : Route("add_note/{memoryId}") {
        fun createRoute(memoryId: String) = "add_note/$memoryId"
    }
    data object Viewer : Route("viewer/{memoryId}?highlight={highlight}") {
        fun createRoute(memoryId: String, highlight: String = ""): String {
            val encoded = android.net.Uri.encode(highlight)
            return if (encoded.isEmpty()) "viewer/$memoryId" else "viewer/$memoryId?highlight=$encoded"
        }
    }

    data object Settings : Route("settings")
    data object About : Route("about")
    data object IndexedFolders : Route("indexed_folders")
}

data class BottomNavItem(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

val bottomNavItems = listOf(
    BottomNavItem(Route.Home.route, "Home", Icons.Filled.Home),
    BottomNavItem(Route.Settings.route, "Settings", Icons.Filled.Settings),
)
