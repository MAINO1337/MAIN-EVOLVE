package com.maino.evolve.learning

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationFlowCodec
import com.maino.evolve.automation.AutomationFlowValidator
import com.maino.evolve.data.LearningProposalEntity
import com.maino.evolve.learning.data.ApprovedProposalFlowFactory
import org.junit.Assert.*
import org.junit.Test

class ApprovedProposalFlowFactoryTest {
    private fun approvedProposal(
        id: String = "proposal-1",
        status: String = "APPROVED"
    ) = LearningProposalEntity(
        id = id,
        patternId = "pattern-1",
        title = "Morning mail routine",
        explanation = "Observed repeatedly; review before enabling.",
        proposalJson = """
            {
              "schemaVersion": 1,
              "id": "$id",
              "patternId": "pattern-1",
              "title": "Morning mail routine",
              "trigger": {
                "kind": "TIME_OF_DAY",
                "description": "Around 08:00",
                "parameters": {"startHour": "8", "endHour": "9", "daysOfWeek": "1,2,3,4,5"}
              },
              "conditions": [],
              "actions": [
                {
                  "type": "StartActivity",
                  "description": "Open mail",
                  "parameters": {"package": "com.example.mail"},
                  "risk": "LOW"
                },
                {
                  "type": "ObservedUiInteraction",
                  "description": "Observed compose control",
                  "parameters": {"view": "compose"},
                  "risk": "HIGH"
                }
              ],
              "requiredPermissions": [],
              "confidence": 0.8,
              "riskLevel": "HIGH",
              "editable": true,
              "createdAt": 1760000000000
            }
        """.trimIndent(),
        confidence = 0.8f,
        riskLevel = "HIGH",
        support = 4,
        createdAt = 1760000000000,
        status = status
    )

    @Test fun approvedProposalBecomesValidEditableDraftWithoutReplayingUiActions() {
        val flow = ApprovedProposalFlowFactory.create(approvedProposal())

        assertEquals(AutomationBlockType.TIME_OF_DAY, flow.nodes.first().type)
        assertEquals(AutomationBlockType.OPEN_APP, flow.nodes[1].type)
        assertEquals(AutomationBlockType.LOG_EVENT, flow.nodes[2].type)
        assertEquals(AutomationBlockType.END, flow.nodes.last().type)
        assertEquals("08:00", flow.nodes.first().config["time"])
        assertEquals("CUSTOM", flow.nodes.first().config["repeat"])
        assertEquals("MON,TUE,WED,THU,FRI", flow.nodes.first().config["days"])
        assertEquals("com.example.mail", flow.nodes[1].config["packageName"])
        assertEquals(3, flow.connections.size)
        assertTrue(flow.constraints.contains("DRAFT_ONLY_NOT_ENABLED"))
        assertTrue(flow.constraints.contains("NO_AUTOMATIC_EXECUTION"))
        assertTrue(flow.constraints.contains("OBSERVED_UI_AND_NOTIFICATION_ACTIONS_ARE_NOT_REPLAYED"))
        assertTrue(AutomationFlowValidator().validate(flow).valid)
    }


    @Test(expected = IllegalArgumentException::class)
    fun malformedLearnedWeekdayCannotBecomeAValidSchedule() {
        val malformed = approvedProposal().copy(
            proposalJson = approvedProposal().proposalJson.replace("1,2,3,4,5", "1,invalid")
        )
        ApprovedProposalFlowFactory.create(malformed)
    }

    @Test(expected = IllegalArgumentException::class)
    fun outOfRangeLearnedHourCannotBecomeAValidSchedule() {
        val malformed = approvedProposal().copy(
            proposalJson = approvedProposal().proposalJson.replace("\"startHour\": \"8\"", "\"startHour\": \"27\"")
        )
        ApprovedProposalFlowFactory.create(malformed)
    }

    @Test fun proposalDraftIdentityIsStableAcrossRetries() {
        val first = ApprovedProposalFlowFactory.create(approvedProposal("same-id"))
        val second = ApprovedProposalFlowFactory.create(approvedProposal("same-id"))

        assertEquals(first.id, second.id)
        assertEquals(first.nodes.map { it.id }, second.nodes.map { it.id })
        assertEquals(AutomationFlowCodec.encode(first), AutomationFlowCodec.encode(second))
    }

    @Test(expected = IllegalArgumentException::class)
    fun pendingProposalCannotBeConvertedIntoWorkflowDraft() {
        ApprovedProposalFlowFactory.create(approvedProposal(status = "PENDING"))
    }
}
