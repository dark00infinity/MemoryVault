package com.memoryvault.app.core.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.memoryvault.app.core.common.theme.ThemeMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

// A settings file that cannot be read (zero-filled after the phone lost power mid-write, seen on a Galaxy S24 in a test app) starts the
// settings afresh instead of crashing every start of the app; all the settings have defaults.
private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "memoryvault_settings",
    corruptionHandler = androidx.datastore.core.handlers.ReplaceFileCorruptionHandler { androidx.datastore.preferences.core.emptyPreferences() },
)

@Singleton
class SettingsDataStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object Keys {
        val THEME = stringPreferencesKey("theme_mode")
        val ACTIVE_MODEL = stringPreferencesKey("active_model_id")
        val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        val HIDE_SCREEN = booleanPreferencesKey("hide_screen")
        val ONBOARDING_COMPLETE = booleanPreferencesKey("onboarding_complete")
        val EMBEDDING_MODEL = stringPreferencesKey("embedding_model")
    }

    val themeMode: Flow<ThemeMode> = context.dataStore.data.map { prefs ->
        runCatching { ThemeMode.valueOf(prefs[Keys.THEME] ?: ThemeMode.SYSTEM.name) }
            .getOrDefault(ThemeMode.SYSTEM)
    }

    val activeModelId: Flow<String?> = context.dataStore.data.map { it[Keys.ACTIVE_MODEL] }

    val biometricEnabled: Flow<Boolean> = context.dataStore.data.map { it[Keys.BIOMETRIC_ENABLED] ?: false }

    /** Blocks screenshots and hides the app's picture in the recent-apps list. */
    val hideScreen: Flow<Boolean> = context.dataStore.data.map { it[Keys.HIDE_SCREEN] ?: false }

    val onboardingComplete: Flow<Boolean> = context.dataStore.data.map { it[Keys.ONBOARDING_COMPLETE] ?: false }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME] = mode.name }
    }

    suspend fun setActiveModel(modelId: String?) {
        context.dataStore.edit { prefs ->
            if (modelId == null) prefs.remove(Keys.ACTIVE_MODEL)
            else prefs[Keys.ACTIVE_MODEL] = modelId
        }
    }


    /** Which embedding model produced the stored vectors; null means the bundled one. */
    val embeddingModel: Flow<String?> = context.dataStore.data.map { it[Keys.EMBEDDING_MODEL] }

    suspend fun setEmbeddingModel(id: String?) {
        context.dataStore.edit { prefs ->
            if (id == null) prefs.remove(Keys.EMBEDDING_MODEL) else prefs[Keys.EMBEDDING_MODEL] = id
        }
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.BIOMETRIC_ENABLED] = enabled }
    }

    suspend fun setHideScreen(hide: Boolean) {
        context.dataStore.edit { it[Keys.HIDE_SCREEN] = hide }
    }

    suspend fun setOnboardingComplete(complete: Boolean) {
        context.dataStore.edit { it[Keys.ONBOARDING_COMPLETE] = complete }
    }
}
