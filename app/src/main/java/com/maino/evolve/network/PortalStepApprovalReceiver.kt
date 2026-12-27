package com.maino.evolve.network

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast

/** Explicit, non-exported notification action. The tap is the user's approval for one step. */
class PortalStepApprovalReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (!PortalAccessibilityService.approvePendingAction()) {
            Toast.makeText(context, "Portal action expired or is no longer available.", Toast.LENGTH_SHORT).show()
        }
    }
}
