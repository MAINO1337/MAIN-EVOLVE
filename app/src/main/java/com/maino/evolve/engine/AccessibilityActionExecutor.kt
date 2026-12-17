package com.maino.evolve.engine

import com.maino.evolve.accessibility.EvolveAccessibilityService

/**
 * Runtime adapter for the user-enabled Android Accessibility service.
 *
 * Workflow runtimes can call this adapter after the workflow has been enabled.
 * Android still decides whether the Accessibility service is active and accepts
 * the requested gesture. Coordinates and gesture duration are validated again
 * by the service itself.
 */
sealed class AccessibilityAction {
    data class Tap(val x: Float, val y: Float, val durationMillis: Long = 80L) : AccessibilityAction()
    object Back : AccessibilityAction()
    object Home : AccessibilityAction()
}

data class AccessibilityActionResult(
    val executed: Boolean,
    val capabilityAvailable: Boolean,
    val message: String
)

class AccessibilityActionExecutor(
    private val serviceProvider: () -> EvolveAccessibilityService? = { EvolveAccessibilityService.current() }
) {
    fun isAvailable(): Boolean = serviceProvider() != null

    fun execute(action: AccessibilityAction): AccessibilityActionResult {
        val service = serviceProvider() ?: return AccessibilityActionResult(
            executed = false,
            capabilityAvailable = false,
            message = "Accessibility service is not enabled or connected."
        )
        return try {
            val accepted = when (action) {
                is AccessibilityAction.Tap -> service.tap(action.x, action.y, action.durationMillis)
                AccessibilityAction.Back -> service.pressBack()
                AccessibilityAction.Home -> service.pressHome()
            }
            AccessibilityActionResult(
                executed = accepted,
                capabilityAvailable = true,
                message = if (accepted) "Accessibility action dispatched." else
                    "Android did not accept the accessibility action; check service state and action parameters."
            )
        } catch (error: RuntimeException) {
            AccessibilityActionResult(
                executed = false,
                capabilityAvailable = serviceProvider() != null,
                message = "Accessibility action failed: " + (error.message ?: error.javaClass.simpleName)
            )
        }
    }
}
