package com.kingjinsight.camerai

import kotlin.math.max

const val MAX_PHOTO_SCALE = 5f
const val DOUBLE_TAP_SCALE = 2.5f

/** How a photo is magnified: [scale] about the middle of the screen, then shifted by [x], [y] pixels. */
data class PhotoZoom(val scale: Float = 1f, val x: Float = 0f, val y: Float = 0f) {
    /**
     * Magnifies by [factor] around the focus point and drags by the pan. The focus is measured from the
     * middle of the view. The result never pans past the edges of the photo, which is [photoWidth] x
     * [photoHeight] pixels fitted inside the view.
     */
    fun transform(
        factor: Float,
        focusX: Float,
        focusY: Float,
        panX: Float,
        panY: Float,
        viewWidth: Float,
        viewHeight: Float,
        photoWidth: Float,
        photoHeight: Float,
    ): PhotoZoom {
        if (viewWidth <= 0f || viewHeight <= 0f || photoWidth <= 0f || photoHeight <= 0f) return PhotoZoom()
        val next = (scale * factor).coerceIn(1f, MAX_PHOTO_SCALE)
        val applied = next / scale
        val fit = minOf(viewWidth / photoWidth, viewHeight / photoHeight)
        // A side that is still narrower than the view stays centred.
        val maxX = max(0f, (photoWidth * fit * next - viewWidth) / 2)
        val maxY = max(0f, (photoHeight * fit * next - viewHeight) / 2)
        return PhotoZoom(
            next,
            (focusX + (x - focusX) * applied + panX).coerceIn(-maxX, maxX),
            (focusY + (y - focusY) * applied + panY).coerceIn(-maxY, maxY),
        )
    }
}

/** Smallest whole downsampling step that brings the longer side down to [maxSide] pixels or less. */
fun sampleSize(width: Int, height: Int, maxSide: Int): Int =
    max(1, (max(width, height) + maxSide - 1) / maxSide)
