package com.maino.evolve.compat

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.maino.evolve.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/**
 * Exercises Shizuku permission lifecycle in the real EVOLVE application process.
 *
 * The instrumentation APK has a separate UID from com.maino.evolve. Authorization
 * assertions query PackageManager for APP_PACKAGE and drive MainActivity's own
 * AUTHORISE / CHECK AGAIN controls. Manager revocation must stop only the EVOLVE
 * process; the instrumentation runner and Shizuku shell server survive so a fresh
 * EVOLVE process can prove fallback and recovery.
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
        private const val PREF_APP_PID = "app_pid_before_revoke"
        private const val PREF_SERVER_PID = "server_pid_before_revoke"
        private const val UI_TIMEOUT_MS = 20_000L
        private const val PROCESS_TIMEOUT_MS = 30_000L
    }

    @Test
    fun revokeAuthorizationThroughOfficialManagerUi() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val device = UiDevice.getInstance(instrumentation)

        val appInfo = context.packageManager.getApplicationInfo(APP_PACKAGE, PackageManager.GET_META_DATA)
        assertTrue(
            "EVOLVE must declare Shizuku V3 support so Manager can list and manage this package.",
            appInfo.metaData?.getBoolean("moe.shizuku.client.V3_SUPPORT") == true
        )
        val packageInfo = context.packageManager.getPackageInfo(APP_PACKAGE, PackageManager.GET_PERMISSIONS)
        assertTrue(
            "EVOLVE must request Shizuku API_V23 so Manager can discover this package.",
            packageInfo.requestedPermissions?.contains(API_PERMISSION) == true
        )

        val dashboard = launchMainActivity(instrumentation, context)
        val appPid = waitForPid(device, APP_PACKAGE)
        authorizeProductionAppThroughItsOwnUi(device, context, appPid)
        val serverPid = readPid(device, "shizuku_server")
        assertTrue("EVOLVE process did not remain alive after authorization.", appPid > 0)
        assertTrue("Shizuku shell server is not running.", serverPid > 0)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt(PREF_APP_PID, appPid)
            .putInt(PREF_SERVER_PID, serverPid)
            .commit()

        Log.i(TAG, "PRODUCTION_APP_GRANTED appPid=$appPid serverPid=$serverPid permission=granted")
        openManagerApplicationList(device)
        val appPackageRow = findText(device, APP_PACKAGE)
        assertNotNull(
            "MAINO EVOLVE was not listed in Shizuku Manager's Application management screen.",
            appPackageRow
        )

        // The official Manager click handler revokes API_V23 and force-stops
        // the actual EVOLVE application UID. The instrumentation UID is separate.
        Log.i(TAG, "REVOCATION_UI_TAP package=$APP_PACKAGE appPid=$appPid")
        // Manager revocation force-stops the target package. Android also
        // terminates this instrumentation invocation; the host script then
        // verifies grant=false, app PID absent, and the server PID unchanged.
        appPackageRow!!.click()
        Log.i(TAG, "REVOCATION_TAP_RETURNED package=$APP_PACKAGE")
    }

    @Test
    fun freshProcessFallsBackWithoutPrivilegeAndRegrantRestoresProductionBinder() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val device = UiDevice.getInstance(instrumentation)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val oldAppPid = prefs.getInt(PREF_APP_PID, -1)
        val oldServerPid = prefs.getInt(PREF_SERVER_PID, -1)

        assertTrue("Missing pre-revocation EVOLVE process evidence.", oldAppPid > 0)
        assertTrue("Missing pre-revocation Shizuku server evidence.", oldServerPid > 0)
        assertEquals(
            "Fresh instrumentation process must observe EVOLVE permission revoked.",
            PackageManager.PERMISSION_DENIED,
            packagePermission(context)
        )

        val dashboard = launchMainActivity(instrumentation, context)
        val newAppPid = waitForPid(device, APP_PACKAGE)
        assertTrue("Fresh EVOLVE process was not started.", newAppPid > 0)
        assertNotEquals(
            "EVOLVE must start a new application process after Manager revocation.",
            oldAppPid,
            newAppPid
        )
        assertEquals(
            "Fresh EVOLVE process must remain unprivileged before re-grant.",
            PackageManager.PERMISSION_DENIED,
            packagePermission(context)
        )
        assertTrue(
            "Fresh EVOLVE process did not report its Shizuku permission-required fallback.",
            waitForAppState(context, "PERMISSION_REQUIRED", newAppPid)
        )
        assertNotNull(
            "The app must expose its user-mediated AUTHORISE fallback after revocation.",
            findText(device, "AUTHORISE")
        )
        assertEquals(
            "Shizuku shell server must survive while EVOLVE is unprivileged.",
            oldServerPid,
            readPid(device, "shizuku_server")
        )
        Log.i(TAG, "FRESH_PROCESS_FALLBACK_CONFIRMED oldAppPid=$oldAppPid newAppPid=$newAppPid permission=denied serverPid=$oldServerPid")

        regrantProductionAppThroughManagerUi(device, context)
        assertEquals(
            "Official Manager re-grant was not reflected by PackageManager.",
            PackageManager.PERMISSION_GRANTED,
            packagePermission(context)
        )

        launchMainActivity(instrumentation, context)
        val ready = waitForText(device, By.text("SHIZUKU: READY"), PROCESS_TIMEOUT_MS)
        if (ready == null) {
            findText(device, "CHECK AGAIN")?.click()
        }
        val restoredAppPid = waitForPid(device, APP_PACKAGE)
        assertTrue(
            "Production EVOLVE process did not report READY after Manager re-grant.",
            waitForAppState(context, "READY", restoredAppPid)
        )
        assertTrue(
            "Production UserService Binder did not recover with ADB-shell UID 2000.",
            waitForServiceUid(context, restoredAppPid, 2000)
        )
        assertEquals(
            "Manager re-grant must leave the production app package authorized.",
            PackageManager.PERMISSION_GRANTED,
            packagePermission(context)
        )
        assertEquals(
            "Shizuku server PID must remain stable across revocation and re-grant.",
            oldServerPid,
            readPid(device, "shizuku_server")
        )
        assertTrue("EVOLVE process disappeared after re-grant.", restoredAppPid > 0)
        prefs.edit().remove(PREF_APP_PID).remove(PREF_SERVER_PID).commit()
        Log.i(TAG, "OFFICIAL_MANAGER_REGRANT_CONFIRMED appPid=$restoredAppPid serverPid=$oldServerPid uid=2000 permission=granted")
        dashboard.finish()
    }

    private fun authorizeProductionAppThroughItsOwnUi(device: UiDevice, context: Context, appPid: Int) {
        if (packagePermission(context) != PackageManager.PERMISSION_GRANTED) {
            assertTrue(
                "MainActivity did not report Shizuku permission required after Binder delivery.",
                waitForAppState(context, "PERMISSION_REQUIRED", appPid)
            )
            val authorize = findText(device, "AUTHORISE")
            assertNotNull("MainActivity did not expose its AUTHORISE control.", authorize)
            authorize!!.click()

            val allow = device.wait(Until.findObject(By.res("android:id/button1")), UI_TIMEOUT_MS)
            assertNotNull("Shizuku Manager's real permission confirmation UI did not appear.", allow)
            assertTrue(
                "Shizuku positive-action label was unexpected: ${allow?.text}",
                allow!!.text.contains("allow", ignoreCase = true)
            )
            allow.click()
        }

        assertTrue(
            "Shizuku Manager did not grant API_V23 to the production EVOLVE package.",
            waitForPackagePermission(context, PackageManager.PERMISSION_GRANTED)
        )
        assertTrue(
            "Production EVOLVE process did not report Shizuku READY after authorization.",
            waitForAppState(context, "READY", appPid)
        )
        assertTrue(
            "Production UserService did not report shell UID 2000 after initial authorization.",
            waitForServiceUid(context, appPid, 2000)
        )
    }

    private fun regrantProductionAppThroughManagerUi(device: UiDevice, context: Context) {
        openManagerApplicationList(device)
        val row = findText(device, APP_PACKAGE)
        assertNotNull("MAINO EVOLVE is missing from Manager's app list during re-grant.", row)
        row!!.click()
        assertTrue(
            "Tapping MAINO EVOLVE in Shizuku Manager did not restore the PackageManager API_V23 grant.",
            waitForPackagePermission(context, PackageManager.PERMISSION_GRANTED)
        )
        device.pressBack()
        device.pressBack()
    }

    private fun launchMainActivity(instrumentation: Instrumentation, context: Context): Activity =
        instrumentation.startActivitySync(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        )

    private fun openManagerApplicationList(device: UiDevice) {
        val stopped = device.executeShellCommand("am force-stop $MANAGER_PACKAGE")
        Log.i(TAG, "MANAGER_UI_FORCE_STOP=$stopped")
        device.executeShellCommand("monkey -p $MANAGER_PACKAGE -c android.intent.category.LAUNCHER 1")
        val managementEntry = findText(device, "Tap to manage authorized apps")
        assertNotNull("Shizuku Manager home did not expose its authorized-apps entry.", managementEntry)
        managementEntry!!.click()
        assertNotNull(
            "Shizuku Manager application list did not contain $APP_PACKAGE.",
            findText(device, APP_PACKAGE)
        )
    }

    private fun findText(device: UiDevice, value: String): UiObject2? =
        waitForText(device, By.text(value), UI_TIMEOUT_MS)

    private fun waitForText(device: UiDevice, selector: BySelector, timeoutMs: Long): UiObject2? {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (System.nanoTime() < deadline) {
            device.findObject(selector)?.let { return it }
            val width = device.displayWidth
            val height = device.displayHeight
            device.swipe(width / 2, height * 4 / 5, width / 2, height / 3, 18)
            Thread.sleep(200)
        }
        return device.findObject(selector)
    }

    private fun waitForAppState(context: Context, expected: String, appPid: Int): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(PROCESS_TIMEOUT_MS)
        while (System.nanoTime() < deadline) {
            if (prefs.getString("app_state", null) == expected &&
                prefs.getInt("app_pid", -1) == appPid &&
                prefs.getInt("app_uid", -1) == context.applicationInfo.uid
            ) return true
            Thread.sleep(200)
        }
        return prefs.getString("app_state", null) == expected &&
            prefs.getInt("app_pid", -1) == appPid &&
            prefs.getInt("app_uid", -1) == context.applicationInfo.uid
    }

    private fun waitForServiceUid(context: Context, appPid: Int, expectedUid: Int): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(PROCESS_TIMEOUT_MS)
        while (System.nanoTime() < deadline) {
            if (prefs.getInt("service_uid", -1) == expectedUid &&
                prefs.getInt("service_app_pid", -1) == appPid
            ) return true
            Thread.sleep(200)
        }
        return prefs.getInt("service_uid", -1) == expectedUid &&
            prefs.getInt("service_app_pid", -1) == appPid
    }

    private fun packagePermission(context: Context): Int =
        context.packageManager.checkPermission(API_PERMISSION, APP_PACKAGE)

    private fun waitForPackagePermission(context: Context, expected: Int): Boolean {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(PROCESS_TIMEOUT_MS)
        while (packagePermission(context) != expected && System.nanoTime() < deadline) Thread.sleep(200)
        return packagePermission(context) == expected
    }

    private fun readPid(device: UiDevice, process: String): Int =
        device.executeShellCommand("pidof $process")
            .trim()
            .split(Regex("\\s+"))
            .firstOrNull()
            ?.toIntOrNull() ?: -1

    private fun waitForPid(device: UiDevice, process: String): Int {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(PROCESS_TIMEOUT_MS)
        var pid = readPid(device, process)
        while (pid <= 0 && System.nanoTime() < deadline) {
            Thread.sleep(200)
            pid = readPid(device, process)
        }
        return pid
    }

    private fun waitForProcessStopped(device: UiDevice, process: String): Boolean {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(PROCESS_TIMEOUT_MS)
        while (readPid(device, process) > 0 && System.nanoTime() < deadline) Thread.sleep(200)
        return readPid(device, process) <= 0
    }
}
