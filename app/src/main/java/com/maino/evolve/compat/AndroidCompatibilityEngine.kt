package com.maino.evolve.compat

import android.content.Context
import com.maino.evolve.terminal.ShizukuState
import com.maino.evolve.terminal.ShizukuTerminal
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class DeviceOperationResult(
    val success: Boolean,
    val method: String,
    val beforeState: String,
    val afterState: String,
    val message: String,
    val exitCode: Int
)

data class DeviceRuntimeInfo(
    val uid: Int,
    val sdk: Int,
    val release: String,
    val manufacturer: String,
    val model: String,
    val selinuxContext: String
)

/**
 * Capability-oriented entry point for privileged device operations.
 * Every operation is explicit, allow-listed by the UserService, and independently verified.
 */
class AndroidCompatibilityEngine(context: Context) {
    private val client = ShizukuDeviceControlClient(context)

    fun privilegeState(): ShizukuState = ShizukuTerminal().state()

    suspend fun runtimeInfo(): DeviceRuntimeInfo = withContext(Dispatchers.IO) {
        val json = JSONObject(client.service().getRuntimeInfo())
        DeviceRuntimeInfo(
            uid = json.optInt("uid", -1),
            sdk = json.optInt("sdk", -1),
            release = json.optString("release", "unknown"),
            manufacturer = json.optString("manufacturer", "unknown"),
            model = json.optString("model", "unknown"),
            selinuxContext = json.optString("selinux", "unknown")
        )
    }

    suspend fun getWifiState(): String = withContext(Dispatchers.IO) {
        client.service().getWifiState()
    }

    suspend fun setWifiEnabled(enabled: Boolean): DeviceOperationResult =
        withContext(Dispatchers.IO) { parse(client.service().setWifiEnabled(enabled)) }

    suspend fun getBluetoothState(): String = withContext(Dispatchers.IO) {
        client.service().getBluetoothState()
    }

    suspend fun setBluetoothEnabled(enabled: Boolean): DeviceOperationResult =
        withContext(Dispatchers.IO) { parse(client.service().setBluetoothEnabled(enabled)) }

    suspend fun readSetting(namespace: String, key: String): String = withContext(Dispatchers.IO) {
        client.service().readSetting(namespace, key)
    }

    suspend fun writeSetting(namespace: String, key: String, value: String): DeviceOperationResult =
        withContext(Dispatchers.IO) { parse(client.service().writeSetting(namespace, key, value)) }

    fun close() = client.close()

    private fun parse(raw: String): DeviceOperationResult {
        val json = JSONObject(raw)
        return DeviceOperationResult(
            success = json.optBoolean("success"),
            method = json.optString("method", "unknown"),
            beforeState = json.optString("before", "UNKNOWN"),
            afterState = json.optString("after", "UNKNOWN"),
            message = json.optString("message", "No result message."),
            exitCode = json.optInt("exitCode", -1)
        )
    }
}
