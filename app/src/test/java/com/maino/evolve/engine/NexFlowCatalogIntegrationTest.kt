package com.maino.evolve.engine

import com.nexflow.core.flowschema.FlowCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NexFlowCatalogIntegrationTest {
    @Test fun bundledUpstreamCatalogContainsRealTriggerAndActionDefinitions() {
        val stream = checkNotNull(javaClass.getResourceAsStream("/nexflow/flow-catalog.json"))
        val catalog = stream.bufferedReader(Charsets.UTF_8).use { FlowCatalog.decode(it.readText()) }
        assertFalse(catalog.triggers.isEmpty())
        assertFalse(catalog.actions.isEmpty())
        assertTrue(catalog.triggers.containsKey("WIFI"))
        assertTrue(catalog.actions.containsKey("OPEN_APP"))
        assertTrue(catalog.actions.containsKey("HTTP_REQUEST"))
    }

    @Test fun catalogRoundTripsWithoutLosingTypedKeyDefinitions() {
        val stream = checkNotNull(javaClass.getResourceAsStream("/nexflow/flow-catalog.json"))
        val catalog = stream.bufferedReader(Charsets.UTF_8).use { FlowCatalog.decode(it.readText()) }
        val restored = FlowCatalog.decode(catalog.encode())
        assertEquals(catalog.catalogVersion, restored.catalogVersion)
        assertEquals(catalog.actions.keys, restored.actions.keys)
        assertEquals(catalog.triggers.keys, restored.triggers.keys)
    }
}
