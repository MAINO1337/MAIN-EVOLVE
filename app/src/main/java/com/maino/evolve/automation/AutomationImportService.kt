package com.maino.evolve.automation

import java.util.Base64
import com.nexflow.core.macrodroid.parser.MdrParser
import org.json.JSONObject

data class AutomateFloCompatibilityReport(
    val sourceVersion: Int,
    val decodedStatementCount: Int,
    val decodedBlockTypeIds: List<Int>,
    val unsupportedBlockTypeIds: List<Int>,
    val originalPayloadPreserved: Boolean,
    val fullyDecoded: Boolean,
    val nativeValidationPassed: Boolean
)

sealed class AutomationImportResult {
    data class NativeFlow(val flow: AutomationFlow) : AutomationImportResult()
    data class MacroDroidFlows(
        val imported: List<MacroDroidOpenSourceAdapter.ImportedMacro>,
        val rejected: List<String>
    ) : AutomationImportResult()
    data class AutomateFloDecoded(
        val header: AutomateFloHeader,
        val flow: AutomationFlow,
        val compatibility: AutomateFloCompatibilityReport? = null
    ) : AutomationImportResult()
    data class AutomateFloRecognized(
        val header: AutomateFloHeader,
        val originalBase64: String,
        val message: String = "Automate file recognized. Its binary block graph is preserved, but this build does not yet decode every Automate block.",
        val compatibility: AutomateFloCompatibilityReport? = null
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
                val header = AutomateFloHeaderReader.read(bytes)
                val decoded = runCatching { AutomateFloDecoder.decode(bytes, filename.removeSuffix(".flo")) }
                decoded.fold(
                    onSuccess = { flow ->
                        val validation = AutomationFlowValidator().validate(flow)
                        if (!validation.valid) AutomationImportResult.AutomateFloRecognized(
                            header = header,
                            originalBase64 = Base64.getEncoder().encodeToString(bytes),
                            message = "Decoded .flo graph did not pass EVOLVE validation: " + validation.issues.take(4).joinToString("; ") { it.message } + ". Original file preserved.",
                            compatibility = compatibilityReport(header, flow, nativeValidationPassed = false)
                        ) else AutomationImportResult.AutomateFloDecoded(
                            header, flow, compatibilityReport(header, flow, nativeValidationPassed = true)
                        )
                    },
                    onFailure = { error ->
                        AutomationImportResult.AutomateFloRecognized(
                            header = header,
                            originalBase64 = Base64.getEncoder().encodeToString(bytes),
                            message = "Automate .flo header is valid, but this block set is not yet decoded: " + (error.message ?: "unsupported binary structure") + ". Original file preserved.",
                            compatibility = AutomateFloCompatibilityReport(
                                sourceVersion = header.version,
                                decodedStatementCount = 0,
                                decodedBlockTypeIds = emptyList(),
                                unsupportedBlockTypeIds = unsupportedTypeIds(error.message.orEmpty()),
                                originalPayloadPreserved = true,
                                fullyDecoded = false,
                                nativeValidationPassed = false
                            )
                        )
                    }
                )
            } catch (error: Exception) {
                AutomationImportResult.Unsupported(error.message ?: "Invalid .flo file.")
            }
        }
        val text = runCatching { bytes.toString(Charsets.UTF_8) }.getOrNull()
            ?: return AutomationImportResult.Unsupported("File is not valid UTF-8.")
        if (filename.endsWith(".flow", ignoreCase = true) ||
            runCatching { JSONObject(text).has("schema_version") }.getOrDefault(false)
        ) {
            return NexFlowFlowImportAdapter.importDocument(text, bytes)
        }
        if (MacroDroidOpenSourceAdapter.looksLikeMacroDroid(text)) {
            return runCatching {
                MacroDroidOpenSourceAdapter.importDocument(text, bytes).let { AutomationImportResult.MacroDroidFlows(it.imported, it.rejected) }
            }.getOrElse {
                AutomationImportResult.Unsupported("MacroDroid import rejected: " + (it.message ?: "invalid export"))
            }
        }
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


    private fun compatibilityReport(
        header: AutomateFloHeader,
        flow: AutomationFlow,
        nativeValidationPassed: Boolean
    ): AutomateFloCompatibilityReport {
        val blockIds = flow.nodes.mapNotNull { it.config["sourceBlockTypeId"]?.toIntOrNull() }
            .distinct().sorted()
        return AutomateFloCompatibilityReport(
            sourceVersion = header.version,
            decodedStatementCount = flow.nodes.count { it.config["sourceBlockTypeId"] != null },
            decodedBlockTypeIds = blockIds,
            unsupportedBlockTypeIds = emptyList(),
            originalPayloadPreserved = !flow.sourcePayloadBase64.isNullOrBlank(),
            fullyDecoded = true,
            nativeValidationPassed = nativeValidationPassed
        )
    }

    private fun unsupportedTypeIds(message: String): List<Int> {
        val pattern = Regex("Unsupported Automate (?:statement )?(?:block/object|block|object) type ID (\\d+)")
        return pattern.findAll(message).mapNotNull { it.groupValues.getOrNull(1)?.toIntOrNull() }
            .distinct().sorted().toList()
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
