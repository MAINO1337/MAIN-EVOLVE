package com.maino.evolve.automation

import java.security.MessageDigest

/**
 * Performs bounded, non-destructive inspection of a LlamaLab Automate .flo file.
 *
 * This deliberately does not claim to decode the statement graph. Unknown block
 * payloads must not be guessed or skipped because doing so can corrupt connections.
 */
data class AutomateFloInspection(
    val header: AutomateFloHeader,
    val byteSize: Int,
    val sha256: String,
    val printableTextFragmentCount: Int,
    val graphDecoded: Boolean = false
) {
    val summary: String
        get() = "Automate .flo v${header.version} • ${header.topLevelObjectCount} top-level objects • ${byteSize} bytes • ${printableTextFragmentCount} readable text fragments"
}

object AutomateFloInspector {
    private const val MAX_FILE_BYTES = 5 * 1024 * 1024
    private const val MAX_SCAN_FRAGMENTS = 20_000
    private const val MIN_FRAGMENT_LENGTH = 4

    fun inspect(bytes: ByteArray): AutomateFloInspection {
        require(bytes.size <= MAX_FILE_BYTES) { "Automate .flo exceeds the 5 MB inspection limit." }
        val header = AutomateFloHeaderReader.read(bytes)
        return AutomateFloInspection(
            header = header,
            byteSize = bytes.size,
            sha256 = MessageDigest.getInstance("SHA-256")
                .digest(bytes)
                .joinToString("") { "%02x".format(it) },
            printableTextFragmentCount = countPrintableFragments(bytes)
        )
    }

    private fun countPrintableFragments(bytes: ByteArray): Int {
        var count = 0
        var runLength = 0
        for (byte in bytes) {
            val value = byte.toInt() and 0xFF
            val printable = value in 0x20..0x7E || value == 0x09
            if (printable) {
                runLength++
            } else {
                if (runLength >= MIN_FRAGMENT_LENGTH) {
                    count++
                    if (count >= MAX_SCAN_FRAGMENTS) return count
                }
                runLength = 0
            }
        }
        if (runLength >= MIN_FRAGMENT_LENGTH) count++
        return count.coerceAtMost(MAX_SCAN_FRAGMENTS)
    }
}
