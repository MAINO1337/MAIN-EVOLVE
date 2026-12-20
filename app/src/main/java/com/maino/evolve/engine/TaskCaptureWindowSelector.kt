package com.maino.evolve.engine

import com.maino.evolve.data.DeviceEvent

data class TaskCaptureWindow(
    val startedAt: Long,
    val endedAt: Long?,
    val active: Boolean,
    val events: List<DeviceEvent>
)

/** Selects only the most recent explicit Automate This capture interval. */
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

    fun latest(events: List<DeviceEvent>): TaskCaptureWindow? {
        val ordered = events.filter { it.timestamp > 0L }
            .sortedWith(compareBy<DeviceEvent> { it.timestamp }
                .thenBy { when (it.type) { START -> 0; STOP -> 2; else -> 1 } }
                .thenBy { it.id })
        val startIndex = ordered.indexOfLast { it.type == START }
        if (startIndex < 0) return null
        val stopIndex = (startIndex + 1 until ordered.size)
            .firstOrNull { ordered[it].type == STOP }
        val endExclusive = stopIndex ?: ordered.size
        val captureEvents = ordered.subList(startIndex + 1, endExclusive)
            .filterNot { isControlEvent(it.type) }
        return TaskCaptureWindow(
            startedAt = ordered[startIndex].timestamp,
            endedAt = stopIndex?.let { ordered[it].timestamp },
            active = stopIndex == null,
            events = captureEvents
        )
    }
}
