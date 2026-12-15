package com.kingjinsight.camerai

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.sqrt

/** Device orientation, lenient target-lock stability, and strict auto-capture motion gating. */
class MotionTracker(context: Context, private val onRotation: () -> Unit) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val matrix = FloatArray(9)
    private val autoCaptureGate = AutoCaptureMotionGate()
    private var previousRotation: FloatArray? = null
    private var previousRotationTimeMs = 0L

    @Volatile
    var rotation = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        private set

    @Volatile
    private var angularSpeed = 0f

    @Volatile
    private var hasGyroscope = false

    /** Existing, deliberately lenient threshold used only for target locking. */
    val steady get() = angularSpeed < STEADY_RAD_S

    fun isAutoCaptureCalm(requiredHoldMs: Long): Boolean =
        autoCaptureGate.canCapture(android.os.SystemClock.elapsedRealtime(), requiredHoldMs)

    fun start() {
        stop()
        val rotationSensor = sensors.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: sensors.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        val gyroStarted = sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let {
            sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        } ?: false
        val rotationStarted = rotationSensor?.let {
            sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        } ?: false
        hasGyroscope = gyroStarted
        previousRotation = null
        previousRotationTimeMs = 0L
        autoCaptureGate.setAvailable(gyroStarted || rotationStarted)
    }

    fun stop() {
        sensors.unregisterListener(this)
        hasGyroscope = false
        previousRotation = null
        previousRotationTimeMs = 0L
        autoCaptureGate.setAvailable(false)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val timestampMs = event.timestamp / 1_000_000L
        when (event.sensor.type) {
            Sensor.TYPE_GYROSCOPE -> {
                val (x, y, z) = event.values
                val speed = sqrt(x * x + y * y + z * z)
                // Keep the original smoothed value and threshold for target locking.
                angularSpeed = 0.8f * angularSpeed + 0.2f * speed
                autoCaptureGate.addSample(speed, timestampMs)
            }
            else -> {
                SensorManager.getRotationMatrixFromVector(matrix, event.values)
                val current = matrix.copyOf()
                if (!hasGyroscope) {
                    val previous = previousRotation
                    if (previous != null && previousRotationTimeMs > 0L) {
                        val elapsedMs = timestampMs - previousRotationTimeMs
                        if (elapsedMs > 0L) {
                            val speed = AutoCaptureMotionGate.rotationSpeed(previous, current, elapsedMs)
                            autoCaptureGate.addSample(speed, timestampMs)
                        }
                    }
                }
                previousRotation = current
                previousRotationTimeMs = timestampMs
                rotation = current
                onRotation()
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

    private companion object {
        const val STEADY_RAD_S = 0.15f
    }
}
