package com.maino.evolve.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomateExpressionEvaluatorTest {
    @Test fun evaluatesArithmeticAndPrecedence() {
        assertEquals(14.0, AutomateExpressionEvaluator.evaluate("2 + 3 * 4"))
        assertEquals(3.0, AutomateExpressionEvaluator.evaluate("10 // 3"))
        assertEquals(2.0, AutomateExpressionEvaluator.evaluate("12 % 5"))
    }

    @Test fun evaluatesTextConcatenationAndCoercion() {
        assertEquals("Goodbye", AutomateExpressionEvaluator.evaluate("\"Good\" ++ \"bye\""))
        assertEquals("22", AutomateExpressionEvaluator.evaluate("2 ++ 2"))
        assertEquals("-", AutomateExpressionEvaluator.evaluate("\"-\""))
        assertEquals("+", AutomateExpressionEvaluator.evaluate("\"+\""))
        assertEquals("!", AutomateExpressionEvaluator.evaluate("\"!\""))
        assertEquals(255.0, AutomateExpressionEvaluator.evaluate("+\"0xFF\""))
    }

    @Test fun evaluatesComparisonsLogicalAndTernary() {
        assertEquals(1, AutomateExpressionEvaluator.evaluate("3 >= 3"))
        assertEquals(0, AutomateExpressionEvaluator.evaluate("!3"))
        assertEquals("two", AutomateExpressionEvaluator.evaluate("2 = 2 ? \"two\" : \"other\""))
        assertEquals(3.0, AutomateExpressionEvaluator.evaluate("2 && 3"))
        assertEquals(2.0, AutomateExpressionEvaluator.evaluate("2 || 3"))
    }

    @Test fun supportsArrayDictionaryAndSubscriptExpressions() {
        assertEquals(2.0, AutomateExpressionEvaluator.evaluate("[1,2,3][1]"))
        assertEquals(2.0, AutomateExpressionEvaluator.evaluate("{\"a\":1,\"b\":2}[\"b\"]"))
        assertEquals(3, AutomateExpressionEvaluator.evaluate("#[1,2,3]"))
        assertEquals(2, AutomateExpressionEvaluator.evaluate("#{\"a\":1,\"b\":2}"))
    }

    @Test fun resolvesVariablesAndUsesAutomateTruthiness() {
        assertEquals(42.0, AutomateExpressionEvaluator.evaluate("answer + 2", mapOf("answer" to "40")))
        assertTrue(AutomateExpressionEvaluator.truthy(listOf(1)))
        assertFalse(AutomateExpressionEvaluator.truthy(emptyList<Any>()))
        assertFalse(AutomateExpressionEvaluator.truthy(""))
    }

    @Test fun rejectsUnknownVariablesAndUnsupportedCode() {
        runCatching { AutomateExpressionEvaluator.evaluate("unknown + 1") }.onSuccess { throw AssertionError("Unknown variable was accepted") }
        runCatching { AutomateExpressionEvaluator.evaluate("System.exit(0)") }.onSuccess { throw AssertionError("Unsupported code was accepted") }
    }

    @Test fun evaluatesCommonAutomateFunctionsAndInterpolation() {
        assertEquals(listOf("a", "b", "c"), AutomateExpressionEvaluator.evaluate("split(\"a,b,c\", \",\" )"))
        assertEquals("a-b-c", AutomateExpressionEvaluator.evaluate("join([\"a\",\"b\",\"c\"], \"-\")"))
        assertEquals(1, AutomateExpressionEvaluator.evaluate("contains([\"a\",\"b\"], \"b\")"))
        assertEquals("Value 42", AutomateExpressionEvaluator.evaluate("\"Value {answer + 2}\"", mapOf("answer" to "40")))
        assertEquals(6.0, AutomateExpressionEvaluator.evaluate("sum([1,2,3])"))
    }


    @Test fun supportsAutomateHexBinaryAndBigIntegerLiterals() {
        assertEquals(255.0, AutomateExpressionEvaluator.evaluate("0xFF"))
        assertEquals(3.0, AutomateExpressionEvaluator.evaluate("0b11"))
        assertEquals(java.math.BigInteger("100000000000000000000"),
            AutomateExpressionEvaluator.evaluate("99999999999999999999n + 1n"))
    }


    @Test fun parsesAndPreservesAutomateDictionaryConversionTypes() {
        val source = "{\"count\" as Int: 3, \"link\" as Uri: \"https://example.com\"}"
        val dictionary = AutomateExpressionEvaluator.evaluate(source) as Map<*, *>
        assertEquals(AutomateTypedValue(3.0, "Int"), dictionary["count"])
        assertEquals(AutomateTypedValue("https://example.com", "Uri"), dictionary["link"])
        assertEquals("{\"count\" as Int:3.0,\"link\" as Uri:\"https://example.com\"}", AutomateExpressionEvaluator.toExpressionSource(dictionary))
    }


    @Test fun formatsAutomateTimestamps() {
        assertEquals("1970", AutomateExpressionEvaluator.evaluate("dateFormat(0, \"yyyy\", \"UTC\")"))
    }

}
