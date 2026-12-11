package com.maino.evolve.automation

import java.security.MessageDigest
import java.util.Base64

/**
 * Restores an imported Automate file only when its preserved bytes still match
 * the metadata captured at import. This is byte-for-byte export, not graph encoding.
 */
object AutomateFloArchive {
    private const val SOURCE_FORMAT = "LLAMALAB_FLO_OPAQUE"
    private const val MAX_FILE_BYTES = 5 * 1024 * 1024
    private const val MAX_BASE64_CHARS = ((MAX_FILE_BYTES + 2) / 3) * 4

    fun restoreOriginalBytes(flow: AutomationFlow): ByteArray {
        require(flow.sourceFormat == SOURCE_FORMAT || flow.sourceFormat == "LLAMALAB_FLO_DECODED_V114") {
            "This flow is not an imported Automate .flo file."
        }
        val archiveNodes = flow.nodes.filter { !it.config["rawBase64"].isNullOrBlank() }
        val node = archiveNodes.singleOrNull()
            ?: throw IllegalArgumentException("Original .flo export requires exactly one preserved binary archive.")
        if (flow.sourceFormat == SOURCE_FORMAT) {
            require(flow.nodes.size == 1 && node.type == AutomationBlockType.OPAQUE_IMPORTED) {
                "Opaque Automate imports must remain an untouched single archive record."
            }
        } else {
            require(node.type == AutomationBlockType.TRIGGER && flow.nodes.firstOrNull()?.id == node.id) {
                "Decoded Automate archive metadata must remain attached to the FlowBeginning node."
            }
        }
        val encoded = node.config["rawBase64"]
            ?: throw IllegalArgumentException("Original .flo bytes are missing from this saved flow.")
        require(encoded.isNotBlank() && encoded.length <= MAX_BASE64_CHARS) {
            "Preserved .flo data is empty or exceeds the export limit."
        }

        val bytes = try {
            Base64.getDecoder().decode(encoded)
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("Preserved .flo data is not valid Base64.")
        }
        require(bytes.size <= MAX_FILE_BYTES) { "Preserved .flo file exceeds the 5 MB limit." }

        val inspection = AutomateFloInspector.inspect(bytes)
        val expectedDigest = node.config["sha256"]
            ?: throw IllegalArgumentException("Import fingerprint is missing; refusing an unverified export.")
        val actualDigest = inspection.sha256
        require(expectedDigest.matches(Regex("[0-9a-fA-F]{64}")) &&
            MessageDigest.isEqual(
                expectedDigest.lowercase().toByteArray(Charsets.US_ASCII),
                actualDigest.toByteArray(Charsets.US_ASCII)
            )
        ) { "Preserved .flo bytes do not match the original SHA-256 fingerprint." }

        require(node.config["byteSize"]?.toIntOrNull() == inspection.byteSize) {
            "Preserved .flo byte count does not match the import record."
        }
        require(node.config["automateVersion"]?.toIntOrNull() == inspection.header.version &&
            flow.sourceVersion == inspection.header.version.toString()
        ) { "Preserved .flo version does not match the import record." }
        require(node.config["blockCount"]?.toIntOrNull() == inspection.header.topLevelObjectCount) {
            "Preserved .flo object count does not match the import record."
        }
        require(node.config["nextStatementId"]?.toLongOrNull() == inspection.header.nextStatementId) {
            "Preserved .flo statement metadata does not match the import record."
        }
        return bytes
    }

    fun suggestedFilename(flow: AutomationFlow): String {
        val safeName = flow.name
            .replace(Regex("[^A-Za-z0-9_-]+"), "_")
            .trim('_')
            .ifBlank { "automate_flow" }
            .take(60)
        val version = flow.sourceVersion.toIntOrNull() ?: 0
        return "${safeName}_v${version}.flo"
    }
}
