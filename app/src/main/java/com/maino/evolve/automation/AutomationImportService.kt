package com.maino.evolve.automation

import java.util.Base64
import org.json.JSONObject

sealed class AutomationImportResult {
    data class NativeFlow(val flow: AutomationFlow) : AutomationImportResult()
    data class AutomateFloRecognized(
        val header: AutomateFloHeader,
        val originalBase64: String,
        val parsedBlocks: List<AutomateFloBlockSummary> = emptyList(),
        val complete: Boolean = false,
        val unsupportedTypeId: Long? = null,
        val unsupportedVersion: Int? = null,
        val failureOffset: Int? = null,
        val trailingBytes: Int = 0,
        val message: String = "Automate file recognized. Supported blocks are decoded; the original binary is retained."
    ) : AutomationImportResult()
    data class Unsupported(val message: String) : AutomationImportResult()
}

object AutomationImportService {
    fun import(filename: String, bytes: ByteArray): AutomationImportResult {
        if (bytes.size > 5 * 1024 * 1024) {
            return AutomationImportResult.Unsupported("Import is limited to 5 MB per file.")
        }
        if (filename.endsWith(".flo", ignoreCase = true)) {
            return try {
                val parsed = try {
                    AutomateFloBinaryReader.read(bytes)
                } catch (unsupportedVersion: AutomateFloUnsupportedVersionException) {
                    return AutomationImportResult.AutomateFloRecognized(
                        header = AutomateFloHeaderReader.read(bytes),
                        originalBase64 = Base64.getEncoder().encodeToString(bytes),
                        unsupportedVersion = unsupportedVersion.version,
                        failureOffset = unsupportedVersion.byteOffset,
                        message = "Automate .flo format version " + unsupportedVersion.version +
                            " is not verified by this decoder. Original binary retained unchanged."
                    )
                } catch (unsupported: AutomateFloUnsupportedTypeException) {
                    return AutomationImportResult.AutomateFloRecognized(
                        header = AutomateFloHeaderReader.read(bytes),
                        originalBase64 = Base64.getEncoder().encodeToString(bytes),
                        parsedBlocks = unsupported.decodedBlocks,
                        complete = false,
                        unsupportedTypeId = unsupported.typeId,
                        failureOffset = unsupported.byteOffset,
                        message = "Partially decoded. Unknown object type " + unsupported.typeId +
                            " at byte " + unsupported.byteOffset + "; original binary retained."
                    )
                }
                AutomationImportResult.AutomateFloRecognized(
                    header = parsed.header,
                    originalBase64 = Base64.getEncoder().encodeToString(bytes),
                    parsedBlocks = parsed.blocks,
                    complete = parsed.complete,
                    trailingBytes = parsed.trailingBytes,
                    message = if (parsed.complete) {
                        "Supported Automate blocks decoded. Original binary retained."
                    } else {
                        "Decoded supported blocks, but " + parsed.trailingBytes +
                            " trailing byte(s) remain. Original binary retained."
                    }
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
                "MAINO_MACRO_INTERCHANGE" -> validateImportedFlow(MacroDroidStyleAdapter.importMacroJson(text))
                AutomationFlowCodec.FORMAT -> validateImportedFlow(AutomationFlowCodec.decode(text))
                else -> if (root.has("trigger") && root.has("actions")) {
                    validateImportedFlow(MacroDroidStyleAdapter.importMacroJson(text))
                } else AutomationImportResult.Unsupported("Unsupported automation JSON format.")
            }
        }.getOrElse {
            AutomationImportResult.Unsupported("Import rejected: " + (it.message ?: "invalid automation data."))
        }
    }

    /**
     * Converts the verified portion of an Automate v114 import into the native
     * editable graph. Unsupported versions and files with no safely decoded
     * blocks remain eligible for opaque-source preservation by the caller.
     */
    fun translateRecognizedFlo(
        name: String,
        result: AutomationImportResult.AutomateFloRecognized
    ): AutomateFloNativeTranslator.TranslationReport? {
        if (result.header.version != 114 || result.parsedBlocks.isEmpty()) return null
        val report = AutomateFloNativeTranslator.translate(
            name = name,
            blocks = result.parsedBlocks,
            sourceVersion = result.header.version,
            originalBase64 = result.originalBase64
        )
        val diagnostics = JSONObject()
            .put("complete", result.complete)
            .put("topLevelObjectCount", result.header.topLevelObjectCount)
            .put("decodedBlockCount", result.parsedBlocks.size)
            .put("unsupportedTypeId", result.unsupportedTypeId)
            .put("unsupportedVersion", result.unsupportedVersion)
            .put("failureOffset", result.failureOffset)
            .put("trailingBytes", result.trailingBytes)
            .put("warnings", org.json.JSONArray().also { array -> report.warnings.forEach(array::put) })
        return report.copy(
            flow = report.flow.copy(
                sourceExtensions = report.flow.sourceExtensions +
                    ("floImportDiagnostics" to diagnostics.toString())
            )
        )
    }

    private fun validateImportedFlow(flow: AutomationFlow): AutomationImportResult {
        val validation = AutomationFlowValidator().validate(flow)
        if (!validation.valid) {
            val reasons = validation.issues.take(4).joinToString("; ") { it.message }
            return AutomationImportResult.Unsupported("Flow failed validation: $reasons")
        }
        return AutomationImportResult.NativeFlow(flow)
    }
}
