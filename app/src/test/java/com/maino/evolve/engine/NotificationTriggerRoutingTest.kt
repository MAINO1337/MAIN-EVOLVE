package com.maino.evolve.engine

import com.maino.evolve.automation.AutomationBlockType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationTriggerRoutingTest {
    @Test fun notificationTriggerMatchesPackageAndCategory() {
        val config = mapOf(
            "packageName" to "com.example.mail",
            "category" to "email"
        )
        assertTrue(WorkflowEventRouter.matches(
            AutomationBlockType.NOTIFICATION_RECEIVED,
            config,
            "NOTIFICATION_RECEIVED",
            "packageName=com.example.mail;category=email"
        ))
    }

    @Test fun notificationTriggerRejectsDifferentPackage() {
        assertFalse(WorkflowEventRouter.matches(
            AutomationBlockType.NOTIFICATION_RECEIVED,
            mapOf("packageName" to "com.example.mail"),
            "NOTIFICATION_RECEIVED",
            "packageName=com.example.chat;category=email"
        ))
    }

    @Test fun notificationTriggerCanMatchAnyPackageWhenUnfiltered() {
        assertTrue(WorkflowEventRouter.matches(
            AutomationBlockType.NOTIFICATION_RECEIVED,
            emptyMap(),
            "NOTIFICATION_RECEIVED",
            "packageName=com.example.mail;category=email"
        ))
    }

    @Test fun notificationTriggerRejectsOtherEventTypes() {
        assertFalse(WorkflowEventRouter.matches(
            AutomationBlockType.NOTIFICATION_RECEIVED,
            emptyMap(),
            "APP_FOREGROUND",
            "packageName=com.example.mail"
        ))
    }
}
