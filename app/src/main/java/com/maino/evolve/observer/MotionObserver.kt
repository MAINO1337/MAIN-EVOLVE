package com.maino.evolve.observer

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.TriggerEvent
import android.hardware.TriggerEventListener
import android.os.SystemClock
import android.util.Log
import com.maino.evolve.data.EventRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * EVOLVE's opt-in motion observer built on Android SensorManager, adapting
 * Cue's MIT-licensed sensor-trigger approach to EVOLVE's bounded event lifecycle.
 * Uses the hardware one-shot significant-motion sensor and proximity + accelerometer
 * pickup heuristic. No GPS, polling, or screen-content capture.
 */
class MotionObserver(context: Context, private val repository: EventRepository) {
    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pending = Channel<MotionSignal>(capacity = 32)
    private val writer = scope.launch {
        for (signal in pending) {
            runCatching {
                repository.recordAt(signal.type, SOURCE, signal.summary, signal.attributes, signal.timestamp)
            }.onFailure { error ->
                Log.w(TAG, "Could not persist motion event type ${signal.type}.", error)
            }
        }
    }
    private val started = AtomicBoolean(false)
    private val pickupDetector = MotionPickupDetector()
    private var significantSensor: Sensor? = null
    private var significantArmed = false
    private var pickupRegistered = false

    private val significantListener = object : TriggerEventListener() {
        override fun onTrigger(event: TriggerEvent?) {
            if (!started.get()) return
            record("SIGNIFICANT_MOTION", "Hardware significant-motion sensor fired.", "sensor=significant_motion")
            armSignificantMotion()
        }
    }

    private val pickupListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val elapsed = SystemClock.elapsedRealtime()
            when (event.sensor.type) {
                Sensor.TYPE_PROXIMITY -> {
                    val distance = event.values.firstOrNull() ?: return
                    pickupDetector.onProximity(distance, event.sensor.maximumRange, elapsed)
                }
                Sensor.TYPE_ACCELEROMETER -> {
                    if (event.values.size < 3) return
                    if (pickupDetector.onAcceleration(event.values[0], event.values[1], event.values[2], elapsed)) {
                        record("DEVICE_PICKUP", "Proximity followed by a pickup-like acceleration change.", "sensors=proximity,accelerometer")
                    }
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    fun start() {
        if (!started.compareAndSet(false, true)) return
        val manager = sensorManager ?: run {
            started.set(false)
            return
        }
        significantSensor = manager.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION)
        armSignificantMotion()

        val accelerometer = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val proximity = manager.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        if (accelerometer != null && proximity != null) {
            val accelReady = runCatching {
                manager.registerListener(pickupListener, accelerometer, SensorManager.SENSOR_DELAY_NORMAL)
            }.getOrDefault(false)
            val proximityReady = runCatching {
                manager.registerListener(pickupListener, proximity, SensorManager.SENSOR_DELAY_NORMAL)
            }.getOrDefault(false)
            pickupRegistered = accelReady && proximityReady
            if (!pickupRegistered) {
                manager.unregisterListener(pickupListener)
                pickupDetector.reset()
            }
        }
    }

    fun stop() {
        if (!started.compareAndSet(true, false)) return
        significantSensor?.let { sensor ->
            if (significantArmed) runCatching { sensorManager?.cancelTriggerSensor(significantListener, sensor) }
        }
        significantArmed = false
        if (pickupRegistered) runCatching { sensorManager?.unregisterListener(pickupListener) }
        pickupRegistered = false
        pickupDetector.reset()
    }

    /** Stops sensor callbacks, drains queued events in order, then releases the writer. */
    fun close() {
        stop()
        pending.close()
        writer.invokeOnCompletion { scope.cancel() }
    }

    private fun armSignificantMotion() {
        val sensor = significantSensor ?: return
        if (!started.get()) return
        significantArmed = runCatching {
            sensorManager?.requestTriggerSensor(significantListener, sensor) == true
        }.getOrDefault(false)
    }

    private fun record(type: String, summary: String, attributes: String = "") {
        val result = pending.trySend(MotionSignal(type, summary, attributes, System.currentTimeMillis()))
        if (result.isFailure) Log.w(TAG, "Motion event queue unavailable; dropping event type $type.")
    }

    private data class MotionSignal(
        val type: String,
        val summary: String,
        val attributes: String,
        val timestamp: Long
    )

    companion object {
        private const val TAG = "MotionObserver"
        private const val SOURCE = "AndroidMotionObserver"
    }
}
