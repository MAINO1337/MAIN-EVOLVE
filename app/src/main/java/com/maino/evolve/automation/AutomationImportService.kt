package com.maino.evolve.automation

import android.util.Base64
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
    fun import(filename: String, bytes: ByteArray): AutomationImportResult {
        if (bytes.size > 5 * 1024 * 1024) {
            return AutomationImportResult.Unsupported("Import is limited to 5 MB per file.")
        }
        if (filename.endsWith(".flo", ignoreCase = true)) {
            return try {
                val header = AutomateFloHeaderReader.read(bytes)
                AutomationImportResult.AutomateFloRecognized(
                    header = header,
                    originalBase64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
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
}
