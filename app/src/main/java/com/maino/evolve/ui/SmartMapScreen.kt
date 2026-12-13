package com.maino.evolve.ui

import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapView
import org.maplibre.android.offline.OfflineRegion
import org.json.JSONObject
import com.maino.evolve.maps.OfflineMapPackController
import com.maino.evolve.maps.SmartRouteAdvisor
import com.maino.evolve.maps.SmartRouteContext

@Composable
fun SmartMapScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var destination by remember { mutableStateOf("") }
    var regionName by remember { mutableStateOf("Saved area") }
    var mapStatus by remember { mutableStateOf("MAP READY • TRAFFIC NOT CONNECTED") }
    var mapView by remember { mutableStateOf<MapView?>(null) }
    var offlineRegions by remember { mutableStateOf<List<OfflineRegion>>(emptyList()) }
    val offlineController = remember(context) { OfflineMapPackController(context) }
    var hasValidatedInternet by remember(context) { mutableStateOf(isValidatedNetwork(context)) }
    DisposableEffect(context) {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) {
                hasValidatedInternet = isValidatedNetwork(context)
            }
            override fun onCapabilitiesChanged(network: android.net.Network, capabilities: NetworkCapabilities) {
                hasValidatedInternet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            }
            override fun onLost(network: android.net.Network) {
                hasValidatedInternet = isValidatedNetwork(context)
            }
        }
        connectivity.registerDefaultNetworkCallback(callback)
        onDispose { connectivity.unregisterNetworkCallback(callback) }
    }
    val routeBrief = remember(destination, hasValidatedInternet) {
        SmartRouteAdvisor().advise(
            SmartRouteContext(
                destinationLabel = destination.ifBlank { "your destination" },
                traffic = emptyList(),
                offlineMode = !hasValidatedInternet,
                locationPermissionGranted = false,
                routingEngineAvailable = false
            )
        )
    }
    androidx.compose.runtime.LaunchedEffect(offlineController) {
        offlineController.listRegions(onResult = { offlineRegions = it }, onFailure = { mapStatus = it })
    }

    Column(
        Modifier.fillMaxSize().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text("EVOLVE SMART MAPS", color = Color(0xFFEDEAFF), fontSize = 18.sp)
                Text("OFFLINE MAPS • ROUTE COPILOT", color = Color(0xFF9FE6D9), fontSize = 9.sp)
            }
            OutlinedButton(onClick = onClose) { Text("BACK") }
        }
        AndroidView(
            modifier = Modifier.fillMaxWidth().weight(1f),
            factory = { viewContext ->
                MapView(viewContext).also { view ->
                    view.onCreate(null)
                    view.getMapAsync { map ->
                        map.setStyle(OfflineMapPackController.STYLE_URL)
                        map.cameraPosition = CameraPosition.Builder()
                            .target(LatLng(-29.5, 24.5))
                            .zoom(5.0)
                            .build()
                    }
                    mapView = view
                }
            },
            update = { mapView = it }
        )
        val currentMapView = mapView
        DisposableEffect(currentMapView, lifecycleOwner) {
            if (currentMapView == null) return@DisposableEffect onDispose { }
            var started = false
            var resumed = false
            var destroyed = false
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> if (!started) {
                        currentMapView.onStart()
                        started = true
                    }
                    Lifecycle.Event.ON_RESUME -> if (!resumed) {
                        if (!started) {
                            currentMapView.onStart()
                            started = true
                        }
                        currentMapView.onResume()
                        resumed = true
                    }
                    Lifecycle.Event.ON_PAUSE -> if (resumed) {
                        currentMapView.onPause()
                        resumed = false
                    }
                    Lifecycle.Event.ON_STOP -> {
                        if (resumed) {
                            currentMapView.onPause()
                            resumed = false
                        }
                        if (started) {
                            currentMapView.onStop()
                            started = false
                        }
                    }
                    Lifecycle.Event.ON_DESTROY -> {
                        if (resumed) currentMapView.onPause()
                        if (started) currentMapView.onStop()
                        resumed = false
                        started = false
                        currentMapView.onDestroy()
                        destroyed = true
                    }
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                if (resumed) currentMapView.onPause()
                if (started) currentMapView.onStop()
                if (!destroyed) currentMapView.onDestroy()
            }
        }

        OutlinedTextField(
            value = destination,
            onValueChange = { destination = it.take(160) },
            label = { Text("Where do you want to go?") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    val encoded = Uri.encode(destination.trim())
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$encoded"))
                        .setPackage("com.google.android.apps.maps")
                    runCatching { context.startActivity(intent) }.onFailure {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$encoded")))
                        }
                    }
                },
                enabled = destination.isNotBlank(),
                modifier = Modifier.weight(1f)
            ) { Text("GOOGLE MAPS", fontSize = 9.sp) }
            OutlinedButton(
                onClick = {
                    val encoded = Uri.encode(destination.trim())
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://waze.com/ul?q=$encoded&navigate=yes"))
                    runCatching { context.startActivity(intent) }
                },
                enabled = destination.isNotBlank(),
                modifier = Modifier.weight(1f)
            ) { Text("WAZE", fontSize = 9.sp) }
        }
        Card(colors = CardDefaults.cardColors(containerColor = Color(0x66312B60))) {
            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("OFFLINE AREA", color = Color(0xFF9FE6D9), fontSize = 10.sp)
                OutlinedTextField(
                    value = regionName,
                    onValueChange = { regionName = it.take(80) },
                    label = { Text("Name this map area") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Button(
                    enabled = currentMapView != null && regionName.isNotBlank(),
                    onClick = {
                        currentMapView?.getMapAsync { map ->
                            mapStatus = "PREPARING OFFLINE MAP…"
                            offlineController.downloadVisibleArea(
                                bounds = map.projection.visibleRegion.latLngBounds,
                                regionName = regionName,
                                onProgress = { tiles, total, bytes ->
                                    mapStatus = "DOWNLOADING • $tiles / $total tiles • ${bytes / (1024 * 1024)} MB"
                                },
                                onComplete = { id ->
                                    mapStatus = "OFFLINE AREA READY • ID $id"
                                    offlineController.listRegions(onResult = { offlineRegions = it }, onFailure = { mapStatus = it })
                                },
                                onFailure = { error -> mapStatus = "OFFLINE MAP ATTENTION • $error" }
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("DOWNLOAD VISIBLE AREA FOR OFFLINE USE", fontSize = 9.sp) }
                Text(mapStatus, color = Color(0xFFD7D2EF), fontSize = 9.sp)
                Text(
                    "Offline downloads are limited to 3,000 tiles and 50 MB per area. Traffic and live rerouting require an internet connection.",
                    color = Color(0xFFB9B0D8), fontSize = 8.sp
                )
                if (offlineRegions.isNotEmpty()) {
                    Text("SAVED OFFLINE AREAS", color = Color(0xFF9FE6D9), fontSize = 9.sp)
                    offlineRegions.forEach { region ->
                        val label = runCatching {
                            JSONObject(String(region.metadata, Charsets.UTF_8)).optString("regionName", "Offline region")
                        }.getOrDefault("Offline region")
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(label + " • #" + region.id, color = Color(0xFFD7D2EF), fontSize = 9.sp)
                            TextButton(onClick = {
                                offlineController.deleteRegion(
                                    region,
                                    onComplete = {
                                        offlineController.listRegions(onResult = { offlineRegions = it }, onFailure = { mapStatus = it })
                                    },
                                    onFailure = { mapStatus = it }
                                )
                            }) { Text("REMOVE", color = Color(0xFFFFA5B7), fontSize = 8.sp) }
                        }
                    }
                }
                Text(
                    "Traffic layer: waiting for licensed traffic feeds. Google Maps and Waze are available as navigation hand-offs; neither is treated as an unrestricted in-app traffic API.",
                    color = Color(0xFFB9B0D8), fontSize = 8.sp
                )
            }
        }
    }
}

private fun isValidatedNetwork(context: android.content.Context): Boolean {
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    val network = connectivity.activeNetwork
    val capabilities = network?.let(connectivity::getNetworkCapabilities)
    return capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
}
