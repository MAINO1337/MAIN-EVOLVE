package com.maino.evolve.observer

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import com.maino.evolve.data.EventRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Observes the default route and Wi-Fi transport independently. This matters
 * when mobile data is the default route while Wi-Fi is connected in parallel.
 */
class NetworkObserver(context: Context, private val repository: EventRepository) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pendingEvents = Channel<ObservedEvent>(capacity = EVENT_QUEUE_CAPACITY)
    private val eventWriter = scope.launch {
        for (event in pendingEvents) {
            runCatching {
                repository.record(event.type, "ConnectivityManager", event.summary, event.attributes)
            }.onFailure { error ->
                Log.w(TAG, "Could not persist network event type ${event.type}.", error)
            }
        }
    }
    private val registered = AtomicBoolean(false)
    private val wifiNetworks = ConcurrentHashMap.newKeySet<Network>()
    @Volatile private var lastValidated = false
    @Volatile private var initialDefaultNetwork: Network? = null

    private val defaultNetworkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (network != initialDefaultNetwork) {
                record("NETWORK_AVAILABLE", "A default network became available.")
            }
        }

        override fun onLost(network: Network) {
            record("NETWORK_LOST", "The default network was lost.")
            val wasValidated = lastValidated
            val current = manager.activeNetwork?.let(manager::getNetworkCapabilities)
            val validated = current?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
            // Keep a false baseline when a new validated route is already active so its
            // onCapabilitiesChanged callback can still emit the recovery transition.
            lastValidated = wasValidated && validated
            if (wasValidated && !validated) {
                record(
                    "NETWORK_UNVALIDATED",
                    "The default network lost validated internet access.",
                    current?.let(::capabilityAttributes) ?: "validated=false"
                )
            }
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            val validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            val attributes = capabilityAttributes(capabilities)
            val previousValidated = lastValidated
            lastValidated = validated
            record("NETWORK_CAPABILITIES", "Default network capabilities changed.", attributes)
            if (previousValidated != validated) {
                record(
                    if (validated) "NETWORK_VALIDATED" else "NETWORK_UNVALIDATED",
                    if (validated) "Android validated internet access." else "Android no longer validates internet access.",
                    attributes
                )
            }
        }
    }

    private val wifiNetworkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (wifiNetworks.add(network) && wifiNetworks.size == 1) {
                record("WIFI_CONNECTED", "A Wi-Fi transport became available.", "wifi=true")
            }
        }

        override fun onLost(network: Network) {
            if (wifiNetworks.remove(network) && wifiNetworks.isEmpty()) {
                record("WIFI_DISCONNECTED", "The last Wi-Fi transport was lost.", "wifi=false")
            }
        }
    }

    fun start() {
        if (!registered.compareAndSet(false, true)) return
        initialDefaultNetwork = manager.activeNetwork
        val initial = initialDefaultNetwork?.let(manager::getNetworkCapabilities)
        lastValidated = initial?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        wifiNetworks.clear()
        manager.allNetworks.forEach { network ->
            val capabilities = manager.getNetworkCapabilities(network)
            if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true) {
                wifiNetworks.add(network)
            }
        }

        try {
            manager.registerDefaultNetworkCallback(defaultNetworkCallback)
            manager.registerNetworkCallback(
                NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .build(),
                wifiNetworkCallback
            )
            record("OBSERVER_STARTED", "Network and Wi-Fi transport observation started while app is active.")
        } catch (_: SecurityException) {
            runCatching { manager.unregisterNetworkCallback(defaultNetworkCallback) }
            runCatching { manager.unregisterNetworkCallback(wifiNetworkCallback) }
            registered.set(false)
            record("OBSERVER_PERMISSION_ERROR", "Network observation permission unavailable.")
        } catch (error: RuntimeException) {
            runCatching { manager.unregisterNetworkCallback(defaultNetworkCallback) }
            runCatching { manager.unregisterNetworkCallback(wifiNetworkCallback) }
            registered.set(false)
            record("OBSERVER_ERROR", "Network observer could not start: " + error.javaClass.simpleName)
        }
    }

    fun stop() {
        if (!registered.compareAndSet(true, false)) return
        runCatching { manager.unregisterNetworkCallback(defaultNetworkCallback) }
        runCatching { manager.unregisterNetworkCallback(wifiNetworkCallback) }
        wifiNetworks.clear()
        initialDefaultNetwork = null
    }

    /**
     * Stop callbacks, drain already-observed events in order, then release the
     * writer scope. This avoids losing a burst of network transitions on teardown.
     */
    fun close() {
        stop()
        pendingEvents.close()
        eventWriter.invokeOnCompletion { scope.cancel() }
    }

    private fun capabilityAttributes(capabilities: NetworkCapabilities): String {
        val wifi = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
        val validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val metered = !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        return "wifi=$wifi;validated=$validated;metered=$metered"
    }

    private fun record(type: String, summary: String, attributes: String = "") {
        val result = pendingEvents.trySend(ObservedEvent(type, summary, attributes))
        if (result.isFailure) {
            Log.w(TAG, "Network event queue is full or closed; dropping event type $type.")
        }
    }

    private data class ObservedEvent(
        val type: String,
        val summary: String,
        val attributes: String
    )

    companion object {
        private const val TAG = "NetworkObserver"
        private const val EVENT_QUEUE_CAPACITY = 64
    }
}
