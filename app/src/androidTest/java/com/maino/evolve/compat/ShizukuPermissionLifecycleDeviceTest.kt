package com.maino.evolve.compat

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.maino.evolve.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/** Host ADB drives real Manager taps; instrumentation only checks EVOLVE behavior. */
@RunWith(AndroidJUnit4::class)
class ShizukuPermissionLifecycleDeviceTest {
    companion object {
        private const val APP_PACKAGE = "com.maino.evolve"
        private const val API_PERMISSION = "moe.shizuku.manager.permission.API_V23"
        private const val PREFS = "shizuku_lifecycle_ci"
        private const val UI_TIMEOUT_MS = 20_000L
        private const val PROCESS_TIMEOUT_MS = 30_000L
    }

    @Test
    fun freshProcessFallsBackWithoutPrivilege() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val args = InstrumentationRegistry.getArguments()
        val oldAppPid = args.getString("expectedOldAppPid")?.toIntOrNull() ?: -1
        val expectedServerPid = args.getString("expectedServerPid")?.toIntOrNull() ?: -1
        assertTrue("Host must supply the pre-revocation EVOLVE PID.", oldAppPid > 0)
        assertTrue("Host must supply the stable Shizuku server PID.", expectedServerPid > 0)
        assertEquals(PackageManager.PERMISSION_DENIED, packagePermission(context))
        assertEquals(expectedServerPid, readPid("shizuku_server"))
        val dashboard = launchMainActivity(instrumentation, context)
        val freshAppPid = waitForPid(APP_PACKAGE)
        assertTrue("Fresh EVOLVE process was not started.", freshAppPid > 0)
        assertNotEquals("EVOLVE must restart with a new PID after Manager force-stop.", oldAppPid, freshAppPid)
        assertEquals(PackageManager.PERMISSION_DENIED, packagePermission(context))
        assertTrue("Fresh EVOLVE process did not enter PERMISSION_REQUIRED.", waitForAppState(context, "PERMISSION_REQUIRED", freshAppPid))
        val device = UiDevice.getInstance(instrumentation)
        assertNotNull("The app must expose its user-mediated AUTHORISE fallback.", device.wait(Until.findObject(By.text("AUTHORISE")), UI_TIMEOUT_MS))
        assertEquals(expectedServerPid, readPid("shizuku_server"))
        android.util.Log.i("EvolveShizukuLifecycle", "FRESH_PROCESS_FALLBACK_CONFIRMED oldAppPid=" + oldAppPid + " newAppPid=" + freshAppPid + " permission=denied serverPid=" + expectedServerPid)
        dashboard.finish()
    }

    @Test
    fun productionBinderRecoversAfterOfficialManagerRegrant() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val expectedServerPid = InstrumentationRegistry.getArguments().getString("expectedServerPid")?.toIntOrNull() ?: -1
        assertTrue("Host must supply the stable Shizuku server PID.", expectedServerPid > 0)
        assertEquals(PackageManager.PERMISSION_GRANTED, packagePermission(context))
        assertEquals(expectedServerPid, readPid("shizuku_server"))
        val dashboard = launchMainActivity(instrumentation, context)
        val appPid = waitForPid(APP_PACKAGE)
        assertTrue("Production EVOLVE process was not started after re-grant.", appPid > 0)
        assertTrue("EVOLVE did not return to READY after official Manager re-grant.", waitForAppState(context, "READY", appPid))
        assertTrue("Production UserService Binder did not recover with ADB-shell UID 2000.", waitForServiceUid(context, appPid, 2000))
        assertEquals(PackageManager.PERMISSION_GRANTED, packagePermission(context))
        assertEquals(expectedServerPid, readPid("shizuku_server"))
        android.util.Log.i("EvolveShizukuLifecycle", "OFFICIAL_MANAGER_REGRANT_CONFIRMED appPid=" + appPid + " serverPid=" + expectedServerPid + " uid=2000 permission=granted")
        dashboard.finish()
    }

    private fun launchMainActivity(instrumentation: android.app.Instrumentation, context: android.content.Context): Activity =
        instrumentation.startActivitySync(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))

    private fun packagePermission(context: android.content.Context): Int =
        context.packageManager.checkPermission(API_PERMISSION, APP_PACKAGE)

    private fun waitForAppState(context: android.content.Context, expected: String, appPid: Int): Boolean {
        val prefs = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(PROCESS_TIMEOUT_MS)
        while (System.nanoTime() < deadline) {
            if (prefs.getString("app_state", null) == expected && prefs.getInt("app_pid", -1) == appPid && prefs.getInt("app_uid", -1) == context.applicationInfo.uid) return true
            Thread.sleep(200)
        }
        return prefs.getString("app_state", null) == expected && prefs.getInt("app_pid", -1) == appPid && prefs.getInt("app_uid", -1) == context.applicationInfo.uid
    }

    private fun waitForServiceUid(context: android.content.Context, appPid: Int, expectedUid: Int): Boolean {
        val prefs = context.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(PROCESS_TIMEOUT_MS)
        while (System.nanoTime() < deadline) {
            if (prefs.getInt("service_uid", -1) == expectedUid && prefs.getInt("service_app_pid", -1) == appPid) return true
            Thread.sleep(200)
        }
        return prefs.getInt("service_uid", -1) == expectedUid && prefs.getInt("service_app_pid", -1) == appPid
    }

    private fun readPid(process: String): Int {
        val output = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation()).executeShellCommand("pidof " + process)
        return output.trim().split(Regex("\\s+")).firstOrNull()?.toIntOrNull() ?: -1
    }

    private fun waitForPid(process: String): Int {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(PROCESS_TIMEOUT_MS)
        var pid = readPid(process)
        while (pid <= 0 && System.nanoTime() < deadline) {
            Thread.sleep(200)
            pid = readPid(process)
        }
        return pid
    }
}
