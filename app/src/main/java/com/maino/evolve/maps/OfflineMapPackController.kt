package com.maino.evolve.maps

import android.content.Context
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import org.json.JSONObject

/**
 * Offline downloads are explicit, bounded and initiated by the user.
 * OpenFreeMap's public service permits up to 3,000 tiles / 50 MB per download,
 * with no more than four parallel requests. The network client is configured
 * centrally with that concurrency and an identifying User-Agent.
 */
class OfflineMapPackController(context: Context) {
    private val manager = OfflineManager.getInstance(context.applicationContext)

    companion object {
        const val STYLE_URL = "https://tiles.openfreemap.org/styles/dark"
        const val MAX_TILES_PER_DOWNLOAD = 3_000L
        const val MAX_TILES_ON_DEVICE = 30_000L
        const val MAX_DOWNLOAD_BYTES = 50L * 1024L * 1024L
        const val MIN_ZOOM = 9.0
        const val MAX_ZOOM = 15.0
    }

    fun downloadVisibleArea(
        bounds: LatLngBounds,
        regionName: String,
        onProgress: (completedTiles: Long, totalTiles: Long, completedBytes: Long) -> Unit,
        onComplete: (regionId: Long) -> Unit,
        onFailure: (message: String) -> Unit
    ) {
        require(regionName.isNotBlank() && regionName.length <= 80)
        manager.setOfflineMapboxTileCountLimit(MAX_TILES_ON_DEVICE)
        val definition = OfflineTilePyramidRegionDefinition(
            STYLE_URL, bounds, MIN_ZOOM, MAX_ZOOM, 1.0f
        )
        val metadata = JSONObject()
            .put("provider", "OpenFreeMap")
            .put("regionName", regionName)
            .put("createdAt", System.currentTimeMillis())
            .toString().toByteArray(Charsets.UTF_8)

        manager.createOfflineRegion(definition, metadata, object : OfflineManager.CreateOfflineRegionCallback {
            override fun onCreate(offlineRegion: OfflineRegion) {
                offlineRegion.setObserver(object : OfflineRegion.OfflineRegionObserver {
                    override fun onStatusChanged(status: OfflineRegionStatus) {
                        if (status.completedTileCount > MAX_TILES_PER_DOWNLOAD) {
                            offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                            onFailure("This area reached the 3,000-tile download limit. Choose a smaller area or lower zoom.")
                            return
                        }
                        if (status.completedResourceSize > MAX_DOWNLOAD_BYTES) {
                            offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                            onFailure("Download paused at the 50 MB provider limit. Choose a smaller area or lower zoom.")
                            return
                        }
                        onProgress(
                            status.completedTileCount,
                            status.requiredResourceCount,
                            status.completedResourceSize
                        )
                        if (status.isComplete) {
                            offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                            onComplete(offlineRegion.id)
                        }
                    }

                    override fun onError(error: OfflineRegionError) {
                        onFailure(error.message)
                    }

                    override fun mapboxTileCountLimitExceeded(limit: Long) {
                        offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                        onFailure("Offline tile limit reached ($limit). Remove an old region or choose a smaller area.")
                    }
                })
                offlineRegion.setDownloadState(OfflineRegion.STATE_ACTIVE)
            }

            override fun onError(error: String) = onFailure(error)
        })
    }

    fun listRegions(onResult: (List<OfflineRegion>) -> Unit, onFailure: (String) -> Unit) {
        manager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) = onResult(offlineRegions?.toList().orEmpty())
            override fun onError(error: String) = onFailure(error)
        })
    }

    fun deleteRegion(region: OfflineRegion, onComplete: () -> Unit, onFailure: (String) -> Unit) {
        region.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
            override fun onDelete() = onComplete()
            override fun onError(error: String) = onFailure(error)
        })
    }
}
