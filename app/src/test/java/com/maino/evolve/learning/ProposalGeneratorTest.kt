package com.maino.evolve.learning

import com.maino.evolve.learning.domain.model.*
import com.maino.evolve.learning.domain.proposal.ProposalGenerator
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class ProposalGeneratorTest {
    @Test fun proposalIsEditableAndUiClicksAreHighRiskNotExecuted() {
        val pattern = CandidatePattern(
            sequence = listOf(NormalisedAction(EventType.UI_CLICK, "com.example.app", "Click:compose")),
            support = 3, confidence = 0.8f, possibleTriggers = emptyList(),
            inferredPurpose = "Compose a message", timeOfDayHint = null,
            locationHint = null, firstSeen = Instant.EPOCH, lastSeen = Instant.EPOCH
        )
        val proposal = ProposalGenerator().generate(pattern)
        assertTrue(proposal.editable)
        assertEquals(RiskLevel.HIGH, proposal.riskLevel)
        assertEquals("ObservedUiInteraction", proposal.actions.single().type)
        assertFalse(proposal.requiredPermissions.contains("BIND_ACCESSIBILITY_SERVICE"))
    }
    @Test fun proposalRetainsTemporalTriggerParameters() {
        val pattern = CandidatePattern(
            sequence = listOf(NormalisedAction(EventType.APP_FOREGROUND, "com.example.mail", "Open:mail")),
            support = 4, confidence = 0.9f,
            possibleTriggers = listOf(TriggerCandidate(TriggerKind.TIME_OF_DAY, "Around 08:00", 0.75f)),
            inferredPurpose = "Morning mail routine",
            timeOfDayHint = TimeWindow(8, 9, setOf(1, 2, 3, 4, 5)),
            locationHint = null,
            firstSeen = Instant.EPOCH,
            lastSeen = Instant.EPOCH
        )
        val proposal = ProposalGenerator().generate(pattern)
        assertEquals("8", proposal.trigger.parameters["startHour"])
        assertEquals("9", proposal.trigger.parameters["endHour"])
        assertEquals("1,2,3,4,5", proposal.trigger.parameters["daysOfWeek"])
    }

    @Test fun warnsWhenProposalIsBasedOnlyOnAppSwitchTransitions() {
        val pattern = CandidatePattern(
            sequence = listOf(
                NormalisedAction(EventType.APP_FOREGROUND, "com.example.mail", "Open:mail"),
                NormalisedAction(EventType.APP_BACKGROUND, "com.example.mail", "Background:mail")
            ),
            support = 4,
            confidence = 0.7f,
            possibleTriggers = listOf(TriggerCandidate(TriggerKind.APP_TRANSITION, "After opening mail", 0.5f)),
            inferredPurpose = "Repeated app-switch pattern (no UI interaction evidence)",
            timeOfDayHint = null,
            locationHint = null,
            firstSeen = Instant.EPOCH,
            lastSeen = Instant.EPOCH,
            evidenceQuality = EvidenceQuality.APP_TRANSITION_ONLY
        )

        val proposal = ProposalGenerator().generate(pattern)

        assertTrue(proposal.explanation.contains("ordinary app switching rather than a repeatable task"))
        assertEquals(0.55f, proposal.confidence)
        assertTrue(proposal.editable)
        assertEquals(RiskLevel.LOW, proposal.riskLevel)
    }

    @Test fun capsConfidenceWhenOnlyInteractionMetadataSupportsPurposeInference() {
        val pattern = CandidatePattern(
            sequence = listOf(
                NormalisedAction(EventType.APP_FOREGROUND, "com.example.mail", "Open:mail"),
                NormalisedAction(EventType.UI_CLICK, "com.example.mail", "Click:resource_id=compose")
            ),
            support = 5,
            confidence = 0.95f,
            possibleTriggers = listOf(TriggerCandidate(TriggerKind.APP_TRANSITION, "After opening mail", 0.8f)),
            inferredPurpose = "Repeated mail interaction",
            timeOfDayHint = null,
            locationHint = null,
            firstSeen = Instant.EPOCH,
            lastSeen = Instant.EPOCH,
            evidenceQuality = EvidenceQuality.UI_INTERACTION
        )

        val proposal = ProposalGenerator().generate(pattern)

        assertEquals(0.85f, proposal.confidence)
        assertTrue(proposal.explanation.contains("no screen text or typed content was collected"))
    }

}
