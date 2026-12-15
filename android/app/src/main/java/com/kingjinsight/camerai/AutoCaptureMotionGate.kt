package com.kingjinsight.camerai

import kotlin.math.acos

/**
 * Requires uninterrupted low angular velocity for the complete auto-capture hold.
 * Sensor samples must remain fresh; missing sensors or a sample gap fail closed.
 */
internal class AutoCaptureMotionGate(
    private val thresholdRadS: Float = CALM_RAD_S,
    private val maxSampleAgeMs: Long = MAX_SAMPLE_AGE_MS,
) {
    private var available = false
    private var calmSinceMs = -1L
    private var lastSampleMs = -1L

    @Synchronized
    fun setAvailable(value: Boolean) {
        available = value
        calmSinceMs = -1L
        lastSampleMs = -1L
    }

    @Synchronized
    fun addSample(speedRadS: Float, timestampMs: Long) {
        if (!available) return
        if (lastSampleMs >= 0L && timestampMs - lastSampleMs > maxSampleAgeMs) {
            calmSinceMs = -1L
        }
        lastSampleMs = timestampMs
        if (speedRadS.isFinite() && speedRadS < thresholdRadS) {
            if (calmSinceMs < 0L) calmSinceMs = timestampMs
        } else {
            calmSinceMs = -1L
        }
    }

    @Synchronized
    fun canCapture(nowMs: Long, requiredHoldMs: Long): Boolean =
        available && calmSinceMs >= 0L && lastSampleMs >= 0L &&
            nowMs - lastSampleMs in 0L..maxSampleAgeMs &&
            nowMs - calmSinceMs >= requiredHoldMs

    companion object {
        const val CALM_RAD_S = 0.07f
        const val MAX_SAMPLE_AGE_MS = 250L

        /** Angular speed between two Android rotation matrices, in radians per second. */
        fun rotationSpeed(previous: FloatArray, current: FloatArray, elapsedMs: Long): Float {
            require(previous.size >= 9 && current.size >= 9 && elapsedMs > 0L)
            var dot = 0f
            for (i in 0 until 9) dot += previous[i] * current[i]
            val cosine = ((dot - 1f) / 2f).coerceIn(-1f, 1f)
            return (acos(cosine) / (elapsedMs / 1000f))
        }
    }
}
