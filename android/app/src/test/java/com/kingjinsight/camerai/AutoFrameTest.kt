package com.kingjinsight.camerai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoFrameTest {
    private val identity = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

    private fun locked(box: Box, engine: GuidanceEngine = GuidanceEngine(Lens.DEFAULT)) = engine.apply {
        val s = Suggestion(box, gain = 1f, cameraZoom = 1f, rotation = identity, steady = true)
        repeat(GuidanceEngine.LOCK_FRAMES) { onSuggestion(s) }
    }

    private val centred = Box(0.5f, 0.5f, 0.5f, 0.5f)

    @Test
    fun expandsThenZoomsThenFades() {
        val auto = AutoFrame()
        auto.start(1f, 2f, 0)
        assertNull(auto.step(0)!!.zoom)
        assertEquals(0f, auto.step(0)!!.expand, 1e-6f)
        var last = 1f
        var t = AutoFrame.EXPAND_MS
        var step = auto.step(t)!!
        while (!step.done) {
            val zoom = step.zoom!!
            assertTrue(zoom >= last - 1e-4f && zoom <= 2f + 1e-4f)
            last = zoom
            t += 16
            step = auto.step(t)!!
        }
        assertEquals(2f, step.zoom!!, 1e-4f)
        assertEquals(0f, step.border, 1e-6f)
        assertFalse(auto.running)
        assertNull(auto.step(t + 16))
    }

    @Test
    fun cancelStopsAllZooming() {
        val auto = AutoFrame()
        auto.start(1f, 2f, 0)
        assertNotNull(auto.step(AutoFrame.EXPAND_MS + 100))
        auto.cancel()
        assertNull(auto.step(AutoFrame.EXPAND_MS + 200))
    }

    @Test
    fun startsOnlyWhenCentredAndSteady() {
        val engine = locked(centred)
        assertNull(engine.update(1f, 1f, identity, steady = false, nowMs = 0).autoZoom)
        assertEquals(2f, engine.update(1f, 1f, identity, true, 0).autoZoom!!, 1e-4f)
        val off = locked(Box(0.75f, 0.5f, 0.5f, 0.5f))
        assertNull(off.update(1f, 1f, identity, true, 0).autoZoom)
    }

    @Test
    fun sameTargetNeverStartsTwiceEvenAfterRelock() {
        val engine = locked(centred)
        engine.markFramed()
        assertNull(engine.update(1f, 1f, identity, true, 0).autoZoom)
        engine.reset()
        locked(centred, engine)
        assertNull(engine.update(1f, 1f, identity, true, 0).autoZoom)
        engine.forgetFramed()
        assertNotNull(engine.update(1f, 1f, identity, true, 0).autoZoom)
    }

    @Test
    fun holdDoesNotAdvanceWhileFraming() {
        val engine = locked(Box(0.5f, 0.5f, 0.98f, 0.98f))
        engine.markFramed()
        engine.update(1f, 1f, identity, true, 0, framing = true)
        val during = engine.update(1f, 1f, identity, true, 5_000, framing = true)
        assertEquals(0f, during.hold, 1e-6f)
        assertEquals(0f, engine.update(1f, 1f, identity, true, 5_000).hold, 1e-6f)
        val after = engine.update(1f, 1f, identity, true, 5_000 + GuidanceEngine.HOLD_MS)
        assertEquals(1f, after.hold, 1e-6f)
    }

    @Test
    fun unreachableZoomOutGoesToTheMinimumThenAligns() {
        // Twice as wide as the 1x view.
        val engine = locked(Box(0.5f, 0.5f, 2f, 2f))
        assertEquals(1f, engine.update(2f, 1f, identity, true, 0).autoZoom!!, 1e-6f)
        val atMin = engine.update(1f, 1f, identity, true, 0)
        assertNull(atMin.autoZoom)
        assertEquals(Phase.Aligned, atMin.phase)
    }

    @Test
    fun unreachableZoomInStopsAtTheMaximum() {
        val engine = locked(Box(0.5f, 0.5f, 0.25f, 0.25f))
        assertEquals(2f, engine.update(1f, 1f, identity, true, 0, maxZoom = 2f).autoZoom!!, 1e-6f)
        val atMax = engine.update(2f, 1f, identity, true, 0, maxZoom = 2f)
        assertEquals(Phase.Aligned, atMax.phase)
        assertNull(atMax.zoom)
    }

    @Test
    fun targetStaysPutWhileFraming() {
        val engine = locked(centred)
        val better = Suggestion(Box(0.7f, 0.5f, 0.5f, 0.5f), gain = 1f, cameraZoom = 1f,
            rotation = identity, steady = true, lockedDeficit = 1f)
        engine.update(1f, 1f, identity, true, 0, framing = true)
        repeat(GuidanceEngine.RELOCK_FRAMES) { engine.onSuggestion(better) }
        assertEquals(0.5f, engine.update(1f, 1f, identity, true, 0, framing = true).box!!.cx, 1e-4f)
        engine.update(1f, 1f, identity, true, 0)
        repeat(GuidanceEngine.RELOCK_FRAMES) { engine.onSuggestion(better) }
        assertEquals(0.7f, engine.update(1f, 1f, identity, true, 0).box!!.cx, 1e-4f)
    }

    @Test
    fun turningAwayAbandonsTheAnimation() {
        val engine = locked(centred)
        assertFalse(engine.update(1f, 1f, identity, true, 0).offAim)
        val turned = floatArrayOf(0.96f, 0f, -0.28f, 0f, 1f, 0f, 0.28f, 0f, 0.96f)
        assertTrue(engine.update(1f, 1f, turned, true, 0).offAim)
    }
}
