package com.maino.evolve.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AutomateExpressionBoundaryTest {
    @Test fun nestedArraysAndDictionariesRetainTheirStructure() {
        val value = AutomateExpressionEvaluator.evaluate(
            "{\"items\":[1,{\"name\":\"maino\"}],\"enabled\":true}"
        ) as Map<*, *>
        val items = value["items"] as List<*>
        assertEquals(1.0, items[0])
        assertEquals("maino", (items[1] as Map<*, *>)["name"])
        assertEquals(1, value["enabled"])
    }

    @Test fun negativeArrayIndicesAndChainedSubscriptsAreSupported() {
        assertEquals(30.0, AutomateExpressionEvaluator.evaluate("[10,20,30][-1]"))
        assertEquals("b", AutomateExpressionEvaluator.evaluate("{\"rows\":[\"a\",\"b\"]}[\"rows\"][1][0]"))
    }

    @Test fun collectionFunctionsAcceptArraysAndDictionaries() {
        assertEquals(listOf("a", "b"), AutomateExpressionEvaluator.evaluate("distinct([\"a\",\"a\",\"b\"])"))
        assertEquals(listOf("x", "y"), AutomateExpressionEvaluator.evaluate("keys({\"x\":1,\"y\":2})"))
        assertEquals(3.0, AutomateExpressionEvaluator.evaluate("sum({\"x\":1,\"y\":2})"))
        assertEquals("fallback", AutomateExpressionEvaluator.evaluate("coalesce(null, null, \"fallback\")"))
    }

    @Test fun parserRejectsExcessiveNestingAndInputSize() {
        val deeplyNested = "(".repeat(80) + "1" + ")".repeat(80)
        assertThrows(IllegalArgumentException::class.java) {
            AutomateExpressionEvaluator.evaluate(deeplyNested)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutomateExpressionEvaluator.evaluate("1".repeat(32_769))
        }
    }

    @Test fun parserRejectsUnknownFunctionsAndMalformedCollections() {
        assertThrows(IllegalArgumentException::class.java) {
            AutomateExpressionEvaluator.evaluate("arbitraryCode(1)")
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutomateExpressionEvaluator.evaluate("[1,]")
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutomateExpressionEvaluator.evaluate("{\"key\":}")
        }
    }
}
