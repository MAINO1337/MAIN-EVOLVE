package com.maino.evolve.engine

import android.content.Context
import com.maino.evolve.automation.AutomationBlockType
import com.maino.evolve.automation.AutomationFlowCodec
import com.maino.evolve.data.EvolveDatabase
import com.maino.evolve.data.WorkflowApprovalRepository
import kotlinx.coroutines.flow.first

/**
 * Converts durable observation events into queued workflow executions.
 * Trigger matching is deliberately explicit: unknown event types never fan out.
 */
object WorkflowEventRouter {
    fun matches(
        triggerType: AutomationBlockType,
        config: Map<String, String>,
        eventType: String,
        attributes: String
    ): Boolean {
        val fields = attributes.split(';').mapNotNull { token ->
            val index = token.indexOf('=')
            if (index <= 0) null else token.substring(0, index).trim() to token.substring(index + 1).trim()
        }.toMap()
        return when (triggerType) {
            AutomationBlockType.WIFI_CONNECTED -> eventType == "WIFI_CONNECTED"
            AutomationBlockType.WIFI_DISCONNECTED -> eventType == "WIFI_DISCONNECTED"
            AutomationBlockType.BATTERY_CHANGED -> eventType == "BATTERY_STATE" || eventType == "BATTERY_CHANGED"
            AutomationBlockType.POWER_CONNECTED -> eventType == "POWER_CONNECTED"
            AutomationBlockType.SCREEN_STATE -> {
                val actual = when (eventType) {
                    "SCREEN_ON" -> "ON"
                    "SCREEN_OFF" -> "OFF"
                    else -> return false
                }
                config["state"].isNullOrBlank() || config["state"].equals(actual, ignoreCase = true)
            }
            AutomationBlockType.APP_FOREGROUND -> {
                if (eventType != "APP_FOREGROUND") return false
                val expected = config["packageName"].orEmpty()
                expected.isBlank() || fields["packageName"] == expected
            }
            AutomationBlockType.NOTIFICATION_RECEIVED -> {
                if (eventType != "NOTIFICATION_RECEIVED") return false
                val expectedPackage = config["packageName"].orEmpty()
                val expectedCategory = config["category"].orEmpty()
                (expectedPackage.isBlank() || fields["packageName"] == expectedPackage) &&
                    (expectedCategory.isBlank() || fields["category"] == expectedCategory)
            }
            AutomationBlockType.TRIGGER -> config["event"].equals(eventType, ignoreCase = true)
            else -> false
        }
    }

    suspend fun route(context: Context, eventType: String, attributes: String = "") {
        val supported = setOf(
            "WIFI_CONNECTED", "WIFI_DISCONNECTED", "BATTERY_STATE", "BATTERY_CHANGED",
            "POWER_CONNECTED", "SCREEN_ON", "SCREEN_OFF", "APP_FOREGROUND",
            "NOTIFICATION_RECEIVED"
        )
        if (eventType !in supported) return
        runCatching {
            val database = EvolveDatabase.getInstance(context.applicationContext)
            val approvalRepository = WorkflowApprovalRepository(
                database.workflowDao(),
                database.workflowApprovalDao()
            )
            val workflows = database.workflowDao().observeAll().first()
            workflows.forEach { record ->
                if (record.status != "APPROVED" || !approvalRepository.isApprovedAndCurrent(record.id)) {
                    return@forEach
                }
                val flow = runCatching { AutomationFlowCodec.decode(record.steps) }.getOrNull() ?: return@forEach
                val trigger = flow.nodes.singleOrNull { it.type.family == "TRIGGER" } ?: return@forEach
                if (matches(trigger.type, trigger.config, eventType, attributes)) {
                    WorkflowScheduler.enqueue(context, record.id, trigger.type.name)
                }
            }
        }
    }
}
