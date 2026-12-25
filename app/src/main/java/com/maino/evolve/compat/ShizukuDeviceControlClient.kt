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

    suspend fun service(): IDeviceControlService = mutex.withLock {
        remote?.let { return@withLock it }
        check(ShizukuTerminal().state() == ShizukuState.READY) {
            "Shizuku must be running and MAINO EVOLVE must be authorised."
        }
        withTimeout(15_000) {
            suspendCancellableCoroutine { continuation ->
                val serviceConnection = object : ServiceConnection {
                    override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                        val service = IDeviceControlService.Stub.asInterface(binder)
                        remote = service
                        connection = this
                        if (continuation.isActive) continuation.resume(service)
                    }

                    override fun onServiceDisconnected(name: ComponentName?) {
                        remote = null
                    }

                    override fun onBindingDied(name: ComponentName?) {
                        remote = null
                    }

                    override fun onNullBinding(name: ComponentName?) {
                        remote = null
                        if (continuation.isActive) continuation.resumeWithException(
                            IllegalStateException("Shizuku returned an empty UserService binding.")
                        )
                    }
                }
                connection = serviceConnection
                try {
                    Shizuku.bindUserService(args, serviceConnection)
                } catch (error: Throwable) {
                    connection = null
                    if (continuation.isActive) continuation.resumeWithException(error)
                }
                continuation.invokeOnCancellation {
                    runCatching { Shizuku.unbindUserService(args, serviceConnection, false) }
                    if (connection === serviceConnection) connection = null
                }
            }
        }
    }

    fun close() {
        val current = connection ?: return
        connection = null
        remote = null
        runCatching { Shizuku.unbindUserService(args, current, false) }
    }
}
