package ru.planner.standalone.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "planner_settings")

class SettingsStore(private val context: Context) {
    private object Keys {
        val darkTheme = booleanPreferencesKey("dark_theme")
        val textScale = floatPreferencesKey("text_scale")
        val notificationsEnabled = booleanPreferencesKey("notifications_enabled")
        val notificationSound = booleanPreferencesKey("notification_sound")
        val notificationPopups = booleanPreferencesKey("notification_popups")
        val appPinHash = stringPreferencesKey("app_pin_hash")
    }

    val darkTheme: Flow<Boolean> = context.settingsDataStore.data.map { it[Keys.darkTheme] ?: false }
    val textScale: Flow<Float> = context.settingsDataStore.data.map { (it[Keys.textScale] ?: 1f).coerceIn(0.5f, 1.5f) }
    val notificationsEnabled: Flow<Boolean> = context.settingsDataStore.data.map { it[Keys.notificationsEnabled] ?: true }

    suspend fun setDarkTheme(enabled: Boolean) { context.settingsDataStore.edit { it[Keys.darkTheme] = enabled } }
    suspend fun setTextScale(scale: Float) { context.settingsDataStore.edit { it[Keys.textScale] = scale.coerceIn(0.5f, 1.5f) } }
    suspend fun setNotificationsEnabled(enabled: Boolean) { context.settingsDataStore.edit { it[Keys.notificationsEnabled] = enabled } }
}
