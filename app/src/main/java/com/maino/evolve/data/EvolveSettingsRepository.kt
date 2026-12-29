package com.maino.evolve.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.evolveSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "evolve_settings",
    produceMigrations = { context ->
        listOf(SharedPreferencesMigration(context, "evolve_settings"))
    }
)

internal fun provideEvolveSettingsDataStore(context: Context): DataStore<Preferences> =
    context.evolveSettingsDataStore

data class EvolveSettings(
    val observationEnabled: Boolean = false,
    val appActivityObservationEnabled: Boolean = false,
    val notificationPermissionPrompted: Boolean = false
)

class EvolveSettingsRepository(
    private val dataStore: DataStore<Preferences>
) {
    private object Keys {
        val observationEnabled = booleanPreferencesKey("observation_enabled")
        val appActivityObservationEnabled = booleanPreferencesKey("app_activity_observation_enabled")
        val notificationPermissionPrompted = booleanPreferencesKey("notification_permission_prompted")
    }

    val settings: Flow<EvolveSettings> = dataStore.data
        .catch { failure ->
            if (failure is IOException) emit(emptyPreferences()) else throw failure
        }
        .map { preferences ->
            EvolveSettings(
                observationEnabled = preferences[Keys.observationEnabled] ?: false,
                appActivityObservationEnabled = preferences[Keys.appActivityObservationEnabled] ?: false,
                notificationPermissionPrompted = preferences[Keys.notificationPermissionPrompted] ?: false
            )
        }

    suspend fun current(): EvolveSettings = settings.first()

    suspend fun setObservationEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.observationEnabled] = enabled }
    }

    suspend fun setAppActivityObservationEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.appActivityObservationEnabled] = enabled }
    }

    suspend fun markNotificationPermissionPrompted() {
        dataStore.edit { it[Keys.notificationPermissionPrompted] = true }
    }
}
