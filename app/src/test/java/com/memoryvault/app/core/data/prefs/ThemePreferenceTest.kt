package com.memoryvault.app.core.data.prefs

import com.memoryvault.app.core.common.theme.ThemeMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThemePreferenceTest {
    @Test
    fun defaultsToLightAndRespectsExplicitChoices() = runTest {
        val settings = SettingsDataStore(RuntimeEnvironment.getApplication())
        assertEquals(ThemeMode.LIGHT, settings.themeMode.first())
        settings.setThemeMode(ThemeMode.DARK)
        assertEquals(ThemeMode.DARK, settings.themeMode.first())
        settings.setThemeMode(ThemeMode.SYSTEM)
        assertEquals(ThemeMode.SYSTEM, settings.themeMode.first())
    }
}
