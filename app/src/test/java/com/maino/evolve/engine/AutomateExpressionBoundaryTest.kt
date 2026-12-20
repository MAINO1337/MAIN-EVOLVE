package com.maino.evolve.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AutomateExpressionBoundaryTest {
    @Test fun nestedArraysAndDictionariesRetainTheirStructure() {
        val value = AutomateExpressionEvaluator.evaluate(
            "{\"items\":[1,{\"name\":\"maino\"}],\"enabled\":1}"
        ) as Map<*, *>
        val items = value["items"] as List<*>
        assertEquals(1.0, items[0])
        assertEquals("maino", (items[1] as Map<*, *>)["name"])
        assertEquals(1.0, value["enabled"])
    }

    @Test fun negativeArrayIndicesAndChainedSubscriptsAreSupported() {
        assertEquals(30.0, AutomateExpressionEvaluator.evaluate("[10,20,30][-1]"))
        assertEquals(98, AutomateExpressionEvaluator.evaluate("{\"rows\":[\"a\",\"b\"]}[\"rows\"][1][0]"))
    }

    @Test fun collectionFunctionsAcceptArraysAndDictionaries() {
        assertEquals(listOf("a", "b"), AutomateExpressionEvaluator.evaluate("distinct([\"a\",\"a\",\"b\"])"))
        assertEquals(listOf("x", "y"), AutomateExpressionEvaluator.evaluate("keys({\"x\":1,\"y\":2})"))
        assertEquals(3.0, AutomateExpressionEvaluator.evaluate("sum({\"x\":1,\"y\":2})"))
        assertEquals("fallback", AutomateExpressionEvaluator.evaluate("coalesce(null, null, \"fallback\")"))
    }

    @Test fun variableNamesAreResolvedCaseInsensitively() {
        val variables = mapOf("WiFiSsid" to "THE CAPITAL - CONNECT", "BatteryPercent" to "42")
        assertEquals("THE CAPITAL - CONNECT", AutomateExpressionEvaluator.evaluate("wifissid", variables))
        assertEquals(42.0, AutomateExpressionEvaluator.evaluate("BATTERYPERCENT", variables))
    }

    @Test fun automateTruthinessTreatsEmptyCollectionsAndNanAsFalse() {
        assertEquals(false, AutomateExpressionEvaluator.truthy(null))
        assertEquals(false, AutomateExpressionEvaluator.truthy(0.0))
        assertEquals(false, AutomateExpressionEvaluator.truthy(Double.NaN))
        assertEquals(false, AutomateExpressionEvaluator.truthy(""))
        assertEquals(false, AutomateExpressionEvaluator.truthy(emptyList<Any>()))
        assertEquals(false, AutomateExpressionEvaluator.truthy(emptyMap<String, Any>()))
        assertEquals(true, AutomateExpressionEvaluator.truthy(listOf(0)))
        assertEquals(true, AutomateExpressionEvaluator.truthy(mapOf("x" to 0)))
    }

    @Test fun logicalAndConditionalOperatorsDoNotEvaluateUnselectedBranches() {
        assertEquals(0.0, AutomateExpressionEvaluator.evaluate("0 && missingVariable"))
        assertEquals(1.0, AutomateExpressionEvaluator.evaluate("1 || unknownFunction(1)"))
        assertEquals("selected", AutomateExpressionEvaluator.evaluate("1 ? \"selected\" : missingVariable"))
        assertEquals("fallback", AutomateExpressionEvaluator.evaluate("0 ? missingVariable : \"fallback\""))
        assertEquals(0.0, AutomateExpressionEvaluator.evaluate("0 && (1n + 2)"))
        assertEquals(1.0, AutomateExpressionEvaluator.evaluate("1 || [1][\"bad\"]"))
        assertEquals("selected", AutomateExpressionEvaluator.evaluate("1 ? \"selected\" : (1n + 2)"))
    }

    @Test fun builtInConstantsAndBooleanLiteralRestrictionsMatchAutomate() {
        assertEquals(Math.PI, AutomateExpressionEvaluator.evaluate("Pi"))
        assertEquals(Double.POSITIVE_INFINITY, AutomateExpressionEvaluator.evaluate("Infinity"))
        assertEquals(true, (AutomateExpressionEvaluator.evaluate("NaN") as Double).isNaN())
        assertEquals(0.0, AutomateExpressionEvaluator.evaluate("Now - Now"))
        assertThrows(IllegalArgumentException::class.java) {
            AutomateExpressionEvaluator.evaluate("true")
        }
    }

    @Test fun comparisonOperatorsFollowAutomateTypeRules() {
        assertEquals(1, AutomateExpressionEvaluator.evaluate("null < -5"))
        assertEquals(1, AutomateExpressionEvaluator.evaluate("Infinity > 999999"))
        assertEquals(0, AutomateExpressionEvaluator.evaluate("5 < \"text\""))
        assertEquals(0, AutomateExpressionEvaluator.evaluate("5 > \"text\""))
        assertEquals(0, AutomateExpressionEvaluator.evaluate("5 <= \"text\""))
        assertEquals(0, AutomateExpressionEvaluator.evaluate("5 >= \"text\""))
        assertEquals(1, AutomateExpressionEvaluator.evaluate("\"A\" < \"a\""))
        assertEquals(1, AutomateExpressionEvaluator.evaluate("null = null"))
        assertEquals(0, AutomateExpressionEvaluator.evaluate("[1] = [1]"))
        assertEquals(0, AutomateExpressionEvaluator.evaluate("5 != \"5\""))
        assertEquals(0, AutomateExpressionEvaluator.evaluate("[1] != [1]"))
    }

    @Test fun bigintArithmeticRequiresConsistentNumericTypes() {
        assertEquals(java.math.BigInteger("1"), AutomateExpressionEvaluator.evaluate("5n & 3n"))
        assertEquals(java.math.BigInteger("4"), AutomateExpressionEvaluator.evaluate("8n >> 1n"))
        assertThrows(IllegalArgumentException::class.java) {
            AutomateExpressionEvaluator.evaluate("1n + 2")
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutomateExpressionEvaluator.evaluate("1n * 2")
        }
    }

    @Test fun bigintSerializationAndRadixNumberTypesStayDistinct() {
        assertEquals("bigint", AutomateExpressionEvaluator.evaluate("type(5n)"))
        assertEquals("number", AutomateExpressionEvaluator.evaluate("type(0xFFFFFFFFFFFFFFFF)"))
        assertEquals("5n", AutomateExpressionEvaluator.toExpressionSource(java.math.BigInteger("5")))
        assertEquals(java.math.BigInteger("5"), AutomateExpressionEvaluator.evaluate(
            AutomateExpressionEvaluator.toExpressionSource(java.math.BigInteger("5"))
        ))
    }

    @Test fun textEscapesSupportUnicodeAndLiteralInterpolationBraces() {
        assertEquals("Literal {name} and A", AutomateExpressionEvaluator.evaluate("\"Literal \\{name} and \\u0041\""))
    }

    @Test fun textLengthAndSubscriptUseUnicodeCodePoints() {
        assertEquals(1, AutomateExpressionEvaluator.evaluate("#\"😀\""))
        assertEquals(0x1F600, AutomateExpressionEvaluator.evaluate("\"😀\"[0]"))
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
