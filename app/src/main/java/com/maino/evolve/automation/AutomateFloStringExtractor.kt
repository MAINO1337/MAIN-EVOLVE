package com.maino.evolve.automation

/**
 * Extracts bounded printable ASCII runs for diagnostic preview only.
 *
 * These runs are not treated as decoded Automate fields: binary payloads can
 * contain coincidental printable bytes, and actual strings are length-prefixed.
 */
object AutomateFloStringExtractor {
    private const val MIN_FRAGMENT_LENGTH = 4
    private const val MAX_FRAGMENT_LENGTH = 160
    private const val MAX_RESULTS = 20
    private const val MAX_SCAN_BYTES = 5 * 1024 * 1024

    fun extract(bytes: ByteArray): List<String> {
        require(bytes.size <= MAX_SCAN_BYTES) { "Automate .flo exceeds the diagnostic scan limit." }
        val results = linkedSetOf<String>()
        val current = StringBuilder()

        fun flush() {
            if (current.length >= MIN_FRAGMENT_LENGTH && results.size < MAX_RESULTS) {
                results += current.toString()
            }
            current.setLength(0)
        }

        for (byte in bytes) {
            val value = byte.toInt() and 0xFF
            if (value in 0x20..0x7E) {
                if (current.length < MAX_FRAGMENT_LENGTH) current.append(value.toChar())
                else flush()
            } else {
                flush()
                if (results.size >= MAX_RESULTS) break
            }
        }
        flush()
        return results.toList()
    }
}
