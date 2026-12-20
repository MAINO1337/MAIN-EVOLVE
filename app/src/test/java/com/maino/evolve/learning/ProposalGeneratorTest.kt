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
}
