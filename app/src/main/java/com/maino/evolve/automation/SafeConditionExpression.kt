package com.maino.evolve.automation

/**
 * Small, deterministic expression language for sandbox conditions.
 * It deliberately has no reflection, function calls, property access, or code execution.
 */
object SafeConditionExpression {
    val builtInVariableNames = setOf(
        "battery", "batteryPercent", "charging", "wifiSsid", "networkAvailable", "simulatedLogEntries"
    )

    data class Evaluation(val success: Boolean, val value: Boolean = false, val error: String? = null)

    fun isValidVariableName(name: String): Boolean =
        name.matches(Regex("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)*"))

    private enum class Kind { IDENTIFIER, NUMBER, STRING, OPERATOR, LEFT, RIGHT }
    private data class Token(val kind: Kind, val text: String)

    private sealed interface Expr {
        data class Literal(val value: Any) : Expr
        data class Variable(val name: String) : Expr
        data class Unary(val operator: String, val child: Expr) : Expr
        data class Binary(val left: Expr, val operator: String, val right: Expr) : Expr
    }

    fun validateSyntax(expression: String): String? = runCatching {
        Parser(tokenize(expression)).parse()
    }.exceptionOrNull()?.message

    fun evaluate(expression: String, variables: Map<String, String>): Evaluation = try {
        val tree = Parser(tokenize(expression)).parse()
        Evaluation(true, truthy(evaluateNode(tree, variables)))
    } catch (error: ExpressionException) {
        Evaluation(false, error = error.message ?: "Invalid condition expression.")
    } catch (_: Exception) {
        Evaluation(false, error = "Condition expression could not be evaluated.")
    }

    private fun tokenize(source: String): List<Token> {
        if (source.isBlank()) throw ExpressionException("Condition expression is empty.")
        if (source.length > 512) throw ExpressionException("Condition expression exceeds 512 characters.")
        val tokens = mutableListOf<Token>()
        var i = 0
        while (i < source.length) {
            val c = source[i]
            if (c.isWhitespace()) { i++; continue }
            when {
                c == '(' -> { tokens += Token(Kind.LEFT, "("); i++ }
                c == ')' -> { tokens += Token(Kind.RIGHT, ")"); i++ }
                c == '"' || c == '\'' -> {
                    val quote = c
                    i++
                    val value = StringBuilder()
                    var closed = false
                    while (i < source.length) {
                        val next = source[i++]
                        if (next == quote) { closed = true; break }
                        if (next == '\\') {
                            if (i >= source.length) throw ExpressionException("Unfinished string escape.")
                            val escaped = source[i++]
                            value.append(when (escaped) { 'n' -> '\n'; 't' -> '\t'; else -> escaped })
                        } else value.append(next)
                    }
                    if (!closed) throw ExpressionException("Unterminated string literal.")
                    tokens += Token(Kind.STRING, value.toString())
                }
                c.isDigit() || (c == '-' && i + 1 < source.length && source[i + 1].isDigit()) -> {
                    val start = i++
                    while (i < source.length && (source[i].isDigit() || source[i] == '.')) i++
                    val raw = source.substring(start, i)
                    if (raw.toDoubleOrNull() == null) throw ExpressionException("Invalid number: $raw")
                    tokens += Token(Kind.NUMBER, raw)
                }
                c.isLetter() || c == '_' -> {
                    val start = i++
                    while (i < source.length && (source[i].isLetterOrDigit() || source[i] == '_' || source[i] == '.')) i++
                    tokens += Token(Kind.IDENTIFIER, source.substring(start, i))
                }
                else -> {
                    val two = source.substring(i, (i + 2).coerceAtMost(source.length))
                    val op = when {
                        two in setOf("&&", "||", "==", "!=", ">=", "<=") -> two
                        c in setOf('!', '>', '<') -> c.toString()
                        else -> throw ExpressionException("Unsupported character '$c'.")
                    }
                    tokens += Token(Kind.OPERATOR, op)
                    i += op.length
                }
            }
            if (tokens.size > 128) throw ExpressionException("Condition expression exceeds 128 tokens.")
        }
        return tokens
    }

    private class Parser(private val tokens: List<Token>) {
        private var index = 0
        private var depth = 0

        fun parse(): Expr {
            val expression = parseOr()
            if (index != tokens.size) fail("Unexpected token '${tokens[index].text}'.")
            return expression
        }

