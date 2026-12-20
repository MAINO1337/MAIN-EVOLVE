package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent

data class TaskCaptureWindow(
    val startedAt: Long,
    val endedAt: Long?,
    val active: Boolean,
    val events: List<DeviceEvent>
)

/** Separates explicit Automate This captures from autonomous observation history. */
object TaskCaptureWindowSelector {
    private const val START = "TASK_CAPTURE_STARTED"
    private const val STOP = "TASK_CAPTURE_STOPPED"
    private val CONTROL_EVENTS = setOf(
        START, STOP, "APP_USAGE_ACCESS_REQUIRED", "APP_USAGE_ACCESS_GRANTED",
        "APP_USAGE_ACCESS_REVOKED", "APP_USAGE_OBSERVER_ERROR",
        "OBSERVER_STARTED", "OBSERVER_PERMISSION_ERROR", "OBSERVER_ERROR",
        "SYSTEM_OBSERVER_STARTED", "SYSTEM_OBSERVER_ERROR"
    )

    fun isControlEvent(type: String): Boolean = type in CONTROL_EVENTS

    /** Returns every capture interval so older explicit captures never leak into habit learning. */
    fun all(events: List<DeviceEvent>): List<TaskCaptureWindow> {
        val ordered = events.filter { it.timestamp > 0L }
            .sortedWith(compareBy<DeviceEvent> { it.timestamp }
                .thenBy { when (it.type) { START -> 0; STOP -> 2; else -> 1 } }
                .thenBy { it.id })
        val windows = mutableListOf<TaskCaptureWindow>()
        var startedAt: Long? = null
        var captured = mutableListOf<DeviceEvent>()

        for (event in ordered) {
            when (event.type) {
                START -> {
                    // A repeated start closes the prior interval defensively rather
                    // than merging two user capture sessions into one.
                    startedAt?.let { previousStart ->
                        windows += TaskCaptureWindow(previousStart, event.timestamp, false, captured.toList())
                    }
                    startedAt = event.timestamp
                    captured = mutableListOf()
                }
                STOP -> {
                    val start = startedAt ?: continue
                    windows += TaskCaptureWindow(start, event.timestamp, false, captured.toList())
                    startedAt = null
                    captured = mutableListOf()
                }
                else -> if (startedAt != null && !isControlEvent(event.type)) captured += event
            }
        }
        startedAt?.let { windows += TaskCaptureWindow(it, null, true, captured.toList()) }
        return windows
    }

    fun latest(events: List<DeviceEvent>): TaskCaptureWindow? = all(events).lastOrNull()
}
