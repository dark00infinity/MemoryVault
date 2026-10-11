package com.memoryvault.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.work.WorkManager
import com.memoryvault.app.core.common.navigation.Route
import com.memoryvault.app.core.common.theme.MemoryVaultTheme
import com.memoryvault.app.core.common.theme.ThemeMode
import com.memoryvault.app.feature_home.HomeScreen
import com.memoryvault.app.feature_settings.AboutScreen
import com.memoryvault.app.feature_settings.IndexedFoldersScreen
import com.memoryvault.app.feature_settings.SettingsScreen
import com.memoryvault.app.feature_upload.AddNoteScreen
import com.memoryvault.app.feature_viewer.ViewerScreen
import com.memoryvault.app.feature_home.SplashScreen
import com.memoryvault.app.ml.storage.FolderScanWorker
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    private fun canUseBiometrics(): Boolean {
        val manager = BiometricManager.from(this)
        return manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
            BiometricManager.BIOMETRIC_SUCCESS
    }

    private fun showBiometricPrompt(onSuccess: () -> Unit) {
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }
            },
        )
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.biometric_prompt_title))
            .setSubtitle(getString(R.string.biometric_prompt_subtitle))
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
            .setNegativeButtonText(getString(R.string.action_cancel))
            .build()
        prompt.authenticate(promptInfo)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        FolderScanWorker.enqueueNow(WorkManager.getInstance(this))
        setContent {
            val mainViewModel: MainViewModel = hiltViewModel()
            val themeMode by mainViewModel.themeMode.collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
            val biometricEnabled by mainViewModel.biometricEnabled.collectAsStateWithLifecycle(initialValue = false)
            // No biometric hardware/enrollment ever means "treat as unlocked" — otherwise
            // a user who enables this then removes their fingerprint would be locked out
            // of their own vault with no way back in.
            var isUnlocked by rememberSaveable { mutableStateOf(false) }
            val requiresUnlock = biometricEnabled && canUseBiometrics() && !isUnlocked

            MemoryVaultTheme(themeMode = themeMode) {
                if (requiresUnlock) {
                    LaunchedEffect(Unit) {
                        showBiometricPrompt(onSuccess = { isUnlocked = true })
                    }
                    BiometricLockScreen(onUnlockClick = { showBiometricPrompt(onSuccess = { isUnlocked = true }) })
                } else {
                val navController = rememberNavController()
                NavHost(
                    navController = navController,
                    startDestination = Route.Splash.route,
                ) {
                    composable(Route.Splash.route) {
                        SplashScreen(navController = navController)
                    }
                    composable(Route.Home.route) {
                        HomeScreen(navController = navController)
                    }
                    composable(
                        route = Route.AddNote.route,
                        arguments = listOf(navArgument("memoryId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val memoryId = backStackEntry.arguments?.getString("memoryId").orEmpty()
                        AddNoteScreen(navController = navController, memoryId = memoryId)
                    }
                    composable(
                        route = Route.Viewer.route,
                        arguments = listOf(navArgument("memoryId") { type = NavType.StringType }),
                    ) { backStackEntry ->
                        val memoryId = backStackEntry.arguments?.getString("memoryId").orEmpty()
                        ViewerScreen(navController = navController, memoryId = memoryId)
                    }
                    composable(Route.Settings.route) {
                        SettingsScreen(navController = navController)
                    }
                    composable(Route.About.route) {
                        AboutScreen(navController = navController)
                    }
                    composable(Route.IndexedFolders.route) {
                        IndexedFoldersScreen(navController = navController)
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun BiometricLockScreen(onUnlockClick: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                Icons.Filled.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.height(56.dp),
            )
            Text(stringResource(R.string.lock_title), style = MaterialTheme.typography.titleLarge)
            Button(onClick = onUnlockClick) {
                Text(stringResource(R.string.action_unlock))
            }
        }
    }
}
