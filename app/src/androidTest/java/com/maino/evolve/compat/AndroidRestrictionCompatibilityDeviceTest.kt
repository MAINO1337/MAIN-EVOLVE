package com.maino.evolve.compat

import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.maino.evolve.terminal.ShizukuState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Runs on the actual Android runtime under test (including API 34).
 * Does not attempt to bypass platform security or mutate device policy.
 */
@RunWith(AndroidJUnit4::class)
class AndroidRestrictionCompatibilityDeviceTest {
    @Test
    fun runtimeApiAndManufacturerAreRepresentedByCompatibilityMatrix() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val sdk = Build.VERSION.SDK_INT
        val capabilities = AndroidCompatibilityMatrix.evaluate(sdk, ShizukuState.NOT_RUNNING)
        assertTrue("Invalid Android API level: $sdk", sdk >= 26)
        assertFalse(capabilities.isEmpty())
        capabilities.forEach {
            assertTrue("Missing capability identifier", it.id.isNotBlank())
            assertTrue("Missing compatibility path for ${it.id}", it.executionPath.isNotBlank())
            assertTrue("Missing restriction note for ${it.id}", it.compatibilityNote.isNotBlank())
        }
        assertNotNull(Build.MANUFACTURER)
        assertNotNull(context.packageName)
    }

    @Test
    fun liveApiRequiresShizukuBeforePrivilegedCapabilitiesAreExposed() {
        val capabilities = AndroidCompatibilityMatrix.evaluate(Build.VERSION.SDK_INT, ShizukuState.NOT_RUNNING)
        listOf("wifi.toggle", "bluetooth.toggle", "settings.read", "settings.write").forEach { id ->
            assertEquals(id, CapabilityAvailability.REQUIRES_SHIZUKU,
                capabilities.first { it.id == id }.availability)
        }
    }

    @Test
    fun patchSessionDoesNotClaimActivationWithoutShizuku() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val engine = AndroidRestrictionPatchEngine(context)
        try {
            val session = engine.activate(shizukuReady = false)
            assertFalse("Runtime patch must not claim privileged activation without authorization.", session.active)
            assertEquals(Build.VERSION.SDK_INT, session.sdk)
            assertEquals(RuntimePatchSessionState.WAITING_FOR_SHIZUKU.name, session.status)
            assertNotNull(engine.currentSession())
        } finally {
            engine.deactivate()
        }
        assertEquals(null, engine.currentSession())
    }

    @Test
    fun patchSessionActivatesOnlyWhenShizukuAuthorizationIsReportedReady() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val engine = AndroidRestrictionPatchEngine(context)
        try {
            val session = engine.activate(shizukuReady = true)
            assertTrue(session.active)
            assertEquals(RuntimePatchSessionState.ACTIVE.name, session.status)
            assertTrue(session.shizukuRequired)
        } finally {
            engine.deactivate()
        }
    }
}
