package com.maino.evolve.automation

import java.util.Base64
import org.json.JSONObject

sealed class AutomationImportResult {
    data class NativeFlow(val flow: AutomationFlow) : AutomationImportResult()
    data class AutomateFloRecognized(
        val inspection: AutomateFloInspection,
        val originalBase64: String,
        val decodedFlow: AutomationFlow? = null,
        val sourceFilename: String,
        val detectionMethod: String,
        val filenameExtensionMismatch: Boolean,
        val message: String = if (decodedFlow == null) "Automate file recognised and preserved. Its graph was not decoded because verified block schemas are unavailable." else "Automate graph decoded using the currently enabled version profile; original bytes are also preserved."
    ) : AutomationImportResult() {
        val header: AutomateFloHeader get() = inspection.header
    }
    data class Unsupported(val message: String) : AutomationImportResult()
}

object AutomationImportService {
    fun import(filename: String, bytes: ByteArray): AutomationImportResult {
        if (bytes.size > 5 * 1024 * 1024) {
            return AutomationImportResult.Unsupported("Import is limited to 5 MB per file.")
        }
        val extensionClaimsFlo = filename.endsWith(".flo", ignoreCase = true)
        val signatureMatches = hasAutomateFloMagic(bytes)
        if (extensionClaimsFlo || signatureMatches) {
            return try {
                val inspection = AutomateFloInspector.inspect(bytes)
                val decoded = if (inspection.versionProfile.canDecodeGraph) {
                    runCatching {
                        AutomateFloGraphDecoder.decode(bytes, filename.substringBeforeLast('.', filename))
                    }.getOrNull()
                } else null
                val hasNonFloExtension = filename.substringAfterLast('.', missingDelimiterValue = "")
                    .isNotEmpty() && !extensionClaimsFlo
                AutomationImportResult.AutomateFloRecognized(
                    inspection = inspection.copy(graphDecoded = decoded != null),
                    originalBase64 = Base64.getEncoder().encodeToString(bytes),
                    decodedFlow = decoded,
                    sourceFilename = filename,
                    detectionMethod = when {
                        extensionClaimsFlo && signatureMatches -> "EXTENSION_AND_SIGNATURE"
                        signatureMatches -> "BINARY_SIGNATURE"
                        else -> "FILENAME_EXTENSION"
                    },
                    // A missing extension is not a misleading extension. Only flag an
                    // actual, non-empty suffix that conflicts with the Automate signature.
                    filenameExtensionMismatch = signatureMatches && hasNonFloExtension
                )
            } catch (error: Exception) {
                AutomationImportResult.Unsupported(error.message ?: "Invalid .flo file.")
            }
        }
        val text = runCatching { bytes.toString(Charsets.UTF_8) }.getOrNull()
            ?: return AutomationImportResult.Unsupported("File is not valid UTF-8.")
        return runCatching {
            val root = JSONObject(text)
            when (root.optString("format")) {
                "MAINO_MACRO_INTERCHANGE" -> AutomationImportResult.NativeFlow(
                    MacroDroidStyleAdapter.importMacroJson(text)
                )
                AutomationFlowCodec.FORMAT -> AutomationImportResult.NativeFlow(AutomationFlowCodec.decode(text))
                else -> if (root.has("trigger") && root.has("actions")) {
                    AutomationImportResult.NativeFlow(MacroDroidStyleAdapter.importMacroJson(text))
                } else AutomationImportResult.Unsupported("Unsupported automation JSON format.")
            }
        }.getOrElse {
            AutomationImportResult.Unsupported("This file is not a supported MAINO EVOLVE or MacroDroid-style JSON export.")
        }
    }

    private fun hasAutomateFloMagic(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 0x4C.toByte() &&
            bytes[1] == 0x41.toByte() &&
            bytes[2] == 0x46.toByte() &&
            bytes[3] == 0x6C.toByte()
}
