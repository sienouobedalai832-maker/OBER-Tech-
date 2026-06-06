package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {
    companion object {
        val GROQ_API_KEY = stringPreferencesKey("groq_api_key") // fallback or overriden
        val IS_DARK_MODE = booleanPreferencesKey("is_dark_mode")
        val THEME_COLOR_INDEX = intPreferencesKey("theme_color_index")
    }

    val groqApiKey: Flow<String?> = context.dataStore.data.map { preferences ->
        preferences[GROQ_API_KEY]
    }

    val isDarkMode: Flow<Boolean?> = context.dataStore.data.map { preferences ->
        preferences[IS_DARK_MODE]
    }

    val themeColorIndex: Flow<Int> = context.dataStore.data.map { preferences ->
        preferences[THEME_COLOR_INDEX] ?: 0
    }

    suspend fun saveGroqApiKey(key: String) {
        context.dataStore.edit { preferences ->
            preferences[GROQ_API_KEY] = key
        }
    }

    suspend fun setDarkMode(isDark: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[IS_DARK_MODE] = isDark
        }
    }

    suspend fun setThemeColorIndex(index: Int) {
        context.dataStore.edit { preferences ->
            preferences[THEME_COLOR_INDEX] = index
        }
    }
}
