package com.kingjinsight.camerai

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow

/** One moment of the auto framing animation. */
data class AutoStep(
    /** 0 = the small ring, 1 = the full frame around the suggested shot. */
    val expand: Float,
    /** Opacity of the frame and of the dimming outside it. */
    val border: Float,
    /** Viewfinder zoom to apply, or null to leave the zoom alone. */
    val zoom: Float?,
    val done: Boolean = false,
)

/** Timeline of the auto framing: ring expands into a frame, the camera zooms, the frame fades out. */
class AutoFrame {
    var running = false
        private set
    private var startMs = 0L
    private var from = 1f
    private var to = 1f
    private var zoomMs = 0L

    fun start(fromZoom: Float, toZoom: Float, nowMs: Long) {
        from = fromZoom
        to = toZoom
        startMs = nowMs
        // Same perceived speed for any ratio, within bounds.
        zoomMs = (abs(ln(to / from)) * MS_PER_LOG_ZOOM).toLong().coerceIn(MIN_ZOOM_MS, MAX_ZOOM_MS)
        running = true
    }

    fun cancel() {
        running = false
    }

    /** The state at [nowMs]; null once finished or cancelled. The last step has [AutoStep.done] set. */
    fun step(nowMs: Long): AutoStep? {
        if (!running) return null
        val t = nowMs - startMs
        val zoomEnd = EXPAND_MS + zoomMs
        return when {
            t < EXPAND_MS -> AutoStep(ease(t / EXPAND_MS.toFloat()), 1f, null)
            t < zoomEnd -> AutoStep(1f, 1f, from * (to / from).pow(ease((t - EXPAND_MS) / zoomMs.toFloat())))
            t < zoomEnd + FADE_MS -> AutoStep(1f, 1f - (t - zoomEnd) / FADE_MS.toFloat(), to)
            else -> {
                running = false
                AutoStep(1f, 0f, to, done = true)
            }
        }
    }

    /** Smoothstep: starts and ends at rest. */
    private fun ease(p: Float): Float {
        val x = p.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    companion object {
        const val EXPAND_MS = 450L
        const val FADE_MS = 300L
        const val MIN_ZOOM_MS = 300L
        const val MAX_ZOOM_MS = 1600L
        const val MS_PER_LOG_ZOOM = 1400f
    }
}
