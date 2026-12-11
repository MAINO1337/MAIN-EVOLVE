package com.maino.evolve.observer

import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import com.maino.evolve.automation.RuntimeDeviceSnapshot
import com.maino.evolve.data.DeviceEvent
import com.maino.evolve.data.EvolveDatabase
import com.maino.evolve.data.WorkflowApprovalRepository
import com.maino.evolve.data.WorkflowExecutionRepository
import com.maino.evolve.engine.ApprovedAutomationExecutionCoordinator
import java.util.Calendar
import java.util.UUID

data class ApprovedAutomationRuntime(
    val coordinator: ApprovedAutomationExecutionCoordinator,
    val executionRepository: WorkflowExecutionRepository
)

/** Builds the same local-first runtime for every Android event source. */
object ApprovedAutomationRuntimeFactory {
    fun create(context: Context): ApprovedAutomationRuntime {
        val app = context.applicationContext
        val database = EvolveDatabase.getInstance(app)
        val workflowDao = database.workflowDao()
        val approvalDao = database.workflowApprovalDao()
        val approvalRepository = WorkflowApprovalRepository(workflowDao, approvalDao)
        val executionRepository = WorkflowExecutionRepository(database.workflowExecutionDao())
        val coordinator = ApprovedAutomationExecutionCoordinator(
            workflowDao = workflowDao,
            approvalDao = approvalDao,
            approvalRepository = approvalRepository,
            executionRepository = executionRepository,
            capabilityGranted = { capabilities ->
                capabilities.all { capability ->
                    when (capability) {
                        "ACCESSIBILITY_OBSERVATION" -> isAccessibilityServiceEnabled(app)
                        else -> false
                    }
                }
            },
            snapshotForEvent = ::snapshotFor,
            onLocalLog = { workflowId, message ->
                database.eventDao().insert(
                    DeviceEvent(
                        id = UUID.randomUUID().toString(),
                        type = "WORKFLOW_LOCAL_LOG",
                        source = "ApprovedAutomationRuntime",
                        timestamp = System.currentTimeMillis(),
                        summary = message.take(500),
                        attributes = "workflowId=$workflowId"
                    )
                )
                database.eventDao().pruneToLimit(5000)
            }
        )
        return ApprovedAutomationRuntime(coordinator, executionRepository)
    }

    private fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        val expected = ComponentName(context, AutomateThisAccessibilityService::class.java)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == expected }
    }

    private fun snapshotFor(event: DeviceEvent): RuntimeDeviceSnapshot {
        val attributes = event.attributes.split(';').mapNotNull { part ->
            val index = part.indexOf('=')
            if (index <= 0) null
            else part.substring(0, index).trim() to part.substring(index + 1).trim()
        }.toMap()
        val calendar = Calendar.getInstance()
        val minuteOfDay = calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
        val network = when (event.type) {
            "NETWORK_AVAILABLE" -> true
            "NETWORK_LOST" -> false
            else -> null
        }
        val charging = when (event.type) {
            "POWER_CONNECTED" -> true
            "POWER_DISCONNECTED" -> false
            "BATTERY_STATE" -> attributes["plugged"]?.toBooleanStrictOrNull()
            else -> null
        }
        return RuntimeDeviceSnapshot(
            networkAvailable = network,
            batteryPercent = attributes["percent"]?.toIntOrNull()?.takeIf { it in 0..100 },
            charging = charging,
            wifiSsid = attributes["ssid"]?.takeIf { it.isNotBlank() },
            minutesAfterMidnight = minuteOfDay
        )
    }
}
