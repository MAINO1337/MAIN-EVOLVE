package com.maino.evolve.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NexFlowUiConfigResolverTest {
    @Test fun keepsPlainTextAndEscapesLeadingEquals() {
        assertEquals("hello", NexFlowUiConfigResolver.resolve("hello", emptyMap()).getOrThrow())
        assertEquals("=literal", NexFlowUiConfigResolver.resolve("==literal", emptyMap()).getOrThrow())
    }

    @Test fun resolvesVariablesAndExpressions() {
        assertEquals(
            "com.example.app",
            NexFlowUiConfigResolver.resolve("=targetPackage", mapOf("targetPackage" to "com.example.app")).getOrThrow()
        )
        assertEquals(
            "Maino-42",
            NexFlowUiConfigResolver.resolve("=user + \"-\" + id", mapOf("user" to "Maino", "id" to "42")).getOrThrow()
        )
    }

    @Test fun failsClosedForUnknownVariablesOrInvalidExpressions() {
        assertTrue(NexFlowUiConfigResolver.resolve("=missingVariable", emptyMap()).isFailure)
        assertTrue(NexFlowUiConfigResolver.resolve("=(", emptyMap()).isFailure)
    }
}
