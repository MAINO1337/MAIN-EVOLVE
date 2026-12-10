package com.maino.evolve.automation

import java.util.Base64
import org.json.JSONObject

sealed class AutomationImportResult {
    data class NativeFlow(val flow: AutomationFlow) : AutomationImportResult()
    data class AutomateFloRecognized(
        val inspection: AutomateFloInspection,
        val originalBase64: String,
        val message: String = "Automate file recognised and preserved. Native block graph decoding is still in development."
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
        if (filename.endsWith(".flo", ignoreCase = true) || hasAutomateFloMagic(bytes)) {
            return try {
                val inspection = AutomateFloInspector.inspect(bytes)
                AutomationImportResult.AutomateFloRecognized(
                    inspection = inspection,
                    originalBase64 = Base64.getEncoder().encodeToString(bytes)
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
