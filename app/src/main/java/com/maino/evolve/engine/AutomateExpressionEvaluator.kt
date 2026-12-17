package com.maino.evolve.engine

/**
 * Independent evaluator for the documented Automate expression subset.
 *
 * This is intentionally not JavaScript/eval. It uses a bounded parser and a
 * closed operator/function set so imported expressions cannot execute code.
 * Unsupported syntax throws and is surfaced as a blocked workflow result.
 */
object AutomateExpressionEvaluator {
    private const val MAX_TOKENS = 2_000
    private const val MAX_DEPTH = 64

    fun evaluate(source: String, variables: Map<String, String> = emptyMap()): Any? {
        require(source.length <= 32_768) { "Expression exceeds 32 KiB." }
        return Parser(source, variables).parse()
    }

    fun truthy(value: Any?): Boolean = when (value) {
        null -> false
        is Boolean -> value
        is Number -> value.toDouble() != 0.0 && !value.toDouble().isNaN()
        is String -> value.isNotEmpty()
        is List<*> -> value.isNotEmpty()
        is Map<*, *> -> value.isNotEmpty()
        else -> true
    }

    fun toExpressionSource(value: Any?): String = when (value) {
        null -> "null"
        is String -> "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r") + "\""
        is Number -> value.toString()
        is Boolean -> if (value) "1" else "0"
        is List<*> -> value.joinToString(prefix = "[", postfix = "]") { toExpressionSource(it) }
        is Map<*, *> -> value.entries.joinToString(prefix = "{", postfix = "}") {
            toExpressionSource(it.key) + ":" + toExpressionSource(it.value)
        }
        else -> throw IllegalArgumentException("Unsupported Automate expression value.")
    }

    fun stringify(value: Any?): String = when (value) {
        null -> "null"
        is Boolean -> if (value) "1" else "0"
        is List<*> -> value.joinToString(prefix = "[", postfix = "]") { stringify(it) }
        is Map<*, *> -> value.entries.joinToString(prefix = "{", postfix = "}") { "${stringify(it.key)}:${stringify(it.value)}" }
        else -> value.toString()
    }

    private data class Token(val value: String, val kind: Kind)
    private enum class Kind { NUMBER, STRING, IDENT, OP, END }

    private class Parser(private val source: String, private val variables: Map<String, String>) {
        private val tokens = tokenize(source)
        private var position = 0
        private var depth = 0

        fun parse(): Any? {
            val result = conditional()
            require(peek().kind == Kind.END) { "Unexpected token '${peek().value}'." }
            return result
        }

        private fun conditional(): Any? = nested {
            val condition = logicalOr()
            if (accept("?")) {
                val yes = conditional()
                expect(":")
                val no = conditional()
                if (truthy(condition)) yes else no
            } else condition
        }

        private fun logicalOr(): Any? {
            var value = logicalAnd()
            while (accept("||")) {
                val right = logicalAnd()
                if (!truthy(value)) value = right
            }
            return value
        }

        private fun logicalAnd(): Any? {
            var value = equality()
            while (accept("&&")) {
                val right = equality()
                if (truthy(value)) value = right
            }
            return value
        }

        private fun equality(): Any? {
            var value = comparison()
            while (peek().value in setOf("=", "==", "!=")) {
                val op = take().value
                val right = comparison()
                val equal = comparable(value, right)
                value = if (op == "!=") number(!equal) else number(equal)
            }
            return value
        }

        private fun comparison(): Any? {
            var value = bitwise()
            while (peek().value in setOf("<", ">", "<=", ">=")) {
                val op = take().value
                val right = bitwise()
                val cmp = compare(value, right)
                value = number(when (op) {
                    "<" -> cmp < 0
                    ">" -> cmp > 0
                    "<=" -> cmp <= 0
                    else -> cmp >= 0
                })
            }
            return value
        }

        private fun bitwise(): Any? {
            var value = shift()
            while (peek().value in setOf("&", "|", "^")) {
                val op = take().value
                val right = shift()
                val a = asLong(value).toInt()
                val b = asLong(right).toInt()
                value = when (op) { "&" -> a and b; "|" -> a or b; else -> a xor b }
            }
            return value
        }

        private fun shift(): Any? {
            var value = additive()
            while (peek().value in setOf("<<", ">>", ">>>")) {
                val op = take().value
                val right = asLong(additive()).toInt() and 31
                val a = asLong(value).toInt()
                value = when (op) { "<<" -> a shl right; ">>" -> a shr right; else -> a ushr right }
            }
            return value
        }

        private fun additive(): Any? {
            var value = multiplicative()
            while (peek().value in setOf("+", "-", "++")) {
                val op = take().value
                val right = multiplicative()
                value = when (op) {
                    "++" -> stringify(value) + stringify(right)
                    "+" -> asDouble(value) + asDouble(right)
                    else -> asDouble(value) - asDouble(right)
                }
            }
            return value
        }

        private fun multiplicative(): Any? {
            var value = unary()
            while (peek().value in setOf("*", "/", "//", "%")) {
                val op = take().value
                val right = asDouble(unary())
                val left = asDouble(value)
                value = when (op) {
                    "*" -> left * right
                    "/" -> left / right
                    "//" -> kotlin.math.floor(left / right)
                    else -> left % right
                }
            }
            return value
        }

        private fun unary(): Any? {
            if (accept("!")) return number(!truthy(unary()))
            if (accept("~")) return asLong(unary()).toInt().inv()
            if (accept("-")) return -asDouble(unary())
            if (accept("+")) return asDouble(unary())
            if (accept("++")) return stringify(unary())
            if (accept("#")) {
                val value = unary()
                return when (value) { is String -> value.length; is List<*> -> value.size; is Map<*, *> -> value.size; else -> 0 }
            }
            return postfix(primary())
        }

        private fun postfix(initial: Any?): Any? {
            var value = initial
            while (accept("[")) {
                val key = conditional()
                expect("]")
                value = when (val target = value) {
                    is List<*> -> target.getOrNull(asLong(key).toInt().let { if (it < 0) target.size + it else it })
                    is Map<*, *> -> target[key]
                    is String -> target.getOrNull(asLong(key).toInt())?.code
                    else -> null
                }
            }
            return value
        }

        private fun primary(): Any? {
            val token = take()
            return when {
                token.kind == Kind.NUMBER -> token.value.toDoubleOrNull()
                    ?: throw IllegalArgumentException("Invalid number '${token.value}'.")
                token.kind == Kind.STRING -> token.value
                token.value == "null" -> null
                token.value == "true" -> 1
                token.value == "false" -> 0
                token.value == "(" -> conditional().also { expect(")") }
                token.value == "[" -> {
                    val result = mutableListOf<Any?>()
                    if (!accept("]")) {
                        do { result += conditional() } while (accept(","))
                        expect("]")
                    }
                    result
                }
                token.value == "{" -> {
                    val result = linkedMapOf<Any?, Any?>()
                    if (!accept("}")) {
                        do {
                            val key = conditional()
                            expect(":")
                            result[key] = conditional()
                        } while (accept(","))
                        expect("}")
                    }
                    result
                }
                token.kind == Kind.IDENT -> {
                    val raw = variables[token.value]
                    when {
                        raw == null -> throw IllegalArgumentException("Unknown variable '${token.value}'.")
                        raw.startsWith("[") || raw.startsWith("{") -> Parser(raw, variables).parse()
                        raw.equals("true", true) -> 1
                        raw.equals("false", true) -> 0
                        raw.toDoubleOrNull() != null -> raw.toDouble()
                        else -> raw
                    }
                }
                else -> throw IllegalArgumentException("Unexpected expression token '${token.value}'.")
            }
        }

        private inline fun <T> nested(block: () -> T): T {
            require(++depth <= MAX_DEPTH) { "Expression nesting exceeds $MAX_DEPTH." }
            return try { block() } finally { depth-- }
        }

        private fun peek() = tokens[position]
        private fun take() = tokens[position++]
        private fun accept(value: String): Boolean = if (peek().value == value) { position++; true } else false
        private fun expect(value: String) { require(accept(value)) { "Expected '$value', found '${peek().value}'." } }

        private fun compare(a: Any?, b: Any?): Int = if (a is String && b is String) a.compareTo(b)
            else asDouble(a).compareTo(asDouble(b))
        private fun comparable(a: Any?, b: Any?): Boolean = if (a is Number && b is Number)
            a.toDouble() == b.toDouble() else a == b
        private fun asDouble(value: Any?): Double = when (value) {
            null -> 0.0
            is Number -> value.toDouble()
            is Boolean -> if (value) 1.0 else 0.0
            is String -> value.toDoubleOrNull() ?: value.toLongOrNull(16)?.toDouble()
                ?: throw IllegalArgumentException("Cannot convert '$value' to a number.")
            else -> throw IllegalArgumentException("Value is not numeric.")
        }
        private fun asLong(value: Any?): Long = asDouble(value).toLong()
        private fun number(value: Boolean): Int = if (value) 1 else 0
    }

    private fun tokenize(source: String): List<Token> {
        val result = mutableListOf<Token>()
        var i = 0
        val operators = listOf(">>>", "//", "++", "&&", "||", "!=", ">=", "<=", "<<", ">>", "==")
        while (i < source.length) {
            val c = source[i]
            if (c.isWhitespace()) { i++; continue }
            if (c == '"' || c == '\'') {
                val quote = c
                i++
                val value = StringBuilder()
                var closed = false
                while (i < source.length) {
                    val ch = source[i++]
                    if (ch == quote) { closed = true; break }
                    if (ch == '\\') {
                        require(i < source.length) { "Incomplete string escape." }
                        value.append(when (val escaped = source[i++]) {
                            'n' -> '\n'; 'r' -> '\r'; 't' -> '\t'; '\\' -> '\\'; '"' -> '"'; '\'' -> '\''; else -> escaped
                        })
                    } else value.append(ch)
                }
                require(closed) { "Unterminated string literal." }
                result += Token(value.toString(), Kind.STRING)
            } else if (c.isDigit() || (c == '.' && i + 1 < source.length && source[i + 1].isDigit())) {
                val start = i++
                while (i < source.length && (source[i].isDigit() || source[i] == '.')) i++
                result += Token(source.substring(start, i), Kind.NUMBER)
            } else if (c.isLetter() || c == '_' || c == '$') {
                val start = i++
                while (i < source.length && (source[i].isLetterOrDigit() || source[i] == '_' || source[i] == '.' || source[i] == '$')) i++
                result += Token(source.substring(start, i), Kind.IDENT)
            } else {
                val op = operators.firstOrNull { source.startsWith(it, i) }
                if (op != null) { result += Token(op, Kind.OP); i += op.length }
                else if (c in "+-*/%&|^~!<>=()[]{}:,?#") { result += Token(c.toString(), Kind.OP); i++ }
                else throw IllegalArgumentException("Unsupported expression character '$c'.")
            }
            require(result.size <= MAX_TOKENS) { "Expression token count exceeds $MAX_TOKENS." }
        }
        result += Token("", Kind.END)
        return result
    }
}
