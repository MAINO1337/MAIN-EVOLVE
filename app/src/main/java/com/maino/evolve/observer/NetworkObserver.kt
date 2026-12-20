package com.maino.evolve.observer

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.maino.evolve.data.EventRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/** Observes the default network while user-enabled local observation is running. */
class NetworkObserver(context: Context, private val repository: EventRepository) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val registered = AtomicBoolean(false)
    @Volatile private var lastWifiConnected = false
    @Volatile private var lastValidated = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            record("NETWORK_AVAILABLE", "A default network became available.")
        }

        override fun onLost(network: Network) {
            record("NETWORK_LOST", "The default network was lost.")
            val current = manager.activeNetwork?.let(manager::getNetworkCapabilities)
            val currentWifi = current?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            if (lastWifiConnected && !currentWifi) {
                record("WIFI_DISCONNECTED", "Wi-Fi network disconnected.")
            }
            lastWifiConnected = currentWifi
            lastValidated = current?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            val wifi = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            val validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            val metered = !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            val attributes = "wifi=$wifi;validated=$validated;metered=$metered"
            val previousWifi = lastWifiConnected
            val previousValidated = lastValidated
            lastWifiConnected = wifi
            lastValidated = validated
            record("NETWORK_CAPABILITIES", "Default network capabilities changed.", attributes)
            if (previousWifi != wifi) {
                record(if (wifi) "WIFI_CONNECTED" else "WIFI_DISCONNECTED",
                    if (wifi) "Wi-Fi connected." else "Wi-Fi disconnected.", attributes)
            }
            if (previousValidated != validated) {
                record(if (validated) "NETWORK_VALIDATED" else "NETWORK_UNVALIDATED",
                    if (validated) "Android validated internet access." else "Android no longer validates internet access.",
                    attributes)
            }
        }
    }

    fun start() {
        if (!registered.compareAndSet(false, true)) return
        val initial = manager.activeNetwork?.let(manager::getNetworkCapabilities)
        lastWifiConnected = initial?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        lastValidated = initial?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        try {
            manager.registerDefaultNetworkCallback(callback)
            record("OBSERVER_STARTED", "Network observation started while app is active.")
        } catch (_: SecurityException) {
            registered.set(false)
            record("OBSERVER_PERMISSION_ERROR", "Network observation permission unavailable.")
        } catch (error: RuntimeException) {
            registered.set(false)
            record("OBSERVER_ERROR", "Network observer could not start: " + error.javaClass.simpleName)
        }
    }

    fun stop() {
        if (!registered.compareAndSet(true, false)) return
        try { manager.unregisterNetworkCallback(callback) }
        catch (_: IllegalArgumentException) { /* Already unregistered by the system. */ }
    }

    private fun record(type: String, summary: String, attributes: String = "") {
        scope.launch { repository.record(type, "ConnectivityManager", summary, attributes) }
    }
}
