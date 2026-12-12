package com.maino.evolve.automation

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.Base64
import org.json.JSONObject

sealed class AutomationImportResult {
    data class NativeFlow(val flow: AutomationFlow) : AutomationImportResult()
    data class AutomateFloRecognized(
        val header: AutomateFloHeader,
        val originalBase64: String,
        val message: String = "Automate file recognized. Its binary block graph is preserved, but this build does not yet decode every Automate block."
    ) : AutomationImportResult()
    data class Unsupported(val message: String) : AutomationImportResult()
}

object AutomationImportService {
    const val MAX_IMPORT_BYTES = 5 * 1024 * 1024
    const val MAX_JSON_IMPORT_BYTES = 2 * 1024 * 1024

    fun import(filename: String, bytes: ByteArray): AutomationImportResult {
        if (bytes.size > MAX_IMPORT_BYTES) {
            return AutomationImportResult.Unsupported("Import is limited to 5 MB per file.")
        }
        if (filename.endsWith(".flo", ignoreCase = true)) {
            return try {
                val header = AutomateFloHeaderReader.read(bytes)
                AutomationImportResult.AutomateFloRecognized(
                    header = header,
                    originalBase64 = Base64.getEncoder().encodeToString(bytes)
                )
            } catch (error: Exception) {
                AutomationImportResult.Unsupported(error.message ?: "Invalid .flo file.")
            }
        }
        if (bytes.size > MAX_JSON_IMPORT_BYTES) {
            return AutomationImportResult.Unsupported("Automation JSON imports are limited to 2 MB.")
        }
        val text = runCatching {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        }.getOrNull() ?: return AutomationImportResult.Unsupported("File is not valid UTF-8.")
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

    private fun validateImportedFlow(flow: AutomationFlow): AutomationImportResult {
        val validation = AutomationFlowValidator().validate(flow)
        if (!validation.valid) {
            val reasons = validation.issues.take(4).joinToString("; ") { it.message }
            return AutomationImportResult.Unsupported("Flow failed validation: $reasons")
        }
        return AutomationImportResult.NativeFlow(flow)
    }
}
