package com.maino.evolve.network

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.widget.Toast

/** Private confirmation activity for one portal navigation action. */
class PortalStepApprovalActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val label = PortalAccessibilityService.pendingActionLabel().ifBlank { "A portal navigation button" }
        AlertDialog.Builder(this)
            .setTitle("Approve one Wi-Fi portal action?")
            .setMessage("MAINO EVOLVE found: “$label”. Confirming activates this one button only. Terms, privacy checkboxes and credential fields are never changed automatically.")
            .setNegativeButton("Cancel") { _, _ -> finish() }
            .setPositiveButton("Activate once") { _, _ ->
                val activated = PortalAccessibilityService.approvePendingAction()
                Toast.makeText(this, if (activated) "Portal action activated." else "Portal action expired or is no longer available.", Toast.LENGTH_SHORT).show()
                finish()
            }
            .setOnCancelListener { finish() }
            .show()
    }
}
