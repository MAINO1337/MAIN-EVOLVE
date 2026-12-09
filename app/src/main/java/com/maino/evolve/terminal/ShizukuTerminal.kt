package com.maino.evolve.terminal

import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

enum class ShizukuState { NOT_RUNNING, PERMISSION_REQUIRED, READY, UNSUPPORTED }

data class TerminalResult(val command: String, val exitCode: Int, val output: String)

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
    } catch (_: Throwable) {
        ShizukuState.NOT_RUNNING
    }

    fun requestPermission(requestCode: Int = 7401) {
        check(Shizuku.pingBinder()) { "Shizuku service is not running." }
        Shizuku.requestPermission(requestCode)
    }

    suspend fun run(command: SafeDiagnosticCommand): Result<TerminalResult> = withContext(Dispatchers.IO) {
        if (state() != ShizukuState.READY) return@withContext Result.failure(
            IllegalStateException("Shizuku must be running and permission must be granted first.")
        )
        runCatching {
            @Suppress("DEPRECATION")
            val process = Shizuku.newProcess(arrayOf("sh", "-c", command.command), null, null)
            val output = process.inputStream.bufferedReader().use { it.readText() }
            val error = process.errorStream.bufferedReader().use { it.readText() }
            val exit = process.waitFor()
            TerminalResult(command.command, exit, (output + if (error.isBlank()) "" else "\n$error").take(12_000))
        }
    }
}
