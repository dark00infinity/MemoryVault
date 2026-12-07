package com.memoryvault.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.work.WorkManager
import com.memoryvault.app.core.common.navigation.Route
import com.memoryvault.app.core.common.theme.MemoryVaultTheme
import com.memoryvault.app.core.common.ui.LoadingScreen
import com.memoryvault.app.core.common.theme.ThemeMode
import com.memoryvault.app.feature_home.HomeScreen
import com.memoryvault.app.feature_settings.AboutScreen
import com.memoryvault.app.feature_settings.IndexedFoldersScreen
import com.memoryvault.app.feature_settings.SettingsScreen
import com.memoryvault.app.feature_upload.AddNoteScreen
import com.memoryvault.app.feature_viewer.ViewerScreen
import com.memoryvault.app.ml.storage.FolderScanWorker
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    private val mainViewModel: MainViewModel by viewModels()

    override fun onStart() {
        super.onStart()
        mainViewModel.lock.onReturned()
    }

    override fun onStop() {
        mainViewModel.lock.onLeftApp()
        super.onStop()
    }

    /**
     * What may open the lock: a strong biometric (a fingerprint or face that the phone's maker certifies as secure; a "weak"
     * one can be fooled by a photo) or, from Android 11, the phone's PIN, pattern or password. Android 10 cannot combine
     * the two in one prompt, so there it is a strong biometric with a cancel button.
     */
    private fun authenticators(): Int =
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_STRONG
        }

    private fun canUseBiometrics(): Boolean {
        val manager = BiometricManager.from(this)
        return manager.canAuthenticate(authenticators()) == BiometricManager.BIOMETRIC_SUCCESS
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
            .setAllowedAuthenticators(authenticators())
            .apply {
                // With the device credential allowed, the prompt has its own way out and a cancel button is refused.
                if (authenticators() and BiometricManager.Authenticators.DEVICE_CREDENTIAL == 0) setNegativeButtonText(getString(R.string.action_cancel))
            }
            .build()
        prompt.authenticate(promptInfo)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        FolderScanWorker.enqueueNow(WorkManager.getInstance(this))
        setContent {
            val themeMode by mainViewModel.themeMode.collectAsStateWithLifecycle(initialValue = ThemeMode.LIGHT)
            val biometricEnabled by mainViewModel.biometricEnabled.collectAsStateWithLifecycle()
            val isUnlocked by mainViewModel.lock.unlocked.collectAsStateWithLifecycle()
            val databaseReady by mainViewModel.databaseReady.collectAsStateWithLifecycle()
            // With the lock switched off the vault counts as open, so switching it on while using the
            // app does not lock the person out at once.
            LaunchedEffect(biometricEnabled, isUnlocked) {
                if (biometricEnabled == false && !isUnlocked) mainViewModel.lock.unlock()
            }
            // No biometric hardware/enrollment ever means "treat as unlocked" — otherwise
            // a user who enables this then removes their fingerprint would be locked out
            // of their own vault with no way back in.
            val requiresUnlock = biometricEnabled == true && canUseBiometrics() && !isUnlocked

            // With the app lock on (and for the blank moment before the setting is known) the screen is
            // always hidden from screenshots and the recent-apps list; otherwise only if the person chose that.
            val hideScreen by mainViewModel.hideScreen.collectAsStateWithLifecycle()
            val secure = hideScreen || biometricEnabled != false
            LaunchedEffect(secure) {
                if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }

            MemoryVaultTheme(themeMode = themeMode) {
                if (biometricEnabled == null) {
                    // The setting is still being read: show nothing rather than the vault.
                    Box(modifier = Modifier.fillMaxSize())
                } else if (requiresUnlock) {
                    LaunchedEffect(Unit) {
                        showBiometricPrompt(onSuccess = { mainViewModel.lock.unlock() })
                    }
                    BiometricLockScreen(onUnlockClick = { showBiometricPrompt(onSuccess = { mainViewModel.lock.unlock() }) })
                } else if (!databaseReady) {
                    // Still being opened, or upgraded after an update, in the background.
                    LoadingScreen()
                } else {
                val navController = rememberNavController()
                androidx.compose.runtime.CompositionLocalProvider(com.memoryvault.app.core.common.ui.LocalThumbnails provides mainViewModel.thumbnails) {
                NavHost(
                    navController = navController,
                    startDestination = Route.Home.route,
                ) {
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
                        arguments = listOf(
                            navArgument("memoryId") { type = NavType.StringType },
                            navArgument("highlight") {
                                type = NavType.StringType
                                defaultValue = ""
                            },
                        ),
                    ) { backStackEntry ->
                        val memoryId = backStackEntry.arguments?.getString("memoryId").orEmpty()
                        val highlight = backStackEntry.arguments?.getString("highlight").orEmpty()
                        ViewerScreen(navController = navController, memoryId = memoryId, highlight = highlight)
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
                    composable(Route.NewNote.route) {
                        com.memoryvault.app.feature_upload.NewNoteScreen(navController = navController)
                    }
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
            modifier = Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            com.memoryvault.app.core.common.ui.BrutalSurface(modifier = Modifier.size(96.dp), color = com.memoryvault.app.core.common.ui.Bento.Yellow, shape = RoundedCornerShape(24.dp)) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(40.dp))
                }
            }
            Spacer(Modifier.height(24.dp))
            Text(stringResource(R.string.lock_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.lock_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            com.memoryvault.app.core.common.ui.BrutalButton(onClick = onUnlockClick) {
                Text(stringResource(R.string.action_unlock), fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}
