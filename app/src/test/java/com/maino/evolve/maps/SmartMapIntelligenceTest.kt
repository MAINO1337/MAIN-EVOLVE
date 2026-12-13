package com.maino.evolve.maps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartMapIntelligenceTest {
    @Test fun ignoresStaleAndLowConfidenceTrafficReports() {
        val engine = TrafficFusionEngine()
        val now = 10_000_000L
        val reports = listOf(
            TrafficObservation(TrafficProvider.TOMTOM, "N2", TrafficSeverity.HEAVY, now - 6 * 60_000L, 0.95),
            TrafficObservation(TrafficProvider.HERE, "M4", TrafficSeverity.LIGHT, now - 1_000L, 0.10)
        )
        assertTrue(engine.fuse(reports, now).isEmpty())
    }

    @Test fun countsOnlyNewestObservationPerProvider() {
        val engine = TrafficFusionEngine()
        val now = 10_000_000L
        val reports = listOf(
            TrafficObservation(TrafficProvider.TOMTOM, "N2", TrafficSeverity.LIGHT, now - 30_000L, 0.8),
            TrafficObservation(TrafficProvider.TOMTOM, "N2", TrafficSeverity.HEAVY, now - 1_000L, 0.9),
            TrafficObservation(TrafficProvider.HERE, "N2", TrafficSeverity.HEAVY, now - 2_000L, 0.8)
        )
        val state = engine.fuse(reports, now).single()
        assertEquals(TrafficSeverity.HEAVY, state.severity)
        assertEquals(2, state.sourceCount)
        assertEquals(setOf(TrafficProvider.TOMTOM, TrafficProvider.HERE), state.sourceNames)
    }

    @Test fun offlineRouteNeverClaimsLiveTraffic() {
        val advice = SmartRouteAdvisor().advise(
            SmartRouteContext("Home", emptyList(), offlineMode = true, locationPermissionGranted = true)
        )
        assertFalse(advice.canNavigate)
        assertFalse(advice.trafficAware)
        assertTrue(advice.cautions.any { it.contains("live traffic") })
    }

    @Test fun routeRequiresLocationPermissionForNavigation() {
        val advice = SmartRouteAdvisor().advise(
            SmartRouteContext("Work", emptyList(), offlineMode = false, locationPermissionGranted = false)
        )
        assertFalse(advice.canNavigate)
        assertTrue(advice.cautions.any { it.contains("Location permission") })
    }

    @Test fun offlineRegionProgressIsBounded() {
        val region = OfflineMapRegion(
            id = "za-kwazulu-natal",
            displayName = "KwaZulu-Natal",
            countryCode = "ZA",
            state = OfflineRegionState.DOWNLOADING,
            downloadedBytes = 150,
            estimatedBytes = 100
        )
        assertEquals(1.0, region.progress!!, 0.0001)
    }
}
