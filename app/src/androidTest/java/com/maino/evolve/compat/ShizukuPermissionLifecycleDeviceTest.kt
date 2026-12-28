package com.maino.evolve.compat

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Process
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.maino.evolve.MainActivity
import com.maino.evolve.terminal.ShizukuState
import com.maino.evolve.terminal.ShizukuTerminal
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import rikka.shizuku.Shizuku
import java.util.concurrent.TimeUnit

/**
 * End-to-end authorization lifecycle using Shizuku Manager's real app-management UI.
 *
 * Revocation deliberately force-stops the client process. CI therefore runs the
 * revoke test as an isolated instrumentation invocation, verifies the resulting
 * package permission and surviving server from the runner shell, then starts a
 * fresh instrumentation process for fallback and re-grant verification.
 *
 * No pm grant/revoke, direct Shizuku flag mutation, mocked Binder, or permission
 * state injection is used.
 */
@RunWith(AndroidJUnit4::class)
class ShizukuPermissionLifecycleDeviceTest {
    companion object {
        private const val TAG = "EvolveShizukuLifecycle"
        private const val MANAGER_PACKAGE = "moe.shizuku.privileged.api"
        private const val APP_PACKAGE = "com.maino.evolve"
        private const val API_PERMISSION = "moe.shizuku.manager.permission.API_V23"
        private const val PREFS = "shizuku_lifecycle_ci"
        private const val PREF_REVOKED_PROCESS = "process_before_revoke"
        private const val UI_TIMEOUT_MS = 20_000L
        private const val BINDER_TIMEOUT_MS = 30_000L
    }

