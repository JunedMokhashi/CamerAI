package com.kingjinsight.camerai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class AutoCaptureMotionGateTest {
    @Test
    fun requiresFullCalmHoldBeforeCapture() {
        val gate = AutoCaptureMotionGate()
        gate.setAvailable(true)
        gate.addSample(0.02f, 100L)
        gate.addSample(0.03f, 300L)
        gate.addSample(0.01f, 500L)
        gate.addSample(0.02f, 700L)
        gate.addSample(0.01f, 800L)
        assertFalse(gate.canCapture(899L, 800L))
        gate.addSample(0.01f, 900L)
        assertTrue(gate.canCapture(900L, 800L))
    }

    @Test
    fun anyShakeResetsTheEntireCalmWindow() {
        val gate = AutoCaptureMotionGate()
        gate.setAvailable(true)
        gate.addSample(0.01f, 0L)
        gate.addSample(0.08f, 700L)
        gate.addSample(0.01f, 710L)
        gate.addSample(0.01f, 900L)
        gate.addSample(0.01f, 1100L)
        gate.addSample(0.01f, 1300L)
        assertFalse(gate.canCapture(1509L, 800L))
        gate.addSample(0.01f, 1510L)
        assertTrue(gate.canCapture(1510L, 800L))
    }

    @Test
    fun rejectsThresholdBoundaryAndStaleSensorSamples() {
        val gate = AutoCaptureMotionGate()
        gate.setAvailable(true)
        gate.addSample(0.07f, 0L)
        assertFalse(gate.canCapture(100L, 800L))
        gate.addSample(0.01f, 1000L)
        assertFalse(gate.canCapture(1300L, 800L))
        gate.addSample(0.01f, 1200L)
        gate.addSample(0.01f, 1400L)
        gate.addSample(0.01f, 1600L)
        gate.addSample(0.01f, 1800L)
        assertTrue(gate.canCapture(1800L, 800L))
    }

    @Test
    fun unavailableSensorsNeverPermitAutomaticCapture() {
        val gate = AutoCaptureMotionGate()
        gate.setAvailable(false)
        gate.addSample(0f, 0L)
        assertFalse(gate.canCapture(10_000L, 800L))
    }

    @Test
    fun rotationVectorFallbackMeasuresAngularSpeed() {
        val angle = 0.1f
        val c = cos(angle)
        val s = sin(angle)
        val previous = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        val current = floatArrayOf(c, 0f, -s, 0f, 1f, 0f, s, 0f, c)
        assertEquals(0.1f, AutoCaptureMotionGate.rotationSpeed(previous, current, 1000L), 1e-4f)
        assertEquals(0.2f, AutoCaptureMotionGate.rotationSpeed(previous, current, 500L), 1e-4f)
    }
}
