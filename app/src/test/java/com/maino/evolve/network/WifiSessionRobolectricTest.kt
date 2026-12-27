package com.maino.evolve.network

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import androidx.room.Room
import com.maino.evolve.data.EvolveDatabase
import com.maino.evolve.data.WifiSessionJournal
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31, 33, 34])
class WifiSessionRobolectricTest {
    private val context = RuntimeEnvironment.getApplication()
    private val database = Room.inMemoryDatabaseBuilder(context, EvolveDatabase::class.java)
        .allowMainThreadQueries()
        .build()

    @After fun closeDatabase() = database.close()

    @Test fun executesOnEachRequestedAndroidApiLevel() {
        assertTrue(Build.VERSION.SDK_INT == 31 || Build.VERSION.SDK_INT == 33 || Build.VERSION.SDK_INT == 34)
    }

    @Test fun portalAccessibilityServiceIsProtectedByTheSystemBindingPermission() {
        val info = context.packageManager.getServiceInfo(
            ComponentName(context, PortalAccessibilityService::class.java),
            PackageManager.GET_META_DATA
        )
        assertTrue(info.exported)
        assertEquals("android.permission.BIND_ACCESSIBILITY_SERVICE", info.permission)
        assertNotNull(info.metaData)
        assertTrue((info.metaData?.getInt(AccessibilityService.SERVICE_META_DATA) ?: 0) != 0)
    }

    @Test fun journalPersistsValidationAndEndsOneSessionWithoutDuplicates() = runBlocking {
        val journal = WifiSessionJournal(database.wifiSessionDao())
        journal.onValidated(1_000L)
        journal.onValidated(2_000L)
        val open = database.wifiSessionDao().findOpen()
        assertNotNull(open)
        assertEquals(1_000L, open?.startedAt)
        assertEquals(2_000L, open?.lastValidatedAt)
        journal.onEnded("CAPTIVE_PORTAL", 3_000L)
        assertFalse(database.wifiSessionDao().findOpen() != null)
        val row = database.wifiSessionDao().observeRecent().first().single()
        assertEquals(3_000L, row.endedAt)
        assertEquals("CAPTIVE_PORTAL", row.endReason)
    }

    @Test fun portalApprovalReceiverIsNotExported() {
        val info = context.packageManager.getReceiverInfo(
            ComponentName(context, PortalStepApprovalReceiver::class.java),
            PackageManager.GET_META_DATA
        )
        assertFalse(info.exported)
    }

    @Test fun portalTermsAndCredentialsRequireExplicitUserInput() {
        assertFalse(WifiRecoveryPolicy.maySubmitPortalForm(false, true))
        assertFalse(WifiRecoveryPolicy.maySubmitPortalForm(true, false))
        assertTrue(WifiRecoveryPolicy.maySubmitPortalForm(true, true))
    }
}
