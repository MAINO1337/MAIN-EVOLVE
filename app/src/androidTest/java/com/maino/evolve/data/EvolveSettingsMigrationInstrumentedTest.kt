package com.maino.evolve.data

import android.content.Context
import androidx.datastore.preferences.SharedPreferencesMigration
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class EvolveSettingsMigrationInstrumentedTest {
    @Test
    fun legacySharedPreferencesMigrateWithoutLosingUserChoices() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "legacy_evolve_settings_${System.nanoTime()}"
        val legacyPreferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        legacyPreferences.edit()
            .putBoolean("observation_enabled", true)
            .putBoolean("app_activity_observation_enabled", true)
            .putBoolean("notification_permission_prompted", true)
            .commit()

        val dataStoreFile = File(context.filesDir, "$name.preferences_pb")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val dataStore = PreferenceDataStoreFactory.create(
                migrations = { listOf(SharedPreferencesMigration(context, name)) },
                scope = scope,
                produceFile = { dataStoreFile }
            )
            val repository = EvolveSettingsRepository(dataStore)
            assertEquals(
                EvolveSettings(
                    observationEnabled = true,
                    appActivityObservationEnabled = true,
                    notificationPermissionPrompted = true
                ),
                repository.current()
            )
        } finally {
            scope.cancel()
            legacyPreferences.edit().clear().commit()
            dataStoreFile.delete()
        }
    }
}
