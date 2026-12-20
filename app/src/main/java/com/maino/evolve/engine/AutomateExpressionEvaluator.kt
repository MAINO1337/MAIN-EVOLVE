package com.maino.evolve.engine

import java.math.BigDecimal
import java.math.BigInteger
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Independent evaluator for the documented Automate expression subset.
 *
 * This is intentionally not JavaScript/eval. It uses a bounded parser and a
 * closed operator/function set so imported expressions cannot execute code.
 * Unsupported syntax throws and is surfaced as a blocked workflow result.
 */
data class AutomateTypedValue(val value: Any?, val conversionType: String)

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
        is AutomateTypedValue -> truthy(value.value)
        is Number -> value.toDouble() != 0.0 && !value.toDouble().isNaN()
        is String -> value.isNotEmpty()
        is List<*> -> value.isNotEmpty()
        is Map<*, *> -> value.isNotEmpty()
        else -> true
    }

    fun toExpressionSource(value: Any?): String = when (value) {
        null -> "null"
        is String -> "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r") + "\""
        is BigInteger -> value.toString() + "n"
        is Number -> value.toString()
        is Boolean -> if (value) "1" else "0"
        is AutomateTypedValue -> toExpressionSource(value.value) + " as " + value.conversionType
        is List<*> -> value.joinToString(separator = ",", prefix = "[", postfix = "]") { toExpressionSource(it) }
        is Map<*, *> -> value.entries.joinToString(separator = ",", prefix = "{", postfix = "}") {
            val typed = it.value as? AutomateTypedValue
            if (typed == null) toExpressionSource(it.key) + ":" + toExpressionSource(it.value)
            else toExpressionSource(it.key) + " as " + typed.conversionType + ":" + toExpressionSource(typed.value)
        }
        else -> throw IllegalArgumentException("Unsupported Automate expression value.")
    }

    fun stringify(value: Any?): String = when (value) {
        null -> "null"
        is Boolean -> if (value) "1" else "0"
        is AutomateTypedValue -> stringify(value.value)
        is Double -> if (value.isFinite()) BigDecimal(value.toString()).stripTrailingZeros().toPlainString() else value.toString()
        is Float -> if (value.isFinite()) BigDecimal(value.toString()).stripTrailingZeros().toPlainString() else value.toString()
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
        private var suppressEvaluation = false
        private val nowTimestamp = System.currentTimeMillis() / 1000.0

        fun parse(): Any? {
            val result = conditional()
            require(peek().kind == Kind.END) { "Unexpected token '${peek().value}'." }
            return result
        }

        private fun conditional(): Any? = nested {
            val condition = logicalOr()
            if (accept("?")) {
                val takeYes = truthy(condition)
                val yes = if (takeYes && !suppressEvaluation) conditional()
                    else withoutEvaluation { conditional() }
                expect(":")
                val no = if (!takeYes && !suppressEvaluation) conditional()
                    else withoutEvaluation { conditional() }
                if (suppressEvaluation) null else if (takeYes) yes else no
            } else condition
        }

        private fun logicalOr(): Any? {
            var value = logicalAnd()
            while (accept("||")) {
                if (suppressEvaluation || truthy(value)) {
                    withoutEvaluation { logicalAnd() }
                } else {
                    value = logicalAnd()
                }
            }
            return if (suppressEvaluation) null else value
        }

        private fun logicalAnd(): Any? {
            var value = equality()
            while (accept("&&")) {
                if (suppressEvaluation || !truthy(value)) {
                    withoutEvaluation { equality() }
                } else {
                    value = equality()
                }
            }
            return if (suppressEvaluation) null else value
        }

        private fun equality(): Any? {
            var value = comparison()
            while (peek().value in setOf("=", "==", "!=")) {
                val op = take().value
                val right = comparison()
                if (suppressEvaluation) { value = null; continue }
                val equal = comparable(value, right)
                value = number(equal != null && if (op == "!=") !equal else equal)
            }
            return value
        }

        private fun comparison(): Any? {
            var value = bitwise()
            while (peek().value in setOf("<", ">", "<=", ">=")) {
                val op = take().value
                val right = bitwise()
                if (suppressEvaluation) { value = null; continue }
                val cmp = compare(value, right)
                value = number(cmp != null && when (op) {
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
                if (suppressEvaluation) { value = null; continue }
                value = if (value is BigInteger || right is BigInteger) {
                    require(value is BigInteger && right is BigInteger) {
                        "Cannot mix bigint and number operands in a bitwise expression."
                    }
                    when (op) {
                        "&" -> value.and(right)
                        "|" -> value.or(right)
                        else -> value.xor(right)
                    }
                } else {
                    val a = asLong(value).toInt()
                    val b = asLong(right).toInt()
                    when (op) { "&" -> a and b; "|" -> a or b; else -> a xor b }
                }
            }
            return value
        }

        private fun shift(): Any? {
            var value = additive()
            while (peek().value in setOf("<<", ">>", ">>>")) {
                val op = take().value
                val rightValue = additive()
                if (suppressEvaluation) { value = null; continue }
                val right = asLong(rightValue).toInt() and 31
                value = if (value is BigInteger || rightValue is BigInteger) {
                    require(value is BigInteger && rightValue is BigInteger) {
                        "Cannot mix bigint and number operands in a shift expression."
                    }
                    require(op != ">>>") { "Zero-fill right shift is not supported for bigint." }
                    if (op == "<<") value.shiftLeft(right) else value.shiftRight(right)
                } else {
                    val a = asLong(value).toInt()
                    when (op) { "<<" -> a shl right; ">>" -> a shr right; else -> a ushr right }
                }
            }
            return value
        }

        private fun additive(): Any? {
            var value = multiplicative()
            while (peek().value in setOf("+", "-", "++")) {
                val op = take().value
                val right = multiplicative()
                if (suppressEvaluation) { value = null; continue }
                value = when (op) {
                    "++" -> stringify(value) + stringify(right)
                    "+" -> {
                        require((value is BigInteger) == (right is BigInteger)) {
                            "Cannot mix bigint and number operands in arithmetic."
                        }
                        if (value is BigInteger) value.add(right as BigInteger) else asDouble(value) + asDouble(right)
                    }
                    else -> {
                        require((value is BigInteger) == (right is BigInteger)) {
                            "Cannot mix bigint and number operands in arithmetic."
                        }
                        if (value is BigInteger) value.subtract(right as BigInteger) else asDouble(value) - asDouble(right)
                    }
                }
            }
            return value
        }

        private fun multiplicative(): Any? {
            var value = unary()
            while (peek().value in setOf("*", "/", "//", "%")) {
                val op = take().value
                val rightValue = unary()
                if (suppressEvaluation) {
                    value = null
                    continue
                }
                val right = asDouble(rightValue)
                val left = asDouble(value)
                require((value is BigInteger) == (rightValue is BigInteger)) {
                    "Cannot mix bigint and number operands in arithmetic."
                }
                value = if (value is BigInteger) {
                    val bigRight = rightValue as BigInteger
                    when (op) {
                        "*" -> value.multiply(bigRight)
                        "/" -> value.divide(bigRight)
                        "//" -> value.divide(bigRight)
                        else -> value.remainder(bigRight)
                    }
                } else when (op) {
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
            if (accept("~")) {
                val value = unary()
                return if (value is BigInteger) value.not() else asLong(value).toInt().inv()
            }
            if (accept("-")) {
                val value = unary()
                return if (value is BigInteger) value.negate() else -asDouble(value)
            }
            if (accept("+")) return asDouble(unary())
            if (accept("++")) return stringify(unary())
            if (accept("#")) {
                val value = unary()
                return when (value) {
                    is String -> value.codePointCount(0, value.length)
                    is List<*> -> value.size
                    is Map<*, *> -> value.size
                    else -> 0
                }
            }
            return postfix(primary())
        }

        private fun postfix(initial: Any?): Any? {
            var value = initial
            while (accept("[")) {
                val key = conditional()
                expect("]")
                if (suppressEvaluation) { value = null; continue }
                value = when (val target = value) {
                    is List<*> -> target.getOrNull(asLong(key).toInt().let { if (it < 0) target.size + it else it })
                    is Map<*, *> -> target[stringify(key)]
                    is String -> {
                        val index = asLong(key).toInt()
                        val length = target.codePointCount(0, target.length)
                        if (index < 0 || index >= length) null
                        else target.codePointAt(target.offsetByCodePoints(0, index))
                    }
                    else -> null
                }
            }
            return value
        }

        private fun primary(): Any? {
            val token = take()
            return when {
                token.kind == Kind.NUMBER -> parseNumber(token.value)
                token.kind == Kind.STRING -> interpolate(token.value, variables)
                token.value == "null" -> null
                token.value == "(" -> conditional().also { expect(")") }
                token.value == "[" -> {
                    val result = mutableListOf<Any?>()
                    if (!accept("]")) {
                        while (true) {
                            require(peek().value != "]") { "Missing value in array literal." }
                            result += conditional()
                            if (accept("]")) break
                            expect(",")
                        }
                    }
                    result
                }
                token.value == "{" -> {
                    val result = linkedMapOf<Any?, Any?>()
                    if (!accept("}")) {
                        do {
                            val key = conditional()
                            val conversionType = if (peek().value == "as") {
                                take()
                                val type = take()
                                require(type.kind == Kind.IDENT) { "Dictionary conversion type must be an identifier." }
                                type.value
                            } else null
                            expect(":")
                            val value = conditional()
                            result[stringify(key)] = if (conversionType == null) value else AutomateTypedValue(value, conversionType)
                        } while (accept(","))
                        expect("}")
                    }
                    result
                }
                token.kind == Kind.IDENT -> {
                    if (accept("(")) {
                        val arguments = mutableListOf<Any?>()
                        if (!accept(")")) {
                            while (true) {
                                require(peek().value != ")") { "Missing argument in function '${token.value}'." }
                                arguments += conditional()
                                if (accept(")")) break
                                expect(",")
                            }
                        }
                        callFunction(token.value, arguments)
                    } else if (token.value.equals("Now", ignoreCase = true)) nowTimestamp
                    else if (token.value.equals("Infinity", ignoreCase = true)) Double.POSITIVE_INFINITY
                    else if (token.value.equals("NaN", ignoreCase = true)) Double.NaN
                    else if (token.value.equals("Pi", ignoreCase = true)) Math.PI
                    else {
                    // Automate variable identifiers are case-insensitive. Preserve the
                    // original stored key/value, but resolve by case-insensitive name.
                    val raw = variables.entries.firstOrNull { it.key.equals(token.value, ignoreCase = true) }?.value
                        ?: if (suppressEvaluation) null
                        else throw IllegalArgumentException("Unknown variable '${token.value}'.")
                    when {
                        raw == null -> null
                        raw.startsWith("[") || raw.startsWith("{") -> Parser(raw, variables).parse()
                        raw.toDoubleOrNull() != null -> raw.toDouble()
                        else -> raw
                    }
                    }
                }
                else -> throw IllegalArgumentException(
                    "Unexpected expression token '${token.value}' at token ${position - 1}; previous token '${tokens.getOrNull(position - 2)?.value}'."
                )
            }
        }

        private inline fun <T> nested(block: () -> T): T {
            require(++depth <= MAX_DEPTH) { "Expression nesting exceeds $MAX_DEPTH." }
            return try { block() } finally { depth-- }
        }

        private fun <T> withoutEvaluation(block: () -> T): T {
            val previous = suppressEvaluation
            suppressEvaluation = true
            return try { block() } finally { suppressEvaluation = previous }
        }

        private fun peek() = tokens[position]
        private fun take() = tokens[position++]
        private fun accept(value: String): Boolean =
            if (peek().kind == Kind.OP && peek().value == value) { position++; true } else false
        private fun expect(value: String) { require(accept(value)) { "Expected '$value', found '${peek().value}'." } }

        private fun callFunction(name: String, args: List<Any?>): Any? {
            if (suppressEvaluation) return null
            fun arg(index: Int): Any? = args.getOrNull(index)
            fun text(index: Int): String = stringify(arg(index))
            fun number(index: Int): Double = asDouble(arg(index))
            fun list(index: Int): List<*> = arg(index) as? List<*>
                ?: throw IllegalArgumentException("$name expects an array argument.")
            return when (name) {
                "abs" -> kotlin.math.abs(number(0))
                "acos" -> kotlin.math.acos(number(0))
                "asin" -> kotlin.math.asin(number(0))
                "atan" -> kotlin.math.atan(number(0))
                "atan2" -> kotlin.math.atan2(number(0), number(1))
                "ceil" -> kotlin.math.ceil(number(0))
                "cos" -> kotlin.math.cos(number(0))
                "exp" -> kotlin.math.exp(number(0))
                "floor" -> kotlin.math.floor(number(0))
                "log" -> kotlin.math.ln(number(0))
                "max" -> if (args.size == 1 && arg(0) is List<*>) list(0).maxOfOrNull { asDouble(it) } else maxOf(number(0), number(1))
                "min" -> if (args.size == 1 && arg(0) is List<*>) list(0).minOfOrNull { asDouble(it) } else minOf(number(0), number(1))
                "pow" -> Math.pow(number(0), number(1))
                "round" -> kotlin.math.round(number(0))
                "sin" -> kotlin.math.sin(number(0))
                "sqrt" -> kotlin.math.sqrt(number(0))
                "tan" -> kotlin.math.tan(number(0))
                "trunc" -> kotlin.math.truncate(number(0))
                "time" -> System.currentTimeMillis() / 1000.0
                "dateFormat" -> {
                    val timestamp = args.getOrNull(0)?.let { asDouble(it) } ?: System.currentTimeMillis() / 1000.0
                    val requested = args.getOrNull(1)?.let { stringify(it) } ?: "datetime"
                    val pattern = when (requested) {
                        "iso8601" -> "yyyy-MM-dd'T'HH:mm:ssXXX"
                        "date" -> "yyyy-MM-dd"
                        "time" -> "HH:mm:ss"
                        "datetime" -> "yyyy-MM-dd HH:mm:ss"
                        else -> requested
                    }
                    val zone = args.getOrNull(2)?.let { ZoneId.of(stringify(it)) } ?: ZoneId.systemDefault()
                    DateTimeFormatter.ofPattern(pattern, Locale.getDefault())
                        .withZone(zone).format(Instant.ofEpochMilli((timestamp * 1000.0).toLong()))
                }
                "celsius" -> (number(0) - 32.0) * 5.0 / 9.0
                "fahrenheit" -> number(0) * 9.0 / 5.0 + 32.0
                "char" -> String(Character.toChars(number(0).toInt()))
                "concat" -> args.flatMap { it as? List<*> ?: listOf(it) }
                "contains" -> {
                    val container = arg(0)
                    val needle = arg(1)
                    when (container) {
                        is String -> container.contains(stringify(needle))
                        is List<*> -> container.contains(needle)
                        is Map<*, *> -> container.containsValue(needle) || (args.getOrNull(2) == "k" && container.containsKey(needle))
                        else -> false
                    }.let { if (it) 1 else 0 }
                }
                "distinct" -> list(0).distinct()
                "indexOf" -> list(0).indexOf(arg(1))
                "join" -> list(0).joinToString(text(1).ifBlank { "" }) { stringify(it) }
                "keys" -> (arg(0) as? Map<*, *>)?.keys?.toList() ?: emptyList<Any?>()
                "values" -> (arg(0) as? Map<*, *>)?.values?.toList() ?: emptyList<Any?>()
                "lowerCase" -> text(0).lowercase()
                "upperCase" -> text(0).uppercase()
                "trim" -> text(0).trim()
                "reverse" -> when (val value = arg(0)) {
                    is String -> value.reversed()
                    is List<*> -> value.reversed()
                    else -> throw IllegalArgumentException("reverse expects text or array.")
                }
                "shuffle" -> list(0).shuffled()
                "sort" -> list(0).sortedBy { stringify(it) }
                "split" -> text(0).split(Regex(args.getOrNull(1)?.let { stringify(it) } ?: ""))
                "substr" -> text(0).substring(
                    number(1).toInt().coerceIn(0, text(0).length),
                    args.getOrNull(2)?.let { (number(1).toInt() + asDouble(it).toInt()).coerceIn(0, text(0).length) } ?: text(0).length
                )
                "sum" -> when (val value = arg(0)) {
                    is List<*> -> value.sumOf { asDouble(it) }
                    is Map<*, *> -> value.values.sumOf { asDouble(it) }
                    else -> 0.0
                }
                "coalesce" -> args.firstOrNull { it != null }
                "type" -> when (arg(0)) {
                    null -> "null"
                    is BigInteger -> "bigint"
                    is Number -> "number"
                    is String -> "text"
                    is List<*> -> "array"
                    is Map<*, *> -> "dictionary"
                    else -> "unknown"
                }
                else -> throw IllegalArgumentException("Automate function '$name' is not implemented.")
            }
        }

        private fun interpolate(value: String, variables: Map<String, String>): String {
            if (suppressEvaluation) return value
            val pattern = Regex("\\{([^{}]+)}")
            return pattern.replace(value) { match ->
                val expression = match.groupValues[1].substringBefore(';').trim()
                stringify(AutomateExpressionEvaluator.evaluate(expression, variables))
            }.replace('\uE000', '{')
        }

        private fun parseNumber(raw: String): Number {
            if (raw.endsWith("n")) {
                val value = raw.dropLast(1)
                return when {
                    value.startsWith("0x", true) -> BigInteger(value.drop(2), 16)
                    value.startsWith("0b", true) -> BigInteger(value.drop(2), 2)
                    else -> BigInteger(value)
                }
            }
            if (raw.startsWith("0x", true)) return BigInteger(raw.drop(2), 16).toDouble()
            if (raw.startsWith("0b", true)) return BigInteger(raw.drop(2), 2).toDouble()
            return raw.toDoubleOrNull() ?: throw IllegalArgumentException("Invalid number '$raw'.")
        }

        private fun compare(a: Any?, b: Any?): Int? = when {
            a == null && b == null -> 0
            a == null -> -1
            b == null -> 1
            a is String && b is String -> a.compareTo(b)
            a is Number && b is Number -> {
                val left = a.toDouble()
                val right = b.toDouble()
                when {
                    left.isNaN() || right.isNaN() -> null
                    !left.isFinite() || !right.isFinite() -> left.compareTo(right)
                    else -> BigDecimal(a.toString()).compareTo(BigDecimal(b.toString()))
                }
            }
            else -> null
        }

        private fun comparable(a: Any?, b: Any?): Boolean? = when {
            a == null || b == null -> a == null && b == null
            a is Number && b is Number -> compare(a, b) == 0
            a is String && b is String -> a == b
            else -> null
        }
        private fun asDouble(value: Any?): Double = when (value) {
            null -> 0.0
            is Number -> value.toDouble()
            is Boolean -> if (value) 1.0 else 0.0
            is String -> value.toDoubleOrNull() ?: (
                if (value.startsWith("0x", true)) value.drop(2).toLongOrNull(16)?.toDouble()
                else if (value.startsWith("0b", true)) value.drop(2).toLongOrNull(2)?.toDouble()
                else null
            ) ?: throw IllegalArgumentException("Cannot convert '$value' to a number.")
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
                            'b' -> '\b'
                            'f' -> '\u000C'
                            'n' -> '\n'
                            'r' -> '\r'
                            't' -> '\t'
                            '\\' -> '\\'
                            '"' -> '"'
                            '\'' -> '\''
                            '{' -> '\uE000'
                            'u' -> {
                                require(i + 4 <= source.length) { "Incomplete Unicode escape." }
                                val code = source.substring(i, i + 4)
                                require(code.all { it.digitToIntOrNull(16) != null }) { "Invalid Unicode escape." }
                                i += 4
                                code.toInt(16).toChar()
                            }
                            else -> escaped
                        })
                    } else value.append(ch)
                }
                require(closed) { "Unterminated string literal." }
                result += Token(value.toString(), Kind.STRING)
            } else if (c.isDigit() || (c == '.' && i + 1 < source.length && source[i + 1].isDigit())) {
                val start = i
                if (source.startsWith("0x", i, true) || source.startsWith("0b", i, true)) {
                    i += 2
                    while (i < source.length && source[i].isLetterOrDigit()) i++
                } else {
                    i++
                    while (i < source.length && (source[i].isDigit() || source[i] == '.')) i++
                    if (i < source.length && source[i] in "eE") {
                        i++
                        if (i < source.length && source[i] in "+-") i++
                        while (i < source.length && source[i].isDigit()) i++
                    }
                }
                if (i < source.length && source[i] == 'n') i++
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
