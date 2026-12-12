package com.maino.evolve.automation

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomationFlowBoundsTest {
    private val validator = AutomationFlowValidator()

    private fun validFlow(
        name: String = "Bounded flow",
        nodes: List<AutomationNode> = listOf(
            AutomationNode(id = "trigger", type = AutomationBlockType.TRIGGER),
            AutomationNode(id = "end", type = AutomationBlockType.END)
        ),
        variables: Map<String, String> = emptyMap(),
        constraints: List<String> = emptyList()
    ) = AutomationFlow(
        name = name,
        nodes = nodes,
        connections = listOf(AutomationConnection("trigger", toNodeId = "end")),
        variables = variables,
        constraints = constraints
    )

    @Test fun acceptsFlowAtSupportedMetadataBoundaries() {
        val flow = validFlow(
            name = "f".repeat(AutomationFlowValidator.MAX_FLOW_NAME_LENGTH),
            variables = mapOf("v".repeat(80) to "x".repeat(2000)),
            constraints = listOf("c".repeat(500))
        )
        assertTrue(validator.validate(flow).issues.toString(), validator.validate(flow).valid)
    }

    @Test fun rejectsOversizedFlowNameAndConstraint() {
        val flow = validFlow(
            name = "f".repeat(AutomationFlowValidator.MAX_FLOW_NAME_LENGTH + 1),
            constraints = listOf("c".repeat(501))
        )
        val codes = validator.validate(flow).issues.map { it.code }
        assertTrue(codes.contains("NAME_TOO_LONG"))
        assertTrue(codes.contains("CONSTRAINT_TOO_LONG"))
    }

    @Test fun rejectsOversizedNodeConfigurationAndTitle() {
        val oversized = AutomationNode(
            id = "action",
            type = AutomationBlockType.WAIT,
            title = "t".repeat(121),
            config = mapOf("durationMs" to "1", "x".repeat(81) to "value")
        )
        val flow = validFlow(
            nodes = listOf(
                AutomationNode(id = "trigger", type = AutomationBlockType.TRIGGER),
                oversized,
                AutomationNode(id = "end", type = AutomationBlockType.END)
            )
        ).copy(connections = listOf(
            AutomationConnection("trigger", toNodeId = "action"),
            AutomationConnection("action", toNodeId = "end")
        ))
        val codes = validator.validate(flow).issues.map { it.code }
        assertTrue(codes.contains("BLOCK_TITLE_TOO_LONG"))
        assertTrue(codes.contains("INVALID_BLOCK_CONFIG"))
    }

    @Test fun rejectsMoreThanSupportedVariables() {
        val variables = (1..101).associate { "key$it" to "value" }
        assertFalse(validator.validate(validFlow(variables = variables)).valid)
        assertTrue(validator.validate(validFlow(variables = variables)).issues.any { it.code == "TOO_MANY_VARIABLES" })
    }
}
