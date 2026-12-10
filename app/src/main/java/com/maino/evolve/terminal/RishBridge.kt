package com.maino.evolve.terminal

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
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
            val bytes = readBounded(context, uri)
            require(RishFileValidator.isValidScript(bytes)) {
                "Selected file is not a recognised Rish shell script."
            }
            replacePrivateFile(context, SCRIPT_NAME, bytes)
            val script = File(context.filesDir, SCRIPT_NAME)
            check(script.setReadable(true, true))
            check(script.setExecutable(true, true))
        }
    }

    suspend fun installDex(context: Context, uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = readBounded(context, uri)
            require(RishFileValidator.isValidDex(bytes)) {
                "Selected file does not have the Android DEX file signature."
            }
            replacePrivateFile(context, DEX_NAME, bytes)
            val dex = File(context.filesDir, DEX_NAME)
            check(dex.setReadable(true, true))
            check(dex.setWritable(false, false)) {
                "Could not make rish_shizuku.dex read-only. Android 14+ app_process requires a non-writable DEX."
            }
            check(!dex.canWrite()) { "DEX file is still writable." }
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
            val outputReader = async(Dispatchers.IO) { TerminalOutputLimiter.read(process.inputStream, 12_000) }
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                process.waitFor(2, TimeUnit.SECONDS)
                val partialOutput = runCatching { outputReader.await() }.getOrDefault("")
                throw IllegalStateException("Rish command timed out after 30 seconds.\\n" + partialOutput)
            }
            val output = outputReader.await()
            val exitCode = process.exitValue()
            RishResult(command, exitCode, output)
        }
    }

    private fun readBounded(context: Context, uri: Uri): ByteArray {
        val input = context.contentResolver.openInputStream(uri) ?: error("Unable to open selected file.")
        input.use { source ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val count = source.read(buffer)
                if (count < 0) break
                total += count
                require(total <= MAX_FILE_BYTES) { "Rish file exceeds the 8 MB limit." }
                output.write(buffer, 0, count)
            }
            val bytes = output.toByteArray()
            require(bytes.isNotEmpty()) { "Selected Rish file is empty." }
            return bytes
        }
    }

    private fun replacePrivateFile(context: Context, filename: String, bytes: ByteArray) {
        val target = File(context.filesDir, filename)
        val temporary = File(context.filesDir, "$filename.tmp")
        if (temporary.exists()) check(temporary.delete()) { "Could not clear temporary Rish file." }
        FileOutputStream(temporary).use { output ->
            output.write(bytes)
            output.fd.sync()
        }
        if (target.exists()) check(target.setWritable(true, true))
        if (target.exists()) check(target.delete()) { "Could not replace existing Rish file." }
        check(temporary.renameTo(target)) { "Could not move new Rish file into place." }
    }
}

internal object RishFileValidator {
    fun isValidScript(bytes: ByteArray): Boolean {
        if (bytes.isEmpty() || bytes.size > 8 * 1024 * 1024) return false
        val prefix = bytes.take(64).toByteArray().toString(Charsets.UTF_8)
        val text = bytes.toString(Charsets.UTF_8)
        return prefix.startsWith("#!/system/bin/sh") &&
            text.contains("rish_shizuku.dex") &&
            bytes.none { it == 0.toByte() }
    }

    fun isValidDex(bytes: ByteArray): Boolean =
        bytes.size >= 8 &&
            bytes[0] == 'd'.code.toByte() &&
            bytes[1] == 'e'.code.toByte() &&
            bytes[2] == 'x'.code.toByte() &&
            bytes[3] == '\n'.code.toByte() &&
            bytes[4].isDigitAscii() &&
            bytes[5].isDigitAscii() &&
            bytes[6].isDigitAscii() &&
            bytes[7] == 0.toByte()

    private fun Byte.isDigitAscii(): Boolean = this in '0'.code.toByte()..'9'.code.toByte()
}
