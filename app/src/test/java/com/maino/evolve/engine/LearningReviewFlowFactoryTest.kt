package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationFlowValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LearningReviewFlowFactoryTest {
    @Test fun createsValidatedDraftWithUserPurposeAndTimingMetadata() {
        val opportunity = AutomationOpportunity(
            name = "Study APP_FOREGROUND -> APP_BACKGROUND",
            trigger = "APP_FOREGROUND",
            steps = listOf("TRIGGER:APP_FOREGROUND", "RECORD_EVENT", "END"),
            rationale = "Observed this sequence four times.",
            confidence = 0.8
        )
        val flow = LearningReviewFlowFactory.create(
            opportunity,
            "Connect to my work app",
            "Weekdays around 07:30 when I arrive"
        )

        assertEquals("Connect to my work app", flow.name)
        assertEquals("Weekdays around 07:30 when I arrive", flow.variables["preferredTiming"])
        assertEquals("Connect to my work app", flow.variables["userPurpose"])
        assertEquals(3, flow.nodes.size)
        assertEquals(2, flow.connections.size)
        assertTrue(AutomationFlowValidator().validate(flow).valid)
        assertTrue(flow.constraints.contains("REAL_WORLD_EXECUTION_DISABLED"))
    }

    @Test fun turnsCapturedUiActionsIntoValidatedEditableNodes() {
        val opportunity = AutomationOpportunity(
            name = "Review UI sequence",
            trigger = "APP_FOREGROUND",
            steps = listOf("TRIGGER:APP_FOREGROUND", "UI_TAP_NODE:id/open", "UI_SCROLL:id/list:DOWN", "END"),
            rationale = "Explicit capture evidence.",
            confidence = 0.6,
            uiActions = listOf(
                UiActionDraft(UiDraftActionType.TAP, "com.example.app", "com.example.app:id/open", "android.widget.Button"),
                UiActionDraft(UiDraftActionType.SCROLL, "com.example.app", "com.example.app:id/list", "android.widget.ListView", "DOWN")
            ),
            textEntryStepCount = 1
        )
        val flow = LearningReviewFlowFactory.create(opportunity, "Complete my app task", "When I open the app")
        assertEquals(AutomationBlockType.APP_FOREGROUND, flow.nodes.first().type)
        assertEquals(1, flow.nodes.count { it.type == AutomationBlockType.UI_TAP_NODE })
        assertEquals(1, flow.nodes.count { it.type == AutomationBlockType.UI_SCROLL })
        assertEquals(0, flow.nodes.count { it.type == AutomationBlockType.UI_SET_TEXT })
        assertTrue(flow.constraints.contains("TEXT_ENTRY_VALUES_NOT_CAPTURED"))
        assertTrue(AutomationFlowValidator().validate(flow).valid)
    }

    @Test fun refusesToCreateAnUnreviewedOrUnscheduledDraft() {
        val opportunity = AutomationOpportunity("Study pattern", "SCREEN_OFF", emptyList(), "Evidence", 0.5)
        assertTrue(runCatching {
            LearningReviewFlowFactory.create(opportunity, " ", "Tomorrow")
        }.isFailure)
        assertTrue(runCatching {
            LearningReviewFlowFactory.create(opportunity, "Remember task", " ")
        }.isFailure)
    }
}
