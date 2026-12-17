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

/** Observes the default network while the user-enabled observation service is running. */
class NetworkObserver(context: Context, private val repository: EventRepository) {
 private val manager = context.getSystemService(ConnectivityManager::class.java)
 private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
 private val registered = AtomicBoolean(false)
 @Volatile private var lastWifiConnected: Boolean? = null
 private val callback = object : ConnectivityManager.NetworkCallback() {
  override fun onAvailable(network: Network) { record("NETWORK_AVAILABLE", "A network became available.") }
  override fun onLost(network: Network) {
   record("NETWORK_LOST", "The default network was lost.")
   if (lastWifiConnected == true) record("WIFI_DISCONNECTED", "Wi-Fi network disconnected.")
   lastWifiConnected = false
  }
  override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
   val wifi = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
   val validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
   record("NETWORK_CAPABILITIES", "Transport=" + (if (wifi) "WIFI" else "OTHER") + "; validated=" + validated, "wifi=" + wifi + ";validated=" + validated)
   val previous = lastWifiConnected
   lastWifiConnected = wifi
   if (previous != null && previous != wifi) {
    record(if (wifi) "WIFI_CONNECTED" else "WIFI_DISCONNECTED", if (wifi) "Wi-Fi connected." else "Wi-Fi disconnected.")
   }
  }
 }
 fun start() {
  if (!registered.compareAndSet(false, true)) return
  try { manager.registerDefaultNetworkCallback(callback); record("OBSERVER_STARTED", "Network observation started while app is active.") }
  catch (_: SecurityException) { registered.set(false); record("OBSERVER_PERMISSION_ERROR", "Network observation permission unavailable.") }
  catch (error: RuntimeException) { registered.set(false); record("OBSERVER_ERROR", "Network observer could not start: " + error.javaClass.simpleName) }
 }
 fun stop() {
  if (!registered.compareAndSet(true, false)) return
  try { manager.unregisterNetworkCallback(callback) } catch (_: IllegalArgumentException) { }
 }
 private fun record(type: String, summary: String, attributes: String = "") { scope.launch { repository.record(type, "ConnectivityManager", summary, attributes) } }
}
