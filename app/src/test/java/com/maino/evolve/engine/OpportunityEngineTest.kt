package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent
import com.maino.evolve.data.DeviceEvent
import org.junit.Assert.*
import org.junit.Test

class OpportunityEngineTest {
    @Test fun ignoresMalformedPackageNamesWhenNamingLearningOpportunities() {
        val events = listOf(
            DeviceEvent("a1", "APP_FOREGROUND", "test", 100L, "", "packageName=not a package"),
            DeviceEvent("a2", "APP_BACKGROUND", "test", 200L, "", ""),
            DeviceEvent("b1", "APP_FOREGROUND", "test", 300L, "", "packageName=com.example.valid"),
            DeviceEvent("b2", "APP_BACKGROUND", "test", 400L, "", ""),
            DeviceEvent("c1", "APP_FOREGROUND", "test", 500L, "", "packageName=com.example.valid"),
            DeviceEvent("c2", "APP_BACKGROUND", "test", 600L, "", "")
        )
        val pattern = PatternSequence("APP_FOREGROUND", "APP_BACKGROUND", 2, 0.66)
        val opportunity = OpportunityEngine().suggest(listOf(pattern), events).single()
        assertEquals("Use app com.example.valid", opportunity.name)
        assertTrue(opportunity.rationale.contains("com.example.valid"))
    }

    @Test fun selectsPackageNameDeterministicallyWhenCountsAreTied() {
        val events = listOf(
            DeviceEvent("z1", "APP_FOREGROUND", "test", 100L, "", "packageName=com.example.zeta"),
            DeviceEvent("a1", "APP_FOREGROUND", "test", 200L, "", "packageName=com.example.alpha")
        )
        val pattern = PatternSequence("APP_FOREGROUND", "APP_BACKGROUND", 2, 0.66)
        val opportunity = OpportunityEngine().suggest(listOf(pattern), events).single()
        assertEquals("Use app com.example.alpha", opportunity.name)
    }

    @Test fun createsSafeDraftFromKnownTrigger() {
        val pattern = PatternSequence("WIFI_CONNECTED", "WIFI_DISCONNECTED", 3, 0.75)
        val opportunity = OpportunityEngine().suggest(listOf(pattern)).single()
        assertEquals("WIFI_DISCONNECTED", opportunity.trigger)
        assertEquals("TRIGGER:WIFI_DISCONNECTED", opportunity.steps.first())
        assertEquals("END", opportunity.steps.last())
        assertFalse(opportunity.steps.any { it.startsWith("EXTERNAL:") })
    }

    @Test fun onlySuggestsTriggersThatHaveARealRouterPath() {
        val wifi = PatternSequence("WIFI_CONNECTED", "WIFI_DISCONNECTED", 4, 0.8)
        val genericNetwork = PatternSequence("NETWORK_AVAILABLE", "NETWORK_LOST", 4, 0.8)
        assertEquals("WIFI_DISCONNECTED", OpportunityEngine().suggest(listOf(wifi)).single().trigger)
        assertTrue(OpportunityEngine().suggest(listOf(genericNetwork)).isEmpty())
    }

    @Test fun createsEditableUiDraftFromCompletedCaptureMetadata() {
        val events = listOf(
            DeviceEvent("1", "UI_NODE_CLICKED", "AutomateThisAccessibility", 1_000L, "click",
                "packageName=com.example.app;viewId=com.example.app:id/open;className=android.widget.Button;clickable=true"),
            DeviceEvent("2", "UI_NODE_FOCUSED", "AutomateThisAccessibility", 1_500L, "focus",
                "packageName=com.example.app;viewId=com.example.app:id/search;className=android.widget.EditText;editable=true"),
            DeviceEvent("3", "UI_NODE_SCROLLED", "AutomateThisAccessibility", 2_000L, "scroll",
                "packageName=com.example.app;viewId=com.example.app:id/list;className=android.widget.ListView;direction=DOWN")
        )
        val opportunity = OpportunityEngine().suggestCapturedUiTask(events)!!
        assertEquals("APP_FOREGROUND", opportunity.trigger)
        assertEquals(2, opportunity.uiActions.size)
        assertEquals(UiDraftActionType.TAP, opportunity.uiActions[0].type)
        assertEquals(UiDraftActionType.SCROLL, opportunity.uiActions[1].type)
        assertEquals(1, opportunity.textEntryStepCount)
        assertTrue(opportunity.rationale.contains("Text values were not recorded"))
    }

