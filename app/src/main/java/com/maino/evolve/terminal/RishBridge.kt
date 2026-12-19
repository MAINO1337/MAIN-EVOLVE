package com.maino.evolve.terminal

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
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
            val captured = StringBuilder()
            val truncated = java.util.concurrent.atomic.AtomicBoolean(false)
            val reader = Thread {
                process.inputStream.bufferedReader().use { stream ->
                    val buffer = CharArray(1024)
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        synchronized(captured) {
                            val remaining = 12_000 - captured.length
                            if (remaining > 0) captured.append(buffer, 0, minOf(count, remaining))
                            if (count > remaining) truncated.set(true)
                        }
                    }
                }
            }.apply { isDaemon = true; name = "evolve-rish-output" }
            reader.start()
            val finished = process.waitFor(15, java.util.concurrent.TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                process.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)
                throw java.util.concurrent.TimeoutException("Rish command exceeded the 15-second execution limit.")
            }
            reader.join(1_000)
            if (reader.isAlive) {
                process.inputStream.close()
                reader.join(1_000)
            }
            val output = synchronized(captured) { captured.toString() } +
                if (truncated.get()) "\n[Output truncated at 12,000 characters.]" else ""
            RishResult(command, process.exitValue(), output)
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

    private fun replacePrivateFile(context: Context, filename: String, bytes: ByteArray) =
        replacePrivateFile(context.filesDir, filename, bytes)

    /**
     * Writes and fsyncs a same-directory temporary file, then atomically replaces
     * the target. If atomic replacement is unavailable, fail without deleting the
     * working script/DEX; never destroy the old executable before the new one lands.
     */
    internal fun replacePrivateFile(directory: File, filename: String, bytes: ByteArray) {
        require(filename.isNotBlank() && File(filename).name == filename) {
            "Rish destination must be a simple private filename."
        }
        require(bytes.isNotEmpty()) { "Rish replacement file cannot be empty." }
        if (!directory.exists()) check(directory.mkdirs()) { "Could not create private Rish directory." }
        val target = File(directory, filename)
        val temporary = File(directory, "$filename.tmp")
        if (temporary.exists()) check(temporary.delete()) { "Could not clear temporary Rish file." }
        try {
            FileOutputStream(temporary).use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            Files.move(
                temporary.toPath(),
                target.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING
            )
        } finally {
            if (temporary.exists()) temporary.delete()
        }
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
