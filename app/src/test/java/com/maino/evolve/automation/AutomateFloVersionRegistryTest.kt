package com.maino.evolve.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomateFloVersionRegistryTest {
    @Test fun version114EnvelopeIsRecognisedButUnvalidatedGraphSchemasStayDisabled() {
        val profile = AutomateFloVersionRegistry.profile(114)
        assertEquals(AutomateFloCompatibilityLevel.VERIFIED_ENVELOPE_ONLY, profile.compatibilityLevel)
        assertFalse(profile.canDecodeGraph)
        assertFalse(profile.blockSchemasAvailable)
    }

    @Test fun version115IsConfirmedOnlyAgainstSuppliedSample() {
        val profile = AutomateFloVersionRegistry.profile(115)
        assertEquals(AutomateFloCompatibilityLevel.SAMPLE_CONFIRMED_ENVELOPE_ONLY, profile.compatibilityLevel)
        assertFalse(profile.canDecodeGraph)
    }

    @Test fun unknownVersionsAreNotTreatedAsSupported() {
        val profile = AutomateFloVersionRegistry.profile(116)
        assertEquals(AutomateFloCompatibilityLevel.UNKNOWN_VERSION, profile.compatibilityLevel)
        assertFalse(profile.canDecodeGraph)
    }

    @Test fun knownEnvelopeVersionsAreExplicit() {
        assertEquals(setOf(114, 115), AutomateFloVersionRegistry.supportedEnvelopeVersions())
    }
}
