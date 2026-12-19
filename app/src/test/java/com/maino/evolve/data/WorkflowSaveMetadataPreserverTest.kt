package com.maino.evolve.data

import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationFlow
import com.maino.evolve.automation.AutomationNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkflowSaveMetadataPreserverTest {
    private fun flow(time: String, stamp: String? = null): AutomationFlow {
        val config = buildMap {
            put("time", time)
            put("repeat", "ONCE")
            if (stamp != null) put("once_at", stamp)
        }
        return AutomationFlow(
            name = "One shot",
            nodes = listOf(AutomationNode(id = "time-1", type = AutomationBlockType.TIME_OF_DAY, config = config))
        )
    }

    @Test fun preservesHiddenStampWhenTheTimeTriggerConfigurationIsUnchanged() {
        val saved = WorkflowSaveMetadataPreserver.preserveOneShotTimestamps(flow("08:00"), flow("08:00", "123456"))
        assertEquals("123456", saved.nodes.single().config["once_at"])
    }

    @Test fun doesNotPreserveStampWhenTheTimeOrRepeatConfigurationChanges() {
        val changedTime = WorkflowSaveMetadataPreserver.preserveOneShotTimestamps(flow("09:00"), flow("08:00", "123456"))
        assertNull(changedTime.nodes.single().config["once_at"])
        val changedRepeat = WorkflowSaveMetadataPreserver.preserveOneShotTimestamps(
            flow("08:00").copy(nodes = listOf(AutomationNode(id = "time-1", type = AutomationBlockType.TIME_OF_DAY, config = mapOf("time" to "08:00", "repeat" to "DAILY")))),
            flow("08:00", "123456")
        )
        assertNull(changedRepeat.nodes.single().config["once_at"])
    }
}
