package com.maino.evolve.automation

/**
 * Evaluates a deliberately small, non-executable condition language.
 * Supports boolean literals, boolean variables, equality/inequality and numeric comparisons.
 * Missing variables or malformed expressions return null so callers can fail closed.
 */
internal object AutomationExpressionEvaluator {
    private val comparison = Regex("^([A-Za-z_][A-Za-z0-9_]*)\\s*(==|!=|>=|<=|>|<)\\s*(.*?)$")

    fun evaluate(expression: String, variables: Map<String, String>): Boolean? {
        val source = expression.trim()
        if (source.equals("true", ignoreCase = true)) return true
        if (source.equals("false", ignoreCase = true)) return false

        val match = comparison.matchEntire(source)
        if (match != null) {
            val actual = variables[match.groupValues[1]] ?: return null
            val operator = match.groupValues[2]
            val expected = unquote(match.groupValues[3].trim()) ?: return null
            return when (operator) {
                "==" -> actual == expected
                "!=" -> actual != expected
                ">", ">=", "<", "<=" -> {
                    val left = actual.toDoubleOrNull() ?: return null
                    val right = expected.toDoubleOrNull() ?: return null
                    when (operator) {
                        ">" -> left > right
                        ">=" -> left >= right
                        "<" -> left < right
                        else -> left <= right
                    }
                }
                else -> null
            }
        }

        if (!Regex("^[A-Za-z_][A-Za-z0-9_]*$").matches(source)) return null
        return when (val value = variables[source]) {
            null -> null
            "true" -> true
            "false" -> false
            else -> value.toDoubleOrNull()?.let { it != 0.0 }
        }
    }

    private fun unquote(value: String): String? {
        if (value.isEmpty()) return null
        if (value.first() == '"' || value.first() == '\'') {
            if (value.length < 2 || value.last() != value.first()) return null
            return value.substring(1, value.length - 1)
        }
        if (value.any { it.isWhitespace() }) return null
        return value
    }
}
