package com.maino.evolve.privileged

import android.content.Context
import android.os.Build
import android.system.Os
import java.io.File
import androidx.annotation.Keep
import com.maino.evolve.IDeviceControlService
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Runs inside Shizuku's UserService process (shell UID when Shizuku was started through ADB).
 * Only fixed, allow-listed operations are exposed over AIDL; no arbitrary command endpoint exists.
 */
@Keep
class DeviceControlUserService : IDeviceControlService.Stub {
    constructor() : super()

    @Keep
    constructor(context: Context) : this()

    override fun destroy() { System.exit(0) }

    override fun getRuntimeInfo(): String = JSONObject()
        .put("uid", runCatching { Os.getuid() }.getOrDefault(-1))
        .put("sdk", Build.VERSION.SDK_INT)
        .put("release", Build.VERSION.RELEASE)
        .put("manufacturer", Build.MANUFACTURER)
        .put("model", Build.MODEL)
        .put("selinux", readSelinuxContext())
        .toString()

    override fun getWifiState(): String = readWifiState()

    override fun setWifiEnabled(enabled: Boolean): String {
        val target = if (enabled) "ENABLED" else "DISABLED"
        val before = readWifiState()
        if (before == target) return operation(true, "already_in_target_state", before, before, "Wi-Fi was already $target.", 0)
        val attempts = listOf(
            "cmd_wifi" to listOf("/system/bin/cmd", "wifi", "set-wifi-enabled", if (enabled) "enabled" else "disabled"),
            "svc_wifi" to listOf("/system/bin/svc", "wifi", if (enabled) "enable" else "disable")
        )
        var lastExit = -1
        var lastOutput = ""
        for ((method, command) in attempts) {
            val result = execute(command)
            lastExit = result.exitCode
            lastOutput = result.output
            val verified = awaitWifiState(target)
            if (verified == target) {
                return operation(true, method, before, verified, "Wi-Fi state verified as $target.", result.exitCode)
            }
        }
        return operation(false, "all_supported_methods_failed", before, readWifiState(),
            "Could not verify Wi-Fi $target. Last command output: " + lastOutput.take(500), lastExit)
    }

    override fun getBluetoothState(): String = readBluetoothState()

    override fun setBluetoothEnabled(enabled: Boolean): String {
        val target = if (enabled) "ENABLED" else "DISABLED"
        val before = readBluetoothState()
        if (before == target) return operation(true, "already_in_target_state", before, before, "Bluetooth was already $target.", 0)
        val result = execute(listOf("/system/bin/svc", "bluetooth", if (enabled) "enable" else "disable"))
        val after = awaitBluetoothState(target)
        val success = after == target
        return operation(success, "svc_bluetooth", before, after,
            if (success) "Bluetooth state verified as $target."
            else "Bluetooth command did not produce a verifiable $target state. " + result.output.take(500),
            result.exitCode)
    }

    override fun readSetting(namespace: String, key: String): String {
        if (!DeviceControlPolicy.isReadableSetting(namespace, key)) return "ERROR: setting is not on the read allow-list"
        val result = execute(listOf("/system/bin/settings", "get", namespace, key))
        return if (result.exitCode == 0) result.output.trim().take(500) else "ERROR: " + result.output.take(500)
    }

    override fun writeSetting(namespace: String, key: String, value: String): String {
        if (!DeviceControlPolicy.isWritableSetting(namespace, key, value)) {
            return operation(false, "settings_put", "NOT_READ", "NOT_VERIFIED", "Setting or value is not on the write allow-list.", -1)
        }
        val before = readSetting(namespace, key)
        val command = execute(listOf("/system/bin/settings", "put", namespace, key, value))
        val after = readSetting(namespace, key)
        val success = command.exitCode == 0 && after == value
        return operation(success, "settings_put", before, after,
            if (success) "Setting write verified." else "Setting write could not be verified. " + command.output.take(300),
            command.exitCode)
    }

    private fun readSelinuxContext(): String = runCatching {
        File("/proc/self/attr/current").readText().trim().ifBlank { "unknown" }
    }.getOrDefault("unknown")

    private fun readWifiState(): String {
        val status = execute(listOf("/system/bin/cmd", "wifi", "status"))
        DeviceControlPolicy.parseWifiState(status.output)?.let { return it }
        val dump = execute(listOf("/system/bin/dumpsys", "wifi"))
        return DeviceControlPolicy.parseWifiState(dump.output) ?: "UNKNOWN"
    }

    private fun readBluetoothState(): String {
        val dump = execute(listOf("/system/bin/dumpsys", "bluetooth_manager"))
        return DeviceControlPolicy.parseBluetoothState(dump.output) ?: "UNKNOWN"
    }

    private fun awaitWifiState(target: String): String {
        repeat(12) {
            val state = readWifiState()
            if (state == target) return state
            try { Thread.sleep(500) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); return state }
        }
        return readWifiState()
    }

    private fun awaitBluetoothState(target: String): String {
        repeat(12) {
            val state = readBluetoothState()
            if (state == target) return state
            try { Thread.sleep(500) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); return state }
        }
        return readBluetoothState()
    }

    private data class ExecResult(val exitCode: Int, val output: String)

    private fun execute(arguments: List<String>): ExecResult = try {
        val process = ProcessBuilder(arguments).redirectErrorStream(true).start()
        val captured = StringBuilder()
        val readerFailure = AtomicReference<Throwable?>(null)
        val reader = Thread {
            try {
                process.inputStream.bufferedReader().use { stream ->
                    val buffer = CharArray(1024)
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        synchronized(captured) {
                            val remaining = 8_000 - captured.length
                            if (remaining > 0) captured.append(buffer, 0, minOf(count, remaining))
                        }
                    }
                }
            } catch (error: Throwable) { readerFailure.set(error) }
        }.apply { isDaemon = true; name = "evolve-device-control-output" }
        reader.start()
        val finished = process.waitFor(5, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            process.waitFor(1, TimeUnit.SECONDS)
        }
        reader.join(1_000)
        if (reader.isAlive) {
            process.inputStream.close()
            reader.join(500)
        }
        val output = synchronized(captured) { captured.toString() }
        if (!finished) ExecResult(124, output.ifBlank { "Command timed out." })
        else ExecResult(process.exitValue(), output.ifBlank { readerFailure.get()?.message.orEmpty() })
    } catch (error: Exception) {
        ExecResult(125, error.javaClass.simpleName + ": " + (error.message ?: "execution failed"))
    }

    private fun operation(success: Boolean, method: String, before: String, after: String, message: String, exitCode: Int): String =
        JSONObject().put("success", success).put("method", method).put("before", before)
            .put("after", after).put("message", message).put("exitCode", exitCode).toString()
}
