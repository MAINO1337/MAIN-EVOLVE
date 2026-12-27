package com.maino.evolve.network

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import java.io.Closeable
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * User-started Wi-Fi persistence monitor. Start it only from an explicitly enabled,
 * visible foreground feature. It never changes global Wi-Fi policy or cellular settings.
 *
 * Recovery uses the app-scoped WifiManager.reconnect() API for an already-saved network.
 * Android may decline the request; the controller reports that outcome and never bypasses
 * platform permissions with arbitrary shell commands.
 */
class PersistentWifiController(
    context: Context,
    private val onHealthChanged: (WifiHealth) -> Unit = {},
    private val onSessionValidated: (Long) -> Unit = {},
    private val onSessionEnded: (String, Long) -> Unit = { _, _ -> },
    private val onDiagnostic: (String) -> Unit = {}
) : Closeable {
    private val appContext = context.applicationContext
    private val connectivity = appContext.getSystemService(ConnectivityManager::class.java)
    private val wifi = appContext.applicationContext.getSystemService(WifiManager::class.java)
    private val power = appContext.getSystemService(PowerManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val started = AtomicBoolean(false)
    private val recovering = AtomicBoolean(false)
    private val currentWifi = AtomicReference<Network?>(null)
    private val lastPortalLaunchAt = AtomicLong(0L)
    private var watchdog: Job? = null
    private var recoveryJob: Job? = null
    private var lastHealth: WifiHealth? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            currentWifi.set(network)
            scope.launch { inspect(network) }
        }

        override fun onLost(network: Network) {
            if (currentWifi.compareAndSet(network, null)) {
                publish(WifiHealth.DISCONNECTED)
                beginRecovery("Wi-Fi network lost")
            }
        }

        override fun onUnavailable() {
            publish(WifiHealth.DISCONNECTED)
            beginRecovery("Wi-Fi network unavailable")
        }

        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            if (!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return
            currentWifi.set(network)
            val health = WifiRecoveryPolicy.health(
                hasWifiTransport = true,
                validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
                captivePortal = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
            )
            publish(health)
            when (health) {
                WifiHealth.ONLINE -> finishRecovery()
                WifiHealth.CAPTIVE_PORTAL -> {
                    finishRecovery()
                    launchSystemPortal(network)
                }
                WifiHealth.CONNECTED_UNVALIDATED -> scope.launch { inspect(network) }
                WifiHealth.DISCONNECTED -> beginRecovery("Wi-Fi capabilities indicate disconnect")
            }
        }
    }

    /** Register Wi-Fi callbacks and a 45-second bound-network health probe. */
    fun start() {
        if (!started.compareAndSet(false, true)) return
        try {
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            connectivity.registerNetworkCallback(request, callback)
            watchdog = scope.launch {
                while (isActive) {
                    delay(45_000L)
                    val network = currentWifi.get()
                    if (network == null) {
                        if (wifi.isWifiEnabled) beginRecovery("Watchdog found no active Wi-Fi network")
                    } else {
                        inspect(network)
                    }
                }
            }
            onDiagnostic("Wi-Fi persistence monitor started; 45-second network-bound health probes enabled.")
        } catch (error: SecurityException) {
            started.set(false)
            onDiagnostic("Wi-Fi monitor requires ACCESS_NETWORK_STATE: " + error.javaClass.simpleName)
        } catch (error: RuntimeException) {
            started.set(false)
            onDiagnostic("Wi-Fi monitor could not register: " + error.javaClass.simpleName)
        }
    }

    /** Run one explicit network-bound HTTP 204 probe; mobile data is never used as fallback. */
    suspend fun probe(network: Network): PortalProbeResult = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            connection = (network.openConnection(URL(PROBE_URL)) as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5_000
                readTimeout = 5_000
                instanceFollowRedirects = false
                useCaches = false
            }
            val status = connection.responseCode
            WifiRecoveryPolicy.classifyHttpStatus(status)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: java.net.SocketTimeoutException) {
            PortalProbeResult.TIMEOUT
        } catch (_: java.io.IOException) {
            PortalProbeResult.IO_ERROR
        } catch (_: Exception) {
            PortalProbeResult.IO_ERROR
        } finally {
            connection?.disconnect()
        }
    }

    /** Re-run the HTTP 204 probe immediately after a user-approved portal navigation action. */
    fun requestImmediateProbe() {
        if (!started.get()) return
        val network = currentWifi.get() ?: return
        scope.launch {
            if (started.get() && currentWifi.get() == network) inspect(network)
        }
    }

    private suspend fun inspect(network: Network) {
        val capabilities = connectivity.getNetworkCapabilities(network)
        if (capabilities == null) {
            if (currentWifi.compareAndSet(network, null)) beginRecovery("Wi-Fi network capabilities disappeared")
            return
        }
        val capabilityHealth = WifiRecoveryPolicy.health(
            hasWifiTransport = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),
            validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            captivePortal = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
        )
        if (capabilityHealth == WifiHealth.CAPTIVE_PORTAL) {
            publish(capabilityHealth)
            launchSystemPortal(network)
            return
        }
        when (probe(network)) {
            PortalProbeResult.VALIDATED -> {
                publish(WifiHealth.ONLINE)
                finishRecovery()
            }
            PortalProbeResult.REDIRECT, PortalProbeResult.HTML_PORTAL -> {
                publish(WifiHealth.CAPTIVE_PORTAL)
                launchSystemPortal(network)
            }
            PortalProbeResult.SERVER_ERROR, PortalProbeResult.TIMEOUT, PortalProbeResult.IO_ERROR -> {
                if (capabilityHealth == WifiHealth.DISCONNECTED) beginRecovery("Bound Wi-Fi probe failed")
                else publish(WifiHealth.CONNECTED_UNVALIDATED)
            }
        }
    }

    private fun launchSystemPortal(network: Network) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val now = SystemClock.elapsedRealtime()
        while (true) {
            val previous = lastPortalLaunchAt.get()
            if (previous > 0L && now - previous < PORTAL_LAUNCH_COOLDOWN_MS) return
            if (lastPortalLaunchAt.compareAndSet(previous, now)) break
        }
        try {
            appContext.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            onDiagnostic("Android Wi-Fi settings opened. Use the system Sign in to Wi-Fi notification; terms and credential submission require user confirmation.")
        } catch (error: SecurityException) {
            onDiagnostic("Android denied captive-portal UI launch: " + error.javaClass.simpleName)
        } catch (error: RuntimeException) {
            onDiagnostic("Captive-portal UI is unavailable: " + error.javaClass.simpleName)
        }
    }

    private fun beginRecovery(reason: String) {
        if (!started.get() || !wifi.isWifiEnabled || !recovering.compareAndSet(false, true)) return
        recoveryJob = scope.launch {
            acquireRecoveryLocks()
            onDiagnostic("Starting saved-network recovery: $reason")
            var attempt = 0
            try {
                val recoveryDeadline = System.currentTimeMillis() + 60_000L
                while (isActive && started.get() && currentWifi.get() == null && System.currentTimeMillis() < recoveryDeadline) {
                    val requested = try {
                        wifi.reconnect()
                    } catch (error: SecurityException) {
                        onDiagnostic("Android denied WifiManager.reconnect(): " + error.javaClass.simpleName)
                        false
                    } catch (error: RuntimeException) {
                        onDiagnostic("Wi-Fi reconnect request failed: " + error.javaClass.simpleName)
                        false
                    }
                    onDiagnostic("Saved-network reconnect request " + (if (requested) "accepted" else "not accepted") +
                        "; attempt=" + (attempt + 1))
                    delay(WifiRecoveryPolicy.retryDelayMs(attempt))
                    attempt++
                }
            } finally {
                recovering.set(false)
                releaseRecoveryLocks()
                if (currentWifi.get() == null) onDiagnostic("Bounded 60-second recovery window ended; watchdog will reassess later.")
            }
        }
    }

    private fun finishRecovery() {
        recoveryJob?.cancel()
        recoveryJob = null
        recovering.set(false)
        releaseRecoveryLocks()
    }

    private fun acquireRecoveryLocks() {
        try {
            if (wifiLock == null) {
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION") WifiManager.WIFI_MODE_FULL
                }
                wifiLock = wifi.createWifiLock(mode, "maino-evolve:wifi-recovery").apply {
                    setReferenceCounted(false)
                }
            }
            wifiLock?.let { if (!it.isHeld) it.acquire() }
            if (wakeLock == null) {
                wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "maino-evolve:wifi-recovery").apply {
                    setReferenceCounted(false)
                }
            }
            wakeLock?.let { if (!it.isHeld) it.acquire(60_000L) }
        } catch (error: SecurityException) {
            onDiagnostic("Recovery locks unavailable: " + error.javaClass.simpleName)
        }
    }

    private fun releaseRecoveryLocks() {
        try { if (wifiLock?.isHeld == true) wifiLock?.release() } catch (_: RuntimeException) { }
        try { if (wakeLock?.isHeld == true) wakeLock?.release() } catch (_: RuntimeException) { }
    }

    private fun publish(health: WifiHealth) {
        val previous = lastHealth
        val now = System.currentTimeMillis()
        if (health == WifiHealth.ONLINE) onSessionValidated(now)
        if (previous == WifiHealth.ONLINE && health != WifiHealth.ONLINE) onSessionEnded(health.name, now)
        if (previous == health) return
        lastHealth = health
        onHealthChanged(health)
    }

    override fun close() {
        if (!started.compareAndSet(true, false)) return
        watchdog?.cancel()
        recoveryJob?.cancel()
        try { connectivity.unregisterNetworkCallback(callback) } catch (_: RuntimeException) { }
        currentWifi.set(null)
        lastHealth = null
        recovering.set(false)
        releaseRecoveryLocks()
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    }

    companion object {
        private const val PROBE_URL = "http://connectivitycheck.gstatic.com/generate_204"
        private const val PORTAL_LAUNCH_COOLDOWN_MS = 20_000L
    }
}
