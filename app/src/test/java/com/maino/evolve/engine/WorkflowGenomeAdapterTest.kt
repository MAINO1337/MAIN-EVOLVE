package com.maino.evolve.engine

import com.maino.evolve.automation.*
import com.maino.evolve.data.WorkflowRecord
import org.junit.Assert.*
import org.junit.Test

class WorkflowGenomeAdapterTest {
    private fun flow(action: AutomationBlockType = AutomationBlockType.LOG_EVENT): AutomationFlow {
        val trigger = AutomationNode(
            id = "trigger",
            type = AutomationBlockType.TRIGGER,
            config = mapOf("eventType" to "NETWORK_AVAILABLE")
        )
        val actionNode = AutomationNode(id = "action", type = action)
        val end = AutomationNode(id = "end", type = AutomationBlockType.END)
        return AutomationFlow(
            id = "flow",
            name = "Network routine",
            nodes = listOf(trigger, actionNode, end),
            connections = listOf(
                AutomationConnection("trigger", "NEXT", "action"),
                AutomationConnection("action", "NEXT", "end")
            )
        )
    }

    @Test fun adaptsValidatedLinearNativeFlow() {
        val result = WorkflowGenomeAdapter().adapt(flow())
        assertNotNull(result)
        assertEquals(listOf("TRIGGER:NETWORK_AVAILABLE", "RECORD_EVENT", "END"), result?.steps)
    }

    @Test fun excludesFlowsWithSideEffectsNotModelledBySandbox() {
        assertNull(WorkflowGenomeAdapter().adapt(flow(AutomationBlockType.SHOW_NOTIFICATION)))
        assertNull(WorkflowGenomeAdapter().adapt(flow(AutomationBlockType.OPEN_APP)))
        assertNull(WorkflowGenomeAdapter().adapt(flow(AutomationBlockType.SHELL_COMMAND)))
    }

    @Test fun excludesBranchingFlowsUntilGraphSimulatorSupportsThem() {
        val original = flow()
        val branch = AutomationNode(
            id = "branch",
            type = AutomationBlockType.BRANCH,
            config = mapOf("expression" to "true")
        )
        val branched = original.copy(
            nodes = original.nodes + branch,
            connections = original.connections + listOf(
                AutomationConnection("action", "NEXT", "branch")
            )
        )
        assertNull(WorkflowGenomeAdapter().adapt(branched))
    }

    @Test fun mapsWifiTriggerToSupportedSandboxSignal() {
        val trigger = AutomationNode(id = "wifi", type = AutomationBlockType.WIFI_CONNECTED)
        val log = AutomationNode(id = "log", type = AutomationBlockType.LOG_EVENT)
        val end = AutomationNode(id = "end", type = AutomationBlockType.END)
        val wifiFlow = AutomationFlow(
            id = "wifi-flow",
            name = "Wi-Fi connected",
            nodes = listOf(trigger, log, end),
            connections = listOf(
                AutomationConnection("wifi", "NEXT", "log"),
                AutomationConnection("log", "NEXT", "end")
            )
        )
        assertEquals(
            listOf("TRIGGER:WIFI_CONNECTED", "RECORD_EVENT", "END"),
            WorkflowGenomeAdapter().adapt(wifiFlow)?.steps
        )
    }

    @Test fun adaptsNativeJsonStoredInWorkflowRecord() {
        val original = flow()
        val record = WorkflowRecord(
            id = original.id,
            name = original.name,
            steps = AutomationFlowCodec.encode(original),
            createdAt = 1L
        )
        assertEquals(original.id, WorkflowGenomeAdapter().adapt(record)?.id)
    }

    @Test fun keepsLegacyLinearWorkflowSupport() {
        val record = WorkflowRecord(
            id = "legacy",
            name = "Legacy",
            steps = "TRIGGER:NETWORK_LOST\nCHECK_NETWORK\nRECORD_EVENT\nEND",
            createdAt = 1L
        )
        assertEquals(4, WorkflowGenomeAdapter().adapt(record)?.steps?.size)
    }
}
