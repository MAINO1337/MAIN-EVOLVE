package com.maino.evolve.learning

import com.maino.evolve.learning.domain.model.ActivityEvent
import com.maino.evolve.learning.domain.model.EventType
import com.maino.evolve.learning.filter.SensitiveDataFilter
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class SensitiveDataFilterTest {
    @Test fun nullViewIdDoesNotBypassFreeTextFiltering() {
        val event = ActivityEvent(
            timestamp = Instant.EPOCH,
            type = EventType.UI_CLICK,
            packageName = "com.example.app",
            extras = mapOf("text" to "private message", "transport" to "WIFI")
        )
        val safe = requireNotNull(SensitiveDataFilter.sanitise(event))
        assertFalse(safe.extras.containsKey("text"))
        assertEquals("WIFI", safe.extras["transport"])
    }

    @Test fun financialAndCredentialPackagesAreRejected() {
        val event = ActivityEvent(
            timestamp = Instant.EPOCH,
            type = EventType.APP_FOREGROUND,
            packageName = "com.example.mobilewallet"
        )
        assertNull(SensitiveDataFilter.sanitise(event))
    }

    @Test fun sensitiveViewAndEditorAreRejected() {
        val base = ActivityEvent( timestamp = Instant.EPOCH, type = EventType.UI_CLICK, packageName = "com.example.app" )
        assertNull(SensitiveDataFilter.sanitise(base.copy(viewIdResourceName = "login_password")))
        assertNull(SensitiveDataFilter.sanitise(base.copy(className = "android.widget.EditText")))
    }

    @Test fun locationAndNotificationIdentifiersAreNotPersisted() {
        val event = ActivityEvent(
            timestamp = Instant.EPOCH, type = EventType.NOTIFICATION_ACTION,
            packageName = "com.example.app", notificationKey = "private-key",
            latitude = 1.0, longitude = 2.0, accuracyMeters = 10f
        )
        val safe = requireNotNull(SensitiveDataFilter.sanitise(event))
        assertNull(safe.notificationKey)
        assertNull(safe.latitude)
        assertNull(safe.longitude)
        assertNull(safe.accuracyMeters)
    }
}
