package com.maino.evolve.engine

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
