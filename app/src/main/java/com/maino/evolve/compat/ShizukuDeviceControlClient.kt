package com.maino.evolve.compat

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.IBinder
import com.maino.evolve.IDeviceControlService
import com.maino.evolve.privileged.DeviceControlUserService
import com.maino.evolve.terminal.ShizukuState
import com.maino.evolve.terminal.ShizukuTerminal
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import rikka.shizuku.Shizuku
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Binds EVOLVE's own AIDL UserService; no manually installed Rish files are required. */
class ShizukuDeviceControlClient(context: Context) {
    private val appContext = context.applicationContext
    private val mutex = Mutex()
    @Volatile private var remote: IDeviceControlService? = null
    @Volatile private var connection: ServiceConnection? = null
    private val args by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(appContext, DeviceControlUserService::class.java)
        ).daemon(false).processNameSuffix("evolve_device_control").version(1)
    }

    private fun clearBinding(expected: ServiceConnection) {
        synchronized(this) {
            if (connection === expected) {
                connection = null
                remote = null
            }
        }
        // Release this process's callback without killing the package-scoped
        // UserService. Killing it on every engine close forces an immediate
        // Binder-death callback while a new client may be registering a binding.
        // That races Shizuku API 13.1.5's process-wide connection-cache cleanup.
        // daemon(false) still lets Shizuku stop the service with the app process.
        runCatching { Shizuku.unbindUserService(args, expected, false) }
    }

    private fun forgetDeadBinding(expected: ServiceConnection) {
        synchronized(this) {
            if (connection === expected) {
                connection = null
                remote = null
            }
        }
        // Shizuku's Binder-death handler clears its listener set and cache after
        // this callback returns. Do not re-enter unbindUserService from that path.
    }

    suspend fun service(): IDeviceControlService = mutex.withLock {
        remote?.let { return@withLock it }
        check(ShizukuTerminal().state() == ShizukuState.READY) {
            "Shizuku must be running and MAINO EVOLVE must be authorised."
        }
        withTimeout(15_000) {
            suspendCancellableCoroutine { continuation ->
                val serviceConnection = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                        val service = binder?.let { IDeviceControlService.Stub.asInterface(it) }
                        if (!continuation.isActive || service == null) {
                            clearBinding(this)
                            if (continuation.isActive) continuation.resumeWithException(
                                IllegalStateException("Shizuku returned an invalid UserService binder.")
                            )
                            return
                        }
                        synchronized(this@ShizukuDeviceControlClient) {
                            if (connection !== this) {
                                clearBinding(this)
                                return
                            }
                            remote = service
                        }
                        continuation.resume(service)
                    }

                    override fun onServiceDisconnected(name: ComponentName?) {
                        forgetDeadBinding(this)
                        if (continuation.isActive) continuation.resumeWithException(
                            IllegalStateException("Shizuku UserService Binder disconnected before binding completed.")
                        )
                    }

                    override fun onBindingDied(name: ComponentName?) {
                        forgetDeadBinding(this)
                        if (continuation.isActive) continuation.resumeWithException(
                            IllegalStateException("Shizuku UserService binding died before completion.")
                        )
                    }

                    override fun onNullBinding(name: ComponentName?) {
                        clearBinding(this)
                        if (continuation.isActive) continuation.resumeWithException(
                            IllegalStateException("Shizuku returned an empty UserService binding.")
                        )
                    }
                }
                synchronized(this@ShizukuDeviceControlClient) {
                    connection = serviceConnection
                    remote = null
                }
                try {
                    Shizuku.bindUserService(args, serviceConnection)
                } catch (error: Exception) {
                    clearBinding(serviceConnection)
                    if (continuation.isActive) continuation.resumeWithException(error)
                }
                continuation.invokeOnCancellation {
                    clearBinding(serviceConnection)
                }
            }
        }
    }

    fun close() {
        val current = synchronized(this) {
            val existing = connection
            connection = null
            remote = null
            existing
        } ?: return
        // Detach this client only; the non-daemon service is scoped to this app
        // process and is stopped automatically when that process exits.
        runCatching { Shizuku.unbindUserService(args, current, false) }
    }
}
