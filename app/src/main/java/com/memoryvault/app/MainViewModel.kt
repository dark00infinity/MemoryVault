package com.memoryvault.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.memoryvault.app.core.common.theme.ThemeMode
import com.memoryvault.app.core.data.prefs.SettingsDataStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import com.memoryvault.app.core.data.DatabaseGate
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    private val settingsDataStore: SettingsDataStore,
    private val databaseGate: DatabaseGate,
    /** The small pictures of saved photos; needs no database. */
    val thumbnails: com.memoryvault.app.core.data.repository.ThumbnailStore,
) : ViewModel() {

    /** True once the database is open. No screen that reads saved items is built before. */
    val databaseReady: StateFlow<Boolean> = databaseGate.ready

    init {
        viewModelScope.launch { databaseGate.open() }
    }

    val themeMode: StateFlow<ThemeMode> = settingsDataStore.themeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ThemeMode.LIGHT)

    /** Null until the setting has been read: the screen shows nothing in that moment instead of opening the vault. */
    val biometricEnabled: StateFlow<Boolean?> = settingsDataStore.biometricEnabled
        .map<Boolean, Boolean?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val hideScreen: StateFlow<Boolean> = settingsDataStore.hideScreen
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val lock = AppLock()
}
