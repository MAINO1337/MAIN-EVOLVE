package com.maino.evolve.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EvolveSettingsRepositoryTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun defaultsAreOffAndPersistedSettingsRoundTrip() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val dataStore = PreferenceDataStoreFactory.create(
                scope = scope,
                produceFile = { File(temporaryFolder.root, "settings.preferences_pb") }
            )
            val repository = EvolveSettingsRepository(dataStore)

            assertEquals(EvolveSettings(), repository.current())

            repository.setObservationEnabled(true)
            repository.setAppActivityObservationEnabled(true)
            repository.markNotificationPermissionPrompted()

            assertEquals(
                EvolveSettings(
                    observationEnabled = true,
                    appActivityObservationEnabled = true,
                    notificationPermissionPrompted = true
                ),
                repository.current()
            )

            repository.setObservationEnabled(false)
            assertEquals(false, repository.current().observationEnabled)
            assertEquals(true, repository.current().appActivityObservationEnabled)
        } finally {
            scope.cancel()
        }
    }
}
