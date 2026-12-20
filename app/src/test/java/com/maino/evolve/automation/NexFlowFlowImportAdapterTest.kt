package com.maino.evolve.automation

import com.nexflow.core.flowschema.FlowCatalog
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexFlowFlowImportAdapterTest {
    private val catalog: FlowCatalog by lazy {
        val stream = checkNotNull(javaClass.getResourceAsStream("/nexflow/flow-catalog.json"))
        FlowCatalog.decode(stream.bufferedReader(Charsets.UTF_8).use { it.readText() })
    }

    @Test fun importsSchemaValidatedLinearFlowAsDisabledReviewDraft() {
        val bytes = validFlow().toByteArray()
        val result = NexFlowFlowImportAdapter.importDocument(validFlow(), bytes, catalog)
        val flow = (result as? AutomationImportResult.NativeFlow)?.flow
        assertNotNull(flow)
        flow!!
        assertEquals("NEXFLOW_FLOW_APACHE2", flow.sourceFormat)
        assertEquals("1", flow.sourceVersion)
        assertTrue(flow.constraints.contains("IMPORTED_FLOW_DISABLED"))
        assertTrue(flow.constraints.contains("USER_REVIEW_REQUIRED"))
        assertEquals(Base64.getEncoder().encodeToString(bytes), flow.sourcePayloadBase64)
        assertEquals(
            listOf(
                AutomationBlockType.APP_FOREGROUND,
                AutomationBlockType.OPEN_APP,
                AutomationBlockType.WAIT,
                AutomationBlockType.END
            ),
            flow.nodes.map { it.type }
        )
        assertEquals("com.example.app", flow.nodes[0].config["packageName"])
        assertEquals("com.example.app", flow.nodes[1].config["packageName"])
        assertEquals("5000", flow.nodes[2].config["durationMs"])
        assertEquals("com.example.app", flow.variables["g:imported_app"])
    }

    @Test fun mapsAnyTriggerLogicToIndependentNativeEntryBranches() {
        val originalTrigger = """{"id": "550e8400-e29b-41d4-a716-446655440001", "type": "APP_LAUNCH", "config": {"package_name": "com.example.app"}}"""
        val twoTriggers = """{"id": "550e8400-e29b-41d4-a716-446655440001", "type": "APP_LAUNCH", "config": {"package_name": "com.example.app"}}, {"id": "550e8400-e29b-41d4-a716-446655440004", "type": "WIFI", "config": {"event": "DISCONNECTED"}}"""
        val text = validFlow().replace(originalTrigger, twoTriggers)
        val result = NexFlowFlowImportAdapter.importDocument(text, text.toByteArray(), catalog)
        val flow = (result as? AutomationImportResult.NativeFlow)?.flow
        assertNotNull(flow)
        flow!!

        val entries = flow.nodes.filter { it.type.family == "TRIGGER" }
        assertEquals(
            listOf(AutomationBlockType.APP_FOREGROUND, AutomationBlockType.WIFI_DISCONNECTED),
            entries.map { it.type }
        )
        val firstBody = flow.nodes.first { it.type.family != "TRIGGER" }
        val entryEdges = flow.connections.filter { edge -> entries.any { it.id == edge.fromNodeId } }
        assertEquals(2, entryEdges.size)
        assertTrue(entryEdges.all { it.toNodeId == firstBody.id })
        assertTrue(flow.constraints.contains("IMPORTED_FLOW_DISABLED"))
        assertTrue(AutomationFlowValidator().validate(flow).valid)
    }

    @Test fun doesNotMisrepresentUnsupportedBatteryFiltersAsExecutableTriggers() {
        val originalTrigger = """{"id": "550e8400-e29b-41d4-a716-446655440001", "type": "APP_LAUNCH", "config": {"package_name": "com.example.app"}}"""
        val chargingBattery = """{"id": "550e8400-e29b-41d4-a716-446655440001", "type": "BATTERY", "config": {"charging": "CHARGING", "direction": "BELOW", "level": 20}}"""
        val unsupportedText = validFlow().replace(originalTrigger, chargingBattery)
        val unsupported = NexFlowFlowImportAdapter.importDocument(
            unsupportedText, unsupportedText.toByteArray(), catalog
        ) as AutomationImportResult.NativeFlow
        assertEquals(AutomationBlockType.TRIGGER, unsupported.flow.nodes.first().type)
        val opaqueTrigger = unsupported.flow.nodes.single { it.type == AutomationBlockType.OPAQUE_IMPORTED }
        assertEquals("TRIGGER_BATTERY", opaqueTrigger.config["unmappedType"])

        val anyBattery = """{"id": "550e8400-e29b-41d4-a716-446655440001", "type": "BATTERY", "config": {"charging": "ANY", "direction": "BELOW", "level": 20}}"""
        val supportedText = validFlow().replace(originalTrigger, anyBattery)
        val supported = NexFlowFlowImportAdapter.importDocument(
            supportedText, supportedText.toByteArray(), catalog
        ) as AutomationImportResult.NativeFlow
        val battery = supported.flow.nodes.first()
        assertEquals(AutomationBlockType.BATTERY_CHANGED, battery.type)
        assertEquals("20", battery.config["maximumPercent"])
        assertFalse("charging" in battery.config)
    }

    @Test fun preservesAllTriggerLogicAsDisabledReviewOnlyGraph() {
        val originalTrigger = """{"id": "550e8400-e29b-41d4-a716-446655440001", "type": "APP_LAUNCH", "config": {"package_name": "com.example.app"}}"""
        val twoTriggers = """{"id": "550e8400-e29b-41d4-a716-446655440001", "type": "APP_LAUNCH", "config": {"package_name": "com.example.app"}}, {"id": "550e8400-e29b-41d4-a716-446655440004", "type": "WIFI", "config": {"event": "DISCONNECTED"}}"""
        val text = validFlow()
            .replace(originalTrigger, twoTriggers)
            .replace("\"trigger_logic\": \"ANY\"", "\"trigger_logic\": \"ALL\"")
        val result = NexFlowFlowImportAdapter.importDocument(text, text.toByteArray(), catalog)
        val flow = (result as? AutomationImportResult.NativeFlow)?.flow
        assertNotNull(flow)
        flow!!

        assertEquals(1, flow.nodes.count { it.type == AutomationBlockType.TRIGGER })
        assertEquals(2, flow.nodes.count { it.type == AutomationBlockType.OPAQUE_IMPORTED })
        assertTrue(flow.constraints.contains("TRIGGER_LOGIC_REQUIRES_REVIEW"))
        assertTrue(flow.constraints.contains("IMPORTED_FLOW_DISABLED"))
        assertTrue(AutomationFlowValidator().validate(flow).valid)
    }

    @Test fun preservesUnsupportedKnownActionsAsOpaqueNonExecutableNodes() {
        val text = validFlow().replace(
            "\"type\": \"OPEN_APP\", \"config\": {\"package_name\": \"com.example.app\", \"fresh_start\": false}",
            "\"type\": \"LAUNCH_SHORTCUT\", \"config\": {\"package_name\": \"com.example.app\", \"intent_uri\": \"intent:#Intent;action=android.intent.action.MAIN;end\", \"label\": \"Test shortcut\"}"
        )
        val result = NexFlowFlowImportAdapter.importDocument(text, text.toByteArray(), catalog)
        val flow = (result as? AutomationImportResult.NativeFlow)?.flow
        assertNotNull(flow)
        val opaque = flow!!.nodes.single { it.type == AutomationBlockType.OPAQUE_IMPORTED }
        assertEquals("ACTION_LAUNCH_SHORTCUT", opaque.config["unmappedType"])
        assertEquals("true", opaque.config["notExecutable"])
        assertFalse(NexFlowFlowImportAdapter.importDocument(text, text.toByteArray(), catalog) is AutomationImportResult.Unsupported)
    }

    @Test fun preservesUnknownFutureActionTypesAsOpaqueNodes() {
        val text = validFlow().replace("\"type\": \"OPEN_APP\"", "\"type\": \"FUTURE_ACTION_V99\"")
        val result = NexFlowFlowImportAdapter.importDocument(text, text.toByteArray(), catalog)
        val flow = (result as? AutomationImportResult.NativeFlow)?.flow
        assertNotNull(flow)
        val opaque = flow!!.nodes.single { it.type == AutomationBlockType.OPAQUE_IMPORTED }
        assertEquals("ACTION_FUTURE_ACTION_V99", opaque.config["unmappedType"])
        assertEquals("true", opaque.config["notExecutable"])
        assertTrue(opaque.config["sourceWarning"].orEmpty().contains("unknown to this build"))
    }

    @Test fun rejectsUnsupportedSchemaVersionsBeforeMapping() {
        val invalid = validFlow().replace("\"schema_version\": 1", "\"schema_version\": 2")
        val result = NexFlowFlowImportAdapter.importDocument(invalid, invalid.toByteArray(), catalog)
        assertTrue(result is AutomationImportResult.Unsupported)
    }

    private fun validFlow() = """
        {
          "schema_version": 1,
          "id": "550e8400-e29b-41d4-a716-446655440000",
          "name": "Imported NexFlow test",
          "description": "",
          "author": null,
          "tags": [],
          "enabled": true,
          "created_at": "2026-12-19T10:00:00Z",
          "updated_at": "2026-12-19T10:00:00Z",
          "triggers": [
            {"id": "550e8400-e29b-41d4-a716-446655440001", "type": "APP_LAUNCH", "config": {"package_name": "com.example.app"}}
          ],
          "trigger_logic": "ANY",
          "conditions": [],
          "actions": [
            {"id": "550e8400-e29b-41d4-a716-446655440002", "type": "OPEN_APP", "config": {"package_name": "com.example.app", "fresh_start": false}, "order": 0, "enabled": true},
            {"id": "550e8400-e29b-41d4-a716-446655440003", "type": "DELAY", "config": {"duration_unit": "SEC", "duration_value": 5}, "order": 1, "enabled": true}
          ],
          "variables": [],
          "global_variables": [{"name": "imported_app", "type": "STRING", "default_value": "com.example.app"}]
        }
    """.trimIndent()
}
