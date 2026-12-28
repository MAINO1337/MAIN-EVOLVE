package com.maino.evolve.compat

import com.maino.evolve.terminal.ShizukuState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidCompatibilityMatrixTest {
    private fun capability(sdk: Int, shizuku: ShizukuState, id: String) =
        AndroidCompatibilityMatrix.evaluate(sdk, shizuku).firstOrNull { it.id == id }

    @Test
    fun androidVersionsExposeSameExplicitCapabilityInventory() {
        val expected = setOf("wifi.toggle", "bluetooth.toggle", "settings.read", "settings.write", "packages.install")
        listOf(26, 28, 29, 30, 31, 32, 33, 34, 35, 36).forEach { sdk ->
            assertEquals("Capability inventory changed at API $sdk", expected,
                AndroidCompatibilityMatrix.evaluate(sdk, ShizukuState.READY).map { it.id }.toSet())
        }
    }

    @Test
    fun privilegedOperationsNeverAppearAvailableWithoutShizukuAuthorization() {
        listOf(26, 28, 29, 30, 31, 32, 33, 34, 35, 36).forEach { sdk ->
            listOf(ShizukuState.NOT_RUNNING, ShizukuState.PERMISSION_REQUIRED, ShizukuState.UNSUPPORTED).forEach { state ->
                AndroidCompatibilityMatrix.evaluate(sdk, state)
                    .filter { it.id != "packages.install" }
                    .forEach { capability ->
                        assertEquals("${capability.id} incorrectly available at API $sdk for $state",
                            CapabilityAvailability.REQUIRES_SHIZUKU, capability.availability)
                    }
            }
        }
    }

    @Test
    fun authorizedShizukuEnablesOnlyImplementedCapabilities() {
        val capabilities = AndroidCompatibilityMatrix.evaluate(34, ShizukuState.READY)
        listOf("wifi.toggle", "bluetooth.toggle", "settings.read", "settings.write").forEach { id ->
            assertEquals(id, CapabilityAvailability.AVAILABLE, capability(34, ShizukuState.READY, id)?.availability)
        }
        assertEquals(CapabilityAvailability.NOT_IMPLEMENTED,
            capability(34, ShizukuState.READY, "packages.install")?.availability)
    }

    @Test
    fun android12AndLaterBluetoothCapabilityDocumentsOemRuntimeRestrictions() {
        listOf(31, 32, 33, 34, 35, 36).forEach { sdk ->
            val note = capability(sdk, ShizukuState.READY, "bluetooth.toggle")?.compatibilityNote
            assertNotNull(note)
            assertTrue("API $sdk must disclose OEM variation", note!!.contains("OEM"))
        }
    }

    @Test
    fun preAndroid12BluetoothCapabilityDocumentsLegacyCommandVariation() {
        listOf(26, 28, 29, 30).forEach { sdk ->
            val note = capability(sdk, ShizukuState.READY, "bluetooth.toggle")?.compatibilityNote
            assertNotNull(note)
            assertTrue("API $sdk must disclose legacy command variation", note!!.contains("Legacy Android"))
        }
    }

    @Test
    fun unimplementedPackageInstallationNeverClaimsAvailability() {
        listOf(ShizukuState.READY, ShizukuState.NOT_RUNNING, ShizukuState.PERMISSION_REQUIRED).forEach { state ->
            assertEquals(CapabilityAvailability.NOT_IMPLEMENTED,
                capability(34, state, "packages.install")?.availability)
        }
    }

    @Test
    fun compatibilityPathsAreInspectableAndNonEmpty() {
        AndroidCompatibilityMatrix.evaluate(34, ShizukuState.READY).forEach {
            assertFalse(it.executionPath.isBlank())
            assertFalse(it.compatibilityNote.isBlank())
        }
    }
}
