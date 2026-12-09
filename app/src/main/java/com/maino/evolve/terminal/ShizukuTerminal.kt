package com.maino.evolve.terminal

import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import rikka.shizuku.Shizuku

enum class ShizukuState { NOT_RUNNING, PERMISSION_REQUIRED, READY, UNSUPPORTED }
data class TerminalResult(val command: String, val exitCode: Int, val output: String)

object ShellCommandPolicy {
    private val allowed = setOf(
        "id", "getprop ro.build.version.release", "getprop ro.build.version.sdk",
        "cmd wifi status", "ip addr show wlan0", "ip route",
        "settings get global airplane_mode_on", "dumpsys wifi", "dumpsys connectivity"
    )

    fun validate(command: String): String? {
        val normalized = command.trim().replace(Regex("\\s+"), " ")
        if (normalized.length !in 1..160) return null
        if (normalized.any { it == ';' || it == '|' || it == '&' || it == '>' || it == '<' || it == '        return normalized.takeIf { it in allowed }
    }
}

enum class SafeDiagnosticCommand(val command: String, val description: String) {
    IDENTITY("id", "Show shell identity"),
    ANDROID_VERSION("getprop ro.build.version.release", "Read Android version"),
    SDK_LEVEL("getprop ro.build.version.sdk", "Read Android API level"),
    WIFI_STATUS("cmd wifi status", "Read Wi-Fi subsystem status"),
    WIFI_IP("ip addr show wlan0", "Read Wi-Fi interface address"),
    WIFI_ROUTES("ip route", "Read routing table"),
    AIRPLANE_MODE("settings get global airplane_mode_on", "Read airplane-mode state"),
    WIFI_DUMP("dumpsys wifi", "Read Wi-Fi diagnostics")
}

class ShizukuTerminal {
    fun state(): ShizukuState = try {
        if (!Shizuku.pingBinder()) ShizukuState.NOT_RUNNING
        else if (Shizuku.isPreV11()) ShizukuState.UNSUPPORTED
        else if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) ShizukuState.PERMISSION_REQUIRED
        else ShizukuState.READY
    } catch (_: Throwable) { ShizukuState.NOT_RUNNING }

    fun privilegeLabel(): String = try {
        when (Shizuku.getUid()) {
            0 -> "ROOT (UID 0)"
            2000 -> "ADB SHELL (UID 2000)"
            else -> "UID " + Shizuku.getUid()
        }
    } catch (_: Throwable) { "PRIVILEGE UNKNOWN" }

    fun requestPermission(requestCode: Int = 7401) {
        check(Shizuku.pingBinder()) { "Shizuku service is not running." }
        Shizuku.requestPermission(requestCode)
    }

    suspend fun runRaw(context: Context, input: String): Result<TerminalResult> = withContext(Dispatchers.IO) {
        val safeCommand = ShellCommandPolicy.validate(input) ?: return@withContext Result.failure(
            IllegalArgumentException("Command rejected. Only listed read-only diagnostics are permitted in this panel.")
        )
        if (state() != ShizukuState.READY) return@withContext Result.failure(
            IllegalStateException("Shizuku must be running and permission must be granted first.")
        )
        RishBridge.run(context, safeCommand).map { result ->
            TerminalResult(result.command, result.exitCode, result.output)
        }
    }
}
 }) return null
        return normalized.takeIf { it in allowed }
    }
}

enum class SafeDiagnosticCommand(val command: String, val description: String) {
    IDENTITY("id", "Show shell identity"),
    ANDROID_VERSION("getprop ro.build.version.release", "Read Android version"),
    SDK_LEVEL("getprop ro.build.version.sdk", "Read Android API level"),
    WIFI_STATUS("cmd wifi status", "Read Wi-Fi subsystem status"),
    WIFI_IP("ip addr show wlan0", "Read Wi-Fi interface address"),
    WIFI_ROUTES("ip route", "Read routing table"),
    AIRPLANE_MODE("settings get global airplane_mode_on", "Read airplane-mode state"),
    WIFI_DUMP("dumpsys wifi", "Read Wi-Fi diagnostics")
}

class ShizukuTerminal {
    fun state(): ShizukuState = try {
        if (!Shizuku.pingBinder()) ShizukuState.NOT_RUNNING
        else if (Shizuku.isPreV11()) ShizukuState.UNSUPPORTED
        else if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) ShizukuState.PERMISSION_REQUIRED
        else ShizukuState.READY
    } catch (_: Throwable) { ShizukuState.NOT_RUNNING }

    fun privilegeLabel(): String = try {
        when (Shizuku.getUid()) {
            0 -> "ROOT (UID 0)"
            2000 -> "ADB SHELL (UID 2000)"
            else -> "UID " + Shizuku.getUid()
        }
    } catch (_: Throwable) { "PRIVILEGE UNKNOWN" }

    fun requestPermission(requestCode: Int = 7401) {
        check(Shizuku.pingBinder()) { "Shizuku service is not running." }
        Shizuku.requestPermission(requestCode)
    }

    suspend fun runRaw(context: Context, input: String): Result<TerminalResult> = withContext(Dispatchers.IO) {
        val safeCommand = ShellCommandPolicy.validate(input) ?: return@withContext Result.failure(
            IllegalArgumentException("Command rejected. Only listed read-only diagnostics are permitted in this panel.")
        )
        if (state() != ShizukuState.READY) return@withContext Result.failure(
            IllegalStateException("Shizuku must be running and permission must be granted first.")
        )
        RishBridge.run(context, safeCommand).map { result ->
            TerminalResult(result.command, result.exitCode, result.output)
        }
    }
}
