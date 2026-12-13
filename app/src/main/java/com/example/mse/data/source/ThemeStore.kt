package com.example.mse.data.source

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.mse.model.ThemeMode
import com.example.mse.model.ThemePrefs
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

interface ThemeStore {
    val prefs: Flow<ThemePrefs>
    suspend fun setMode(mode: ThemeMode)
    suspend fun setDynamicColor(enabled: Boolean)
}

private val Context.uiDataStore by preferencesDataStore(name = "ui_prefs")

// Вибір теми переживає перезапуск застосунку; MainActivity читає той самий потік, тож тема змінюється
// для всіх вкладок одразу, без перезапуску Activity.
class DataStoreThemeStore(private val context: Context) : ThemeStore {
    private val modeKey = stringPreferencesKey("theme_mode")
    private val dynamicKey = booleanPreferencesKey("dynamic_color")

    override val prefs: Flow<ThemePrefs> = context.uiDataStore.data
        .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
        .map { p ->
            ThemePrefs(
                mode = ThemeMode.entries.firstOrNull { it.name == p[modeKey] } ?: ThemeMode.SYSTEM,
                dynamicColor = p[dynamicKey] ?: true
            )
        }

    override suspend fun setMode(mode: ThemeMode) {
        context.uiDataStore.edit { it[modeKey] = mode.name }
    }

    override suspend fun setDynamicColor(enabled: Boolean) {
        context.uiDataStore.edit { it[dynamicKey] = enabled }
    }

    companion object {
        @Volatile private var instance: DataStoreThemeStore? = null
        fun get(context: Context): DataStoreThemeStore =
            instance ?: synchronized(this) { instance ?: DataStoreThemeStore(context.applicationContext).also { instance = it } }
    }
}
