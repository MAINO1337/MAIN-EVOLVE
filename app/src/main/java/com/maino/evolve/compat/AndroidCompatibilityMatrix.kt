package com.maino.evolve.compat

import android.os.Build
import com.maino.evolve.terminal.ShizukuState

enum class CapabilityAvailability { AVAILABLE, REQUIRES_SHIZUKU, UNSUPPORTED, NOT_IMPLEMENTED }

data class CapabilityDescriptor(
    val id: String,
    val title: String,
    val availability: CapabilityAvailability,
    val executionPath: String,
    val compatibilityNote: String
)

/** Central, inspectable compatibility matrix. Device execution results remain authoritative. */
object AndroidCompatibilityMatrix {
    fun evaluate(sdk: Int = Build.VERSION.SDK_INT, shizuku: ShizukuState): List<CapabilityDescriptor> {
        val privileged = shizuku == ShizukuState.READY
        return listOf(
            CapabilityDescriptor("wifi.toggle", "Wi-Fi enable/disable",
                if (privileged) CapabilityAvailability.AVAILABLE else CapabilityAvailability.REQUIRES_SHIZUKU,
                "Shizuku UserService: cmd wifi, then svc wifi; verify with cmd wifi status/dumpsys wifi",
                "Command support and output differ across Android releases and OEM builds."),
            CapabilityDescriptor("bluetooth.toggle", "Bluetooth enable/disable",
                if (privileged) CapabilityAvailability.AVAILABLE else CapabilityAvailability.REQUIRES_SHIZUKU,
                "Shizuku UserService: svc bluetooth; verify with dumpsys bluetooth_manager",
                if (sdk < 31) "Legacy Android builds may expose different legacy Bluetooth shell controls; the operation is attempted and verified at runtime." else "Some OEM builds restrict the shell command or expose different diagnostic output."),
            CapabilityDescriptor("settings.read", "Allow-listed system settings read",
                if (privileged) CapabilityAvailability.AVAILABLE else CapabilityAvailability.REQUIRES_SHIZUKU,
                "Shizuku UserService: settings get",
                "Only explicitly allow-listed namespaces and keys are readable through this engine."),
            CapabilityDescriptor("settings.write", "Selected display settings write",
                if (privileged) CapabilityAvailability.AVAILABLE else CapabilityAvailability.REQUIRES_SHIZUKU,
                "Shizuku UserService: bounded settings put followed by read-back verification",
                "Only brightness, rotation and animation scale values are currently writable."),
            CapabilityDescriptor("packages.install", "Privileged package installation",
                CapabilityAvailability.NOT_IMPLEMENTED,
                "Planned: PackageInstaller session through Shizuku system-service bridge",
                "Android installer confirmation and package policy still apply.")
        )
    }
}
