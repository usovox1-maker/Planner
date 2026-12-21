package ru.planner.standalone.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.plannerDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "planner_preferences"
)

data class PlannerSettings(
    val darkTheme: Boolean = false,
    val textScale: Float = 1.0f
)

class PlannerSettingsStore(context: Context) {
    private val store = context.applicationContext.plannerDataStore

    private object Keys {
        val darkTheme = booleanPreferencesKey("dark_theme")
        val textScale = floatPreferencesKey("text_scale")
    }

    val settings: Flow<PlannerSettings> = store.data.map { preferences ->
        PlannerSettings(
            darkTheme = preferences[Keys.darkTheme] ?: false,
            textScale = (preferences[Keys.textScale] ?: 1.0f).coerceIn(0.5f, 1.5f)
        )
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        store.edit { it[Keys.darkTheme] = enabled }
    }

    suspend fun setTextScale(scale: Float) {
        store.edit { it[Keys.textScale] = scale.coerceIn(0.5f, 1.5f) }
    }
}
