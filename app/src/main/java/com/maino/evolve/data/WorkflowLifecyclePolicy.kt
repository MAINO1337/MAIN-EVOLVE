package com.maino.evolve.data

/** Pure lifecycle policy. APPROVED is a review decision, never execution permission. */
object WorkflowLifecyclePolicy {
    fun canTransition(from: String, to: String): Boolean = when (to) {
        WorkflowStatus.REVIEWED -> from == WorkflowStatus.DRAFT
        WorkflowStatus.APPROVED -> from == WorkflowStatus.REVIEWED
        WorkflowStatus.ARCHIVED -> from == WorkflowStatus.DRAFT ||
            from == WorkflowStatus.REVIEWED || from == WorkflowStatus.APPROVED
        else -> false
    }
}
