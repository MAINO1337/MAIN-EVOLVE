package com.maino.evolve.automation

import java.util.Base64
import org.json.JSONObject

sealed class AutomationImportResult {
    data class NativeFlow(val flow: AutomationFlow) : AutomationImportResult()
    data class AutomateFloRecognized(
        val header: AutomateFloHeader,
        val originalBase64: String,
        val message: String = "Automate file recognized. Its binary block graph is preserved, but this build does not yet decode every Automate block."
    ) : AutomationImportResult()
    data class AutomateJsonFlow(val imported: AutomateJsonImport) : AutomationImportResult()
    internal data class AutomateFloDecoded(
        val decoded: FloDecodedFlow,
        val graph: AutomateFloEditableGraph,
        val flow: AutomationFlow,
        val originalBase64: String
    ) : AutomationImportResult()
    data class Unsupported(val message: String) : AutomationImportResult()
}

object AutomationImportService {
    fun import(filename: String, bytes: ByteArray): AutomationImportResult =
        importInternal(filename, bytes, null)

    internal fun importWithFloSchema(filename: String, bytes: ByteArray, floSchema: FloWireSchema?): AutomationImportResult =
        importInternal(filename, bytes, floSchema)

    private fun importInternal(filename: String, bytes: ByteArray, floSchema: FloWireSchema?): AutomationImportResult {
        if (bytes.size > 5 * 1024 * 1024) {
            return AutomationImportResult.Unsupported("Import is limited to 5 MB per file.")
        }
        if (filename.endsWith(".flo", ignoreCase = true)) {
            return try {
                val header = AutomateFloHeaderReader.read(bytes)
                val originalBase64 = Base64.getEncoder().encodeToString(bytes)
                if (floSchema == null) {
                    AutomationImportResult.AutomateFloRecognized(header, originalBase64)
                } else {
                    runCatching {
                        val decoded = decodeAndVerifyFlo(bytes, floSchema)
                        val graph = AutomateFloEditableGraph.project(decoded, floSchema)
                        val flow = AutomateFloGraphFlowAdapter.toReviewFlow(
                            graph, floSchema, filename, originalBase64, header.version
                        )
                        Triple(decoded, graph, flow)
                    }.fold(
                            onSuccess = { (decoded, graph, flow) ->
                                AutomationImportResult.AutomateFloDecoded(decoded, graph, flow, originalBase64)
                            },
                            onFailure = { error ->
                                AutomationImportResult.AutomateFloRecognized(
                                    header,
                                    originalBase64,
                                    "Automate .flo header recognized, but schema decoding was incomplete: ${error.message}. Original bytes were preserved."
                                )
                            }
                        )
                }
            } catch (error: Exception) {
                AutomationImportResult.Unsupported(error.message ?: "Invalid .flo file.")
            }
        }
        val text = runCatching { bytes.toString(Charsets.UTF_8) }.getOrNull()
            ?: return AutomationImportResult.Unsupported("File is not valid UTF-8.")
        return runCatching {
            val root = JSONObject(text)
            when {
                root.has("blocks") -> AutomationImportResult.AutomateJsonFlow(
                    AutomateJsonCompatibilityAdapter().import(text)
                )
                root.optString("format") == "MAINO_MACRO_INTERCHANGE" ->
                    validateImportedFlow(MacroDroidStyleAdapter.importMacroJson(text))
                root.optString("format") == AutomationFlowCodec.FORMAT ->
                    validateImportedFlow(AutomationFlowCodec.decode(text))
                root.has("trigger") && root.has("actions") ->
                    validateImportedFlow(MacroDroidStyleAdapter.importMacroJson(text))
                else -> AutomationImportResult.Unsupported("Unsupported automation JSON format.")
            }
        }.getOrElse {
            AutomationImportResult.Unsupported("Import rejected: " + (it.message ?: "invalid automation data."))
        }
    }

    private fun decodeAndVerifyFlo(bytes: ByteArray, floSchema: FloWireSchema): FloDecodedFlow {
        val decoded = AutomateFloObjectGraphDecoder(floSchema).decode(bytes)
        val reencoded = AutomateFloObjectGraphEncoder(floSchema).encode(decoded)
        require(bytes.contentEquals(reencoded)) {
            "Decoded .flo data did not reproduce the original bytes exactly; schema coverage is not yet proven."
        }
        return decoded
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