        private fun parseOr(): Expr {
            var node = parseAnd()
            while (match("||")) node = Expr.Binary(node, "||", parseAnd())
            return node
        }

        private fun parseAnd(): Expr {
            var node = parseEquality()
            while (match("&&")) node = Expr.Binary(node, "&&", parseEquality())
            return node
        }

        private fun parseEquality(): Expr {
            var node = parseComparison()
            while (peek("==") || peek("!=")) {
                val operator = tokens[index++].text
                node = Expr.Binary(node, operator, parseComparison())
            }
            return node
        }

        private fun parseComparison(): Expr {
            var node = parseUnary()
            while (peek(">") || peek(">=") || peek("<") || peek("<=")) {
                val operator = tokens[index++].text
                node = Expr.Binary(node, operator, parseUnary())
            }
            return node
        }

        private fun parseUnary(): Expr {
            if (match("!")) return Expr.Unary("!", parseUnary())
            return parsePrimary()
        }

        private fun parsePrimary(): Expr {
            if (index >= tokens.size) fail("Expected a value.")
            val token = tokens[index++]
            return when (token.kind) {
                Kind.LEFT -> {
                    if (++depth > 16) fail("Condition nesting exceeds 16 levels.")
                    val node = parseOr()
                    if (index >= tokens.size || tokens[index].kind != Kind.RIGHT) fail("Missing closing parenthesis.")
                    index++
                    depth--
                    node
                }
                Kind.STRING -> Expr.Literal(token.text)
                Kind.NUMBER -> Expr.Literal(token.text.toDouble())
                Kind.IDENTIFIER -> when (token.text.lowercase()) {
                    "true" -> Expr.Literal(true)
                    "false" -> Expr.Literal(false)
                    else -> Expr.Variable(token.text)
                }
                else -> fail("Expected a value, found '${token.text}'.")
            }
        }

        private fun match(operator: String): Boolean {
            if (!peek(operator)) return false
            index++
            return true
        }

        private fun peek(operator: String): Boolean =
            index < tokens.size && tokens[index].kind == Kind.OPERATOR && tokens[index].text == operator

        private fun fail(message: String): Nothing = throw ExpressionException(message)
    }

    private fun evaluateNode(expression: Expr, variables: Map<String, String>): Any = when (expression) {
        is Expr.Literal -> expression.value
        is Expr.Variable -> {
            val raw = variables[expression.name]
                ?: throw ExpressionException("Unknown variable '${expression.name}'.")
            raw.toTypedValue()
        }
        is Expr.Unary -> {
            val value = evaluateNode(expression.child, variables)
            when (expression.operator) {
                "!" -> !truthy(value)
                else -> throw ExpressionException("Unsupported unary operator.")
            }
        }
        is Expr.Binary -> {
            val left = evaluateNode(expression.left, variables)
            if (expression.operator == "&&" && !truthy(left)) false
            else if (expression.operator == "||" && truthy(left)) true
            else {
                val right = evaluateNode(expression.right, variables)
                when (expression.operator) {
                    "&&" -> truthy(left) && truthy(right)
                    "||" -> truthy(left) || truthy(right)
                    "==" -> equalValues(left, right)
                    "!=" -> !equalValues(left, right)
                    ">", ">=", "<", "<=" -> {
                        val a = left as? Double ?: throw ExpressionException("Ordered comparisons require numeric values.")
                        val b = right as? Double ?: throw ExpressionException("Ordered comparisons require numeric values.")
                        when (expression.operator) {
                            ">" -> a > b
                            ">=" -> a >= b
                            "<" -> a < b
                            else -> a <= b
                        }
                    }
                    else -> throw ExpressionException("Unsupported operator.")
                }
            }
        }
    }

    private fun String.toTypedValue(): Any = when {
        equals("true", true) -> true
        equals("false", true) -> false
        toDoubleOrNull() != null -> toDouble()
        else -> this
    }

    private fun equalValues(left: Any, right: Any): Boolean = when {
        left is Double && right is Double -> left == right
        left is Boolean && right is Boolean -> left == right
        else -> left.toString() == right.toString()
    }

    private fun truthy(value: Any): Boolean = when (value) {
        is Boolean -> value
        is Double -> value != 0.0
        else -> value.toString().isNotEmpty()
    }

    private class ExpressionException(message: String) : IllegalArgumentException(message)
}
