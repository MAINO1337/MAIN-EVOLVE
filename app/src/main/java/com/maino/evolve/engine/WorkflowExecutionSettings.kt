package com.maino.evolve.engine

import android.content.Context

/**
 * Explicit user opt-in for real device-side workflow execution.
 *
 * Disabled by default. WorkflowApprovalRepository still binds approval to the
 * exact saved graph, and the worker rechecks both this switch and that approval
 * before dispatch. Disabling the switch cancels persisted schedules.
 */
object WorkflowExecutionSettings {
    private const val PREFERENCES = "maino_evolve_execution"
    private const val KEY_LIVE_EXECUTION = "live_execution_enabled"

    fun isEnabled(context: Context): Boolean =
        context.applicationContext
            .getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .getBoolean(KEY_LIVE_EXECUTION, false)

    fun setEnabled(context: Context, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_LIVE_EXECUTION, enabled)
            .apply()
    }
}