    @Test
    fun revokeAuthorizationThroughOfficialManagerUi() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val appInfo = context.packageManager.getApplicationInfo(
            context.packageName,
            PackageManager.GET_META_DATA
        )
        assertTrue(
            "EVOLVE must declare Shizuku V3 support so Manager can list and manage this package.",
            appInfo.metaData?.getBoolean("moe.shizuku.client.V3_SUPPORT") == true
        )
        val packageInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS
        )
        assertTrue(
            "EVOLVE must request Shizuku API_V23 so Manager can discover this package.",
            packageInfo.requestedPermissions?.contains(API_PERMISSION) == true
        )
        awaitShizukuBinder()
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(API_PERMISSION) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.i(TAG, "PRE_REVOKE_PERMISSION_NOT_GRANTED; obtaining an explicit grant through Shizuku Manager UI")
            grantThroughOfficialManagerUi()
        }
        assertEquals(
            "Lifecycle test must begin with an explicitly granted Shizuku permission.",
            PackageManager.PERMISSION_GRANTED,
            Shizuku.checkSelfPermission()
        )
        assertEquals(
            "PackageManager must independently report the initial grant.",
            PackageManager.PERMISSION_GRANTED,
            context.checkSelfPermission(API_PERMISSION)
        )
        context.getSharedPreferences(PREFS, 0).edit()
            .putInt(PREF_REVOKED_PROCESS, Process.myPid())
            .commit()

        Log.i(TAG, "REVOCATION_UI_BEGIN pid=${Process.myPid()} binder=${Shizuku.pingBinder()}")
        openManagerApplicationList()
        val device = UiDevice.getInstance(instrumentation)
        val appPackageRow = device.wait(
            Until.findObject(By.text(APP_PACKAGE)),
            UI_TIMEOUT_MS
        )
        assertNotNull(
            "MAINO EVOLVE was not listed in Shizuku Manager's Application management screen.",
            appPackageRow
        )
        // AppViewHolder's official click handler calls AuthorizationManager.revoke().
        // Shizuku's server then revokes API_V23 and force-stops the client package.
        Log.i(TAG, "REVOCATION_UI_TAP package=$APP_PACKAGE")
        appPackageRow!!.click()
        // Do not perform assertions after this click: official Manager revocation
        // force-stops this process and terminates instrumentation.
    }

    @Test
    fun freshProcessFallsBackWithoutPrivilegeAndRegrantRestoresProductionBinder() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val prefs = context.getSharedPreferences(PREFS, 0)
        val oldPid = prefs.getInt(PREF_REVOKED_PROCESS, -1)
        assertTrue("Missing pre-revocation process evidence.", oldPid > 0)
        assertNotEquals(
            "Revocation must force-stop EVOLVE; this test must run in a fresh process.",
            oldPid,
            Process.myPid()
        )

        try {
            awaitShizukuBinder()
            assertEquals(
                "Fresh process must observe revoked Shizuku authorization.",
                PackageManager.PERMISSION_DENIED,
                Shizuku.checkSelfPermission()
            )
            assertEquals(
                "PackageManager must independently report the revoked API_V23 permission.",
                PackageManager.PERMISSION_DENIED,
                context.checkSelfPermission(API_PERMISSION)
            )
            assertEquals(ShizukuState.PERMISSION_REQUIRED, ShizukuTerminal().state())

            val restrictedEngine = AndroidCompatibilityEngine(context)
            try {
                val patch = restrictedEngine.activateRuntimePatchSession()
                assertTrue("A privilege patch must not activate after revocation.", !patch.active)
                assertEquals(RuntimePatchSessionState.WAITING_FOR_SHIZUKU.name, patch.status)
                val bindFailure = runCatching { restrictedEngine.runtimeInfo() }.exceptionOrNull()
                assertTrue(
                    "Privileged UserService binding must fail closed after revocation: $bindFailure",
                    bindFailure is IllegalStateException &&
                        bindFailure.message.orEmpty().contains("authorised", ignoreCase = true)
                )
            } finally {
                restrictedEngine.deactivateRuntimePatchSession()
                restrictedEngine.close()
            }

            // The ordinary app surface must remain launchable without Shizuku.
            val launch = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val dashboard: Activity = instrumentation.startActivitySync(launch)
            assertNotNull("Core dashboard did not launch without Shizuku.", dashboard)
            dashboard.finish()
            Log.i(TAG, "FRESH_PROCESS_FALLBACK_CONFIRMED oldPid=$oldPid newPid=${Process.myPid()} binder=true permission=denied")
        } finally {
            // Always restore the disposable emulator to its original authorized state.
            grantThroughOfficialManagerUi()
        }

        assertEquals(
            "Manager UI re-grant was not reflected by Shizuku's permission API.",
            PackageManager.PERMISSION_GRANTED,
            Shizuku.checkSelfPermission()
        )
        assertEquals(
            "Manager UI re-grant was not reflected by PackageManager.",
            PackageManager.PERMISSION_GRANTED,
            context.checkSelfPermission(API_PERMISSION)
        )
        assertEquals(ShizukuState.READY, ShizukuTerminal().state())

        val restoredEngine = AndroidCompatibilityEngine(context)
        try {
            val info = restoredEngine.runtimeInfo()
            assertEquals("Re-granted UserService must run as ADB shell.", 2000, info.uid)
            assertEquals(android.os.Build.VERSION.SDK_INT, info.sdk)
            assertTrue(info.selinuxContext.isNotBlank())
        } finally {
            restoredEngine.close()
            prefs.edit().remove(PREF_REVOKED_PROCESS).commit()
        }
        Log.i(TAG, "OFFICIAL_MANAGER_REGRANT_CONFIRMED uid=2000 binder=true permission=granted")
        Unit
    }

    private fun awaitShizukuBinder() {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(BINDER_TIMEOUT_MS)
        while (!Shizuku.pingBinder() && System.nanoTime() < deadline) {
            Thread.sleep(200)
        }
        assertTrue(
            "Shizuku server Binder was not delivered to the EVOLVE process within ${BINDER_TIMEOUT_MS}ms.",
            Shizuku.pingBinder()
        )
    }

    private fun grantThroughOfficialManagerUi() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val needsGrant = Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(API_PERMISSION) != PackageManager.PERMISSION_GRANTED
        if (needsGrant) {
            openManagerApplicationList()
            val row = device.wait(Until.findObject(By.text(APP_PACKAGE)), UI_TIMEOUT_MS)
            assertNotNull("MAINO EVOLVE is missing from Manager's app list during grant.", row)
            row!!.click()
        }

        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
        while ((Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED ||
                context.checkSelfPermission(API_PERMISSION) != PackageManager.PERMISSION_GRANTED) &&
            System.nanoTime() < deadline
        ) {
            Thread.sleep(200)
        }
        assertEquals(
            "Tapping MAINO EVOLVE in Shizuku Manager did not restore Shizuku authorization.",
            PackageManager.PERMISSION_GRANTED,
            Shizuku.checkSelfPermission()
        )
        assertEquals(
            "Shizuku Manager did not restore the PackageManager API_V23 grant.",
            PackageManager.PERMISSION_GRANTED,
            context.checkSelfPermission(API_PERMISSION)
        )
        device.pressBack()
    }

    private fun openManagerApplicationList() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        // Manager is launched once during Shizuku server setup, before Gradle
        // installs EVOLVE. Restart only the Manager UI process so its package
        // list is queried after EVOLVE is installed; the shell server is separate.
        val stopped = device.executeShellCommand("am force-stop $MANAGER_PACKAGE")
        Log.i(TAG, "MANAGER_UI_FORCE_STOP=$stopped")
        device.executeShellCommand(
            "monkey -p $MANAGER_PACKAGE -c android.intent.category.LAUNCHER 1"
        )
        // v13.6.0 home exposes the application list through this exact card action.
        val managementEntry = device.wait(
            Until.findObject(By.text("Tap to manage authorized apps")),
            UI_TIMEOUT_MS
        )
        if (managementEntry == null) {
            val visibleText = device.findObjects(By.clazz("android.widget.TextView"))
                .mapNotNull { it.text?.toString() }
                .distinct()
                .joinToString(" | ")
            throw AssertionError(
                "Shizuku Manager home did not expose its authorized-apps entry. " +
                    "foreground=${device.currentPackageName}; visibleText=$visibleText"
            )
        }
        managementEntry.click()

        val appRow = device.wait(
            Until.findObject(By.text(APP_PACKAGE)),
            UI_TIMEOUT_MS
        )
        if (appRow == null) {
            val visibleText = device.findObjects(By.clazz("android.widget.TextView"))
                .mapNotNull { it.text?.toString() }
                .distinct()
                .joinToString(" | ")
            throw AssertionError(
                "Shizuku Manager application list did not contain $APP_PACKAGE. " +
                    "foreground=${device.currentPackageName}; visibleText=$visibleText"
            )
        }
    }
}
