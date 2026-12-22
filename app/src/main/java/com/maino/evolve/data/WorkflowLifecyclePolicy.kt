package com.maino.evolve.data

/** Pure state policy; approval still requires a separate, fingerprinted user receipt. */
object WorkflowLifecyclePolicy {
    fun canTransition(
        from: String,
        to: String,
        origin: String = WorkflowOrigin.INFERRED
    ): Boolean = when (to) {
        WorkflowStatus.REVIEWED -> origin == WorkflowOrigin.INFERRED && from == WorkflowStatus.DRAFT
        WorkflowStatus.APPROVED -> when (origin) {
            WorkflowOrigin.INFERRED -> from == WorkflowStatus.REVIEWED
            WorkflowOrigin.MANUAL, WorkflowOrigin.IMPORTED -> from == WorkflowStatus.DRAFT || from == WorkflowStatus.REVIEWED
            else -> false
        }
        WorkflowStatus.ARCHIVED -> from in setOf(
            WorkflowStatus.DRAFT, WorkflowStatus.REVIEWED, WorkflowStatus.APPROVED, WorkflowStatus.REVOKED
        )
        WorkflowStatus.REVOKED -> from == WorkflowStatus.APPROVED
        WorkflowStatus.DRAFT -> origin == WorkflowOrigin.INFERRED && from in setOf(
            WorkflowStatus.REVIEWED, WorkflowStatus.REVOKED, WorkflowStatus.ARCHIVED
        )
        WorkflowStatus.REJECTED -> origin == WorkflowOrigin.INFERRED &&
            from in setOf(WorkflowStatus.DRAFT, WorkflowStatus.REVIEWED)
        else -> false
    }
}
