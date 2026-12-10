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
    val versionProfile: AutomateFloVersionProfile,
    val byteSize: Int,
    val sha256: String,
    val printableTextFragmentCount: Int,
    val printableTextPreview: List<String>,
    val graphDecoded: Boolean = false
) {
    val payloadByteCount: Int get() = (byteSize - header.payloadOffset).coerceAtLeast(0)

    val summary: String
        get() = "Automate .flo v${header.version} • ${header.topLevelObjectCount} top-level objects • ${byteSize} bytes • ${payloadByteCount} payload bytes • ${printableTextFragmentCount} readable text fragments"

    val graphCompatibilitySummary: String
        get() = if (graphDecoded) {
            "Graph decoded using an enabled version profile; original bytes remain available."
        } else when (versionProfile.compatibilityLevel) {
            AutomateFloCompatibilityLevel.VERIFIED_ENVELOPE_ONLY ->
                "Envelope recognised; block schemas are not verified. Graph not decoded; original bytes preserved."
            AutomateFloCompatibilityLevel.SAMPLE_CONFIRMED_ENVELOPE_ONLY ->
                "Envelope matched the supplied sample; block schemas are not verified. Graph not decoded; original bytes preserved."
            AutomateFloCompatibilityLevel.VERIFIED_PARTIAL_BLOCK_SCHEMAS ->
                "Verified partial block schemas available; unsupported objects remain opaque."
            AutomateFloCompatibilityLevel.UNKNOWN_VERSION ->
                "Unknown format version; graph decoding disabled. Original bytes preserved."
        }
}

object AutomateFloInspector {
    private const val MAX_FILE_BYTES = 5 * 1024 * 1024

    fun inspect(bytes: ByteArray): AutomateFloInspection {
        require(bytes.size <= MAX_FILE_BYTES) { "Automate .flo exceeds the 5 MB inspection limit." }
        val header = AutomateFloHeaderReader.read(bytes)
        require(header.version > 0) { "Invalid Automate .flo format version." }
        val fragments = AutomateFloStringExtractor.extract(bytes)
        return AutomateFloInspection(
            header = header,
            versionProfile = AutomateFloVersionRegistry.profile(header.version),
            byteSize = bytes.size,
            sha256 = MessageDigest.getInstance("SHA-256")
                .digest(bytes)
                .joinToString("") { "%02x".format(it) },
            printableTextFragmentCount = fragments.size,
            printableTextPreview = fragments
        )
    }
}
