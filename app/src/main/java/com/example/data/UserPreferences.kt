// app/src/main/java/com/example/data/UserPreferences.kt
package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "hoptunnel_prefs")

enum class AppLanguage {
    EN,
    FA,
}

enum class AppThemeMode {
    DARK,
    LIGHT,
}

enum class AppAccent {
    SAGE,
    NEUTRAL,
    SLATE,
    AMBER,
    CORAL,
}

data class AppPreferences(
    val language: AppLanguage = AppLanguage.EN,
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val accent: AppAccent = AppAccent.SAGE,
    val selectedConfigId: Long? = null,
)

class PreferencesRepository(private val context: Context) {
    private object Keys {
        val LANGUAGE = stringPreferencesKey("language")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCENT_COLOR = stringPreferencesKey("accent_color")
        val SELECTED_CONFIG_ID = longPreferencesKey("selected_config_id")
    }

    val preferences: Flow<AppPreferences> = context.dataStore.data.map { prefs ->
        val language = when (prefs[Keys.LANGUAGE]) {
            AppLanguage.FA.name -> AppLanguage.FA
            else -> AppLanguage.EN
        }
        val themeMode = when (prefs[Keys.THEME_MODE]) {
            AppThemeMode.LIGHT.name -> AppThemeMode.LIGHT
            else -> AppThemeMode.DARK
        }
        val accent = AppAccent.entries.firstOrNull { it.name == prefs[Keys.ACCENT_COLOR] }
            ?: AppAccent.SAGE
        val selectedConfigId = prefs[Keys.SELECTED_CONFIG_ID]?.takeIf { it > 0L }

        AppPreferences(
            language = language,
            themeMode = themeMode,
            accent = accent,
            selectedConfigId = selectedConfigId,
        )
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.dataStore.edit { it[Keys.LANGUAGE] = language.name }
    }

    suspend fun setThemeMode(themeMode: AppThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = themeMode.name }
    }

    suspend fun setAccent(accent: AppAccent) {
        context.dataStore.edit { it[Keys.ACCENT_COLOR] = accent.name }
    }

    suspend fun setSelectedConfigId(configId: Long?) {
        context.dataStore.edit {
            if (configId == null) {
                it.remove(Keys.SELECTED_CONFIG_ID)
            } else {
                it[Keys.SELECTED_CONFIG_ID] = configId
            }
        }
    }
}