    @Test fun separatesRepeatedPackageVisitsAcrossAnAppSwitch() {
        val events = listOf(
            DeviceEvent("1", "UI_NODE_CLICKED", "capture", 1_000L, "click", "packageName=com.example.alpha;viewId=alpha:id/one"),
            DeviceEvent("2", "UI_NODE_CLICKED", "capture", 2_000L, "click", "packageName=com.example.alpha;viewId=alpha:id/two"),
            DeviceEvent("3", "APP_FOREGROUND", "capture", 3_000L, "foreground", "packageName=com.example.beta"),
            DeviceEvent("4", "UI_NODE_CLICKED", "capture", 4_000L, "click", "packageName=com.example.beta;viewId=beta:id/one"),
            DeviceEvent("5", "UI_NODE_CLICKED", "capture", 5_000L, "click", "packageName=com.example.alpha;viewId=alpha:id/three")
        )
        val opportunity = OpportunityEngine().suggestCapturedUiTask(events)!!
        assertEquals("com.example.alpha", opportunity.uiActions.first().packageName)
        assertEquals(listOf("alpha:id/one", "alpha:id/two"), opportunity.uiActions.map { it.resourceId })
    }

    @Test fun splitsCapturedUiSessionsAfterLongIdleGap() {
        val events = listOf(
            DeviceEvent("1", "UI_NODE_CLICKED", "capture", 1_000L, "click", "packageName=com.example.app;viewId=app:id/one"),
            DeviceEvent("2", "UI_NODE_CLICKED", "capture", 2_000L, "click", "packageName=com.example.app;viewId=app:id/two"),
            DeviceEvent("3", "UI_NODE_CLICKED", "capture", 400_000L, "click", "packageName=com.example.app;viewId=app:id/three"),
            DeviceEvent("4", "UI_NODE_CLICKED", "capture", 401_000L, "click", "packageName=com.example.app;viewId=app:id/four")
        )
        val opportunity = OpportunityEngine().suggestCapturedUiTask(events)!!
        assertEquals(listOf("app:id/one", "app:id/two"), opportunity.uiActions.map { it.resourceId })
    }

    @Test fun ignoresUnstableOrCrossPackageUiTargets() {
        val events = listOf(
            DeviceEvent("1", "UI_NODE_CLICKED", "capture", 1_000L, "click", "packageName=com.example.app;className=android.widget.Button"),
            DeviceEvent("2", "UI_NODE_CLICKED", "capture", 2_000L, "click", "packageName=com.other.app;viewId=com.other.app:id/open")
        )
        assertNull(OpportunityEngine().suggestCapturedUiTask(events))
    }

    @Test fun rejectsNonFiniteOrOutOfRangeConfidence() {
        val invalid = listOf(
            PatternSequence("SCREEN_ON", "SCREEN_OFF", 3, Double.NaN),
            PatternSequence("SCREEN_ON", "SCREEN_OFF", 3, 1.1),
            PatternSequence("SCREEN_ON", "SCREEN_OFF", 3, -0.1)
        )
        assertTrue(OpportunityEngine().suggest(invalid).isEmpty())
    }

    @Test fun ignoresUnsupportedTriggers() {
        val pattern = PatternSequence("APP_OPEN", "UNKNOWN_ACTION", 5, 0.8)
        assertTrue(OpportunityEngine().suggest(listOf(pattern)).isEmpty())
    }

    @Test fun usesAppForegroundAsTriggerForCapturedAppSession() {
        val pattern = PatternSequence("APP_FOREGROUND", "APP_BACKGROUND", 1, 0.5)
        val opportunity = OpportunityEngine().suggest(listOf(pattern)).single()
        assertEquals("APP_FOREGROUND", opportunity.trigger)
        assertEquals("TRIGGER:APP_FOREGROUND", opportunity.steps.first())
        assertTrue(opportunity.steps.contains("CHECK_APP_CONTEXT"))
    }

    @Test fun namesAppUsageCandidateFromObservedPackageButDoesNotInventPurpose() {
        val pattern = PatternSequence("APP_FOREGROUND", "APP_BACKGROUND", 1, 0.5)
        val events = listOf(
            DeviceEvent("app", "APP_FOREGROUND", "UsageStats", 100L, "Foreground",
                "package=com.example.work;eventType=ACTIVITY_RESUMED")
        )
        val opportunity = OpportunityEngine().suggest(listOf(pattern), events).single()
        assertEquals("Use app com.example.work", opportunity.name)
        assertTrue(opportunity.rationale.contains("task purpose is not inferred"))
    }
}
