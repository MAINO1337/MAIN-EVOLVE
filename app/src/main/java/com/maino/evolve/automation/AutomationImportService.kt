package com.maino.evolve.automation

import android.util.Base64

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
            AutomationImportResult.NativeFlow(AutomationFlowCodec.decode(text))
        }.getOrElse {
            AutomationImportResult.Unsupported("This file is not a MAINO EVOLVE flow JSON export.")
        }
    }
}
