package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowEventRouterHardeningTest {
    @Test fun wifiTriggerHonoursSsidWhenConfigured() {
        assertTrue(WorkflowEventRouter.matches(
            AutomationBlockType.WIFI_CONNECTED, mapOf("ssid" to "THE CAPITAL - CONNECT"),
            "WIFI_CONNECTED", "ssid=THE CAPITAL - CONNECT"
        ))
        assertFalse(WorkflowEventRouter.matches(
            AutomationBlockType.WIFI_CONNECTED, mapOf("ssid" to "THE CAPITAL - CONNECT"),
            "WIFI_CONNECTED", "ssid=Guest"
        ))
    }

    @Test fun wifiSsidFilterDoesNotMatchWhenObserverHasNoSsidAttribute() {
        assertFalse(WorkflowEventRouter.matches(AutomationBlockType.WIFI_CONNECTED,
            mapOf("ssid" to "Home"), "WIFI_CONNECTED", "wifi=true;validated=true;metered=false"))
    }

    @Test fun wifiTriggerAcceptsLegacyUnfilteredEvent() {
        assertTrue(WorkflowEventRouter.matches(
            AutomationBlockType.WIFI_DISCONNECTED, emptyMap(), "WIFI_DISCONNECTED", ""
        ))
    }

    @Test fun batteryTriggerHonoursInclusiveRange() {
        val config = mapOf("minimumPercent" to "20", "maximumPercent" to "80")
        assertTrue(WorkflowEventRouter.matches(
            AutomationBlockType.BATTERY_CHANGED, config, "BATTERY_STATE", "percent=20;plugged=false"
        ))
        assertTrue(WorkflowEventRouter.matches(
            AutomationBlockType.BATTERY_CHANGED, config, "BATTERY_CHANGED", "percent=80;plugged=true"
        ))
        assertFalse(WorkflowEventRouter.matches(
            AutomationBlockType.BATTERY_CHANGED, config, "BATTERY_STATE", "percent=19;plugged=false"
        ))
        assertFalse(WorkflowEventRouter.matches(
            AutomationBlockType.BATTERY_CHANGED, config, "BATTERY_STATE", "percent=81;plugged=false"
        ))
    }

    @Test fun batteryTriggerRejectsInvalidConfigurationAndMissingMeasurements() {
        assertFalse(WorkflowEventRouter.matches(
            AutomationBlockType.BATTERY_CHANGED, mapOf("minimumPercent" to "101"),
            "BATTERY_STATE", "percent=90"
        ))
        assertFalse(WorkflowEventRouter.matches(
            AutomationBlockType.BATTERY_CHANGED, mapOf("minimumPercent" to "50"),
            "BATTERY_STATE", "plugged=false"
        ))
        assertFalse(WorkflowEventRouter.matches(
            AutomationBlockType.BATTERY_CHANGED, mapOf("minimumPercent" to "80", "maximumPercent" to "20"),
            "BATTERY_STATE", "percent=90"
        ))
    }

    @Test fun batteryTriggerRejectsUnsupportedChargingFilterInsteadOfWaitingForMissingField() {
        assertFalse(WorkflowEventRouter.matches(
            AutomationBlockType.BATTERY_CHANGED, mapOf("charging" to "true"),
            "BATTERY_STATE", "percent=100;plugged=true"
        ))
    }

    @Test fun batteryTriggerCanFilterPluggedState() {
        assertTrue(WorkflowEventRouter.matches(
            AutomationBlockType.BATTERY_CHANGED, mapOf("plugged" to "true"),
            "BATTERY_STATE", "plugged=true"
        ))
        assertFalse(WorkflowEventRouter.matches(
            AutomationBlockType.BATTERY_CHANGED, mapOf("plugged" to "true"),
            "BATTERY_STATE", "plugged=false"
        ))
    }

    @Test fun batteryTriggerMatchesExternalPowerFieldRecordedByAndroidObserver() {
        assertTrue(WorkflowEventRouter.matches(
            AutomationBlockType.BATTERY_CHANGED, mapOf("plugged" to "true"),
            "BATTERY_STATE", "percent=100;plugged=true"
        ))
        assertFalse(WorkflowEventRouter.matches(
            AutomationBlockType.BATTERY_CHANGED, mapOf("plugged" to "true"),
            "BATTERY_STATE", "percent=70;plugged=false"
        ))
    }

    @Test fun eventAttributeKeysAreCaseInsensitiveButValuesRemainExact() {
        assertTrue(WorkflowEventRouter.matches(
            AutomationBlockType.APP_FOREGROUND, mapOf("packageName" to "com.example.mail"),
            "APP_FOREGROUND", "PackageName=com.example.mail"
        ))
        assertFalse(WorkflowEventRouter.matches(
            AutomationBlockType.APP_FOREGROUND, mapOf("packageName" to "com.example.mail"),
            "APP_FOREGROUND", "PackageName=COM.EXAMPLE.MAIL"
        ))
    }

    @Test fun duplicateAttributeKeysAreRejectedAsAmbiguous() {
        assertFalse(WorkflowEventRouter.matches(
            AutomationBlockType.NOTIFICATION_RECEIVED, emptyMap(),
            "NOTIFICATION_RECEIVED", "packageName=com.example.mail;PACKAGEname=com.example.chat"
        ))
    }

    @Test fun malformedAndOversizedAttributesAreRejected() {
        assertFalse(WorkflowEventRouter.matches(
            AutomationBlockType.WIFI_CONNECTED, emptyMap(), "WIFI_CONNECTED", "ssid"
        ))
        assertFalse(WorkflowEventRouter.matches(
            AutomationBlockType.WIFI_CONNECTED, emptyMap(), "WIFI_CONNECTED", "x".repeat(4_097)
        ))
        assertFalse(WorkflowEventRouter.matches(
            AutomationBlockType.WIFI_CONNECTED, emptyMap(), "WIFI_CONNECTED",
            (1..33).joinToString(";") { "k$it=v" }
        ))
    }

    @Test fun notificationPackageAndCategoryFiltersRemainIndependent() {
        assertTrue(WorkflowEventRouter.matches(
            AutomationBlockType.NOTIFICATION_RECEIVED,
            mapOf("packageName" to "com.example.mail"),
            "NOTIFICATION_RECEIVED",
            "packageName=com.example.mail;category=email"
        ))
        assertFalse(WorkflowEventRouter.matches(
            AutomationBlockType.NOTIFICATION_RECEIVED,
            mapOf("category" to "email"),
            "NOTIFICATION_RECEIVED",
            "packageName=com.example.mail;category=chat"
        ))
    }

    @Test fun cueDerivedMotionTriggersMatchOnlyTheirOwnSensorEvents() {
        assertTrue(WorkflowEventRouter.matches(AutomationBlockType.SIGNIFICANT_MOTION, emptyMap(), "SIGNIFICANT_MOTION", ""))
        assertTrue(WorkflowEventRouter.matches(AutomationBlockType.DEVICE_PICKUP, emptyMap(), "DEVICE_PICKUP", ""))
        assertFalse(WorkflowEventRouter.matches(AutomationBlockType.DEVICE_PICKUP, emptyMap(), "SIGNIFICANT_MOTION", ""))
        assertFalse(WorkflowEventRouter.matches(AutomationBlockType.SIGNIFICANT_MOTION, emptyMap(), "DEVICE_PICKUP", ""))
    }

    @Test fun unknownEventAndUnsupportedTriggerNeverMatch() {
        assertFalse(WorkflowEventRouter.matches(
            AutomationBlockType.WIFI_CONNECTED, emptyMap(), "UNKNOWN_EVENT", ""
        ))
        assertFalse(WorkflowEventRouter.matches(
            AutomationBlockType.ACTION, emptyMap(), "WIFI_CONNECTED", ""
        ))
    }
}
