package com.maino.evolve.automation

import org.junit.Assert.*
import org.junit.Test

class SafeConditionExpressionTest {
    @Test fun evaluatesTypedComparisonsAndBooleanPrecedence() {
        val variables = mapOf("battery" to "18", "charging" to "false", "mode" to "night")
        assertTrue(SafeConditionExpression.evaluate("battery <= 20 && !charging", variables).value)
        assertTrue(SafeConditionExpression.evaluate("(battery > 50 || charging) && mode == \"night\"", variables).success)
        assertFalse(SafeConditionExpression.evaluate("(battery > 50 || charging) && mode == \"night\"", variables).value)
    }

    @Test fun supportsStringEqualityAndBooleanLiterals() {
        assertTrue(SafeConditionExpression.evaluate("ssid == \"Workshop WiFi\" && true", mapOf("ssid" to "Workshop WiFi")).value)
        assertFalse(SafeConditionExpression.evaluate("ssid != \"Workshop WiFi\"", mapOf("ssid" to "Workshop WiFi")).value)
    }

    @Test fun rejectsUnknownVariablesAndMalformedExpressions() {
        val unknown = SafeConditionExpression.evaluate("missing == 1", emptyMap())
        assertFalse(unknown.success)
        assertTrue(unknown.error.orEmpty().contains("Unknown variable"))
        assertNotNull(SafeConditionExpression.validateSyntax("battery >"))
        assertNotNull(SafeConditionExpression.validateSyntax("battery == 1 && (charging"))
    }

    @Test fun enforcesExpressionResourceLimits() {
        assertNotNull(SafeConditionExpression.validateSyntax("(".repeat(17) + "true" + ")".repeat(17)))
        assertNotNull(SafeConditionExpression.validateSyntax("true ".repeat(130)))
        assertNotNull(SafeConditionExpression.validateSyntax("x".repeat(513)))
    }

    @Test fun shortCircuitsBooleanOperators() {
        assertTrue(SafeConditionExpression.evaluate("false && unknown == 1", emptyMap()).success)
        assertTrue(SafeConditionExpression.evaluate("true || unknown == 1", emptyMap()).value)
    }
}
