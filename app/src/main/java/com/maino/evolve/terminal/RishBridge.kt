package com.maino.evolve.terminal

import android.content.Context
import android.net.Uri
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class RishResult(val command: String, val exitCode: Int, val output: String)

object RishBridge {
    private const val SCRIPT_NAME = "rish"
    private const val DEX_NAME = "rish_shizuku.dex"
    private const val MAX_FILE_BYTES = 8 * 1024 * 1024

    fun isReady(context: Context): Boolean {
        val script = File(context.filesDir, SCRIPT_NAME)
        val dex = File(context.filesDir, DEX_NAME)
        return script.isFile && script.canExecute() && dex.isFile && dex.canRead() && !dex.canWrite()
    }

    suspend fun installScript(context: Context, uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            copyIntoPrivateFiles(context, uri, SCRIPT_NAME)
            val script = File(context.filesDir, SCRIPT_NAME)
            check(script.setReadable(true, true))
            check(script.setExecutable(true, true))
        }
    }

    suspend fun installDex(context: Context, uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            copyIntoPrivateFiles(context, uri, DEX_NAME)
            val dex = File(context.filesDir, DEX_NAME)
            check(dex.setReadable(true, true))
            check(dex.setWritable(false, false)) {
                "Could not make rish_shizuku.dex read-only. Android 14+ app_process requires a non-writable DEX."
            }
        }
    }

    suspend fun run(context: Context, command: String): Result<RishResult> = withContext(Dispatchers.IO) {
        if (command.isBlank() || command.length > 2_000) {
            return@withContext Result.failure(IllegalArgumentException("Command must contain 1–2,000 characters."))
        }
        if (!isReady(context)) {
            return@withContext Result.failure(IllegalStateException("Install both rish and rish_shizuku.dex first."))
        }
        if (ShizukuTerminal().state() != ShizukuState.READY) {
            return@withContext Result.failure(IllegalStateException("Shizuku must be running and permission must be granted."))
        }
        runCatching {
            val script = File(context.filesDir, SCRIPT_NAME)
            val process = ProcessBuilder(script.absolutePath, "-c", command)
                .directory(context.filesDir)
                .redirectErrorStream(true)
                .apply {
                    environment()["RISH_APPLICATION_ID"] = context.packageName
                    environment()["RISH_PRESERVE_ENV"] = "0"
                }
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }.take(12_000)
            val exitCode = process.waitFor()
            RishResult(command, exitCode, output)
        }
    }

    private fun copyIntoPrivateFiles(context: Context, uri: Uri, filename: String) {
        val input = context.contentResolver.openInputStream(uri) ?: error("Unable to open selected file.")
        input.use { source ->
            val bytes = source.readBytes()
            require(bytes.isNotEmpty() && bytes.size <= MAX_FILE_BYTES) { "Rish file must be between 1 byte and 8 MB." }
            File(context.filesDir, filename).outputStream().use { destination -> destination.write(bytes) }
        }
    }
}
