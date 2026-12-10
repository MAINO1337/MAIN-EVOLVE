package com.maino.evolve.automation

/**
 * Capability is deliberately split between recognition of the outer envelope
 * and availability of verified block serializers.
 */
enum class AutomateFloCompatibilityLevel {
    VERIFIED_ENVELOPE_ONLY,
    SAMPLE_CONFIRMED_ENVELOPE_ONLY,
    VERIFIED_PARTIAL_BLOCK_SCHEMAS,
    UNKNOWN_VERSION
}

data class AutomateFloVersionProfile(
    val version: Int,
    val compatibilityLevel: AutomateFloCompatibilityLevel,
    val envelopeDescription: String,
    val blockSchemasAvailable: Boolean = false
) {
    val canDecodeGraph: Boolean get() = blockSchemasAvailable
}

object AutomateFloVersionRegistry {
    private val profiles = mapOf(
        114 to AutomateFloVersionProfile(
            version = 114,
            compatibilityLevel = AutomateFloCompatibilityLevel.VERIFIED_PARTIAL_BLOCK_SCHEMAS,
            envelopeDescription = "Version-114 envelope and selected block serializers are implemented. Unknown block types are rejected; original bytes remain preserved.",
            blockSchemasAvailable = true
        ),
        115 to AutomateFloVersionProfile(
            version = 115,
            compatibilityLevel = AutomateFloCompatibilityLevel.SAMPLE_CONFIRMED_ENVELOPE_ONLY,
            envelopeDescription = "Envelope confirmed against the supplied version-115 sample; block schemas are not enabled."
        )
    )

    fun profile(version: Int): AutomateFloVersionProfile =
        profiles[version] ?: AutomateFloVersionProfile(
            version = version,
            compatibilityLevel = AutomateFloCompatibilityLevel.UNKNOWN_VERSION,
            envelopeDescription = "Unrecognised format version. Original bytes may be preserved, but decoding is disabled."
        )

    fun supportedEnvelopeVersions(): Set<Int> = profiles.keys
}
