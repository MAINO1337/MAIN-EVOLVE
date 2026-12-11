package com.maino.evolve.observer

import android.app.usage.UsageEvents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsageActivityEventMapperTest {
    @Test fun mapsOnlyExternalForegroundResumeEvents() {
        val mapped = UsageActivityEventMapper.map(
            "com.example.reader", UsageEvents.Event.ACTIVITY_RESUMED, 123_456L, "com.maino.evolve"
        )
        assertEquals("APP_FOREGROUND", mapped?.type)
        assertEquals("package=com.example.reader", mapped?.attributes)
        assertEquals("UsageStatsManager", mapped?.source)
    }

    @Test fun ignoresOwnAppAndNonForegroundEvents() {
        assertNull(UsageActivityEventMapper.map(
            "com.maino.evolve", UsageEvents.Event.ACTIVITY_RESUMED, 123L, "com.maino.evolve"
        ))
        assertNull(UsageActivityEventMapper.map(
            "com.example.reader", UsageEvents.Event.ACTIVITY_PAUSED, 123L, "com.maino.evolve"
        ))
    }

    @Test fun rejectsMalformedPackageNamesAndInvalidTimes() {
        assertNull(UsageActivityEventMapper.map("bad package", UsageEvents.Event.ACTIVITY_RESUMED, 123L, "com.maino.evolve"))
        assertNull(UsageActivityEventMapper.map("com.example.reader", UsageEvents.Event.ACTIVITY_RESUMED, 0L, "com.maino.evolve"))
    }

    @Test fun generatesDeterministicIdsForOverlappingPollingWindows() {
        val first = UsageActivityEventMapper.map("com.example.reader", UsageEvents.Event.ACTIVITY_RESUMED, 123L, "com.maino.evolve")
        val second = UsageActivityEventMapper.map("com.example.reader", UsageEvents.Event.ACTIVITY_RESUMED, 123L, "com.maino.evolve")
        assertEquals(first?.id, second?.id)
    }
}
