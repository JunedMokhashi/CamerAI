package com.kingjinsight.camerai

import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoZoomTest {
    /** A 3:4 photo in a taller 1000 x 2000 view: fitted it is 1000 x 1333. */
    private fun PhotoZoom.gesture(
        factor: Float = 1f,
        focusX: Float = 0f,
        focusY: Float = 0f,
        panX: Float = 0f,
        panY: Float = 0f,
    ) = transform(factor, focusX, focusY, panX, panY, 1000f, 2000f, 3000f, 4000f)

    private fun assertUnzoomed(zoom: PhotoZoom) {
        assertEquals(1f, zoom.scale, 1e-4f)
        assertEquals(0f, zoom.x, 0.01f)
        assertEquals(0f, zoom.y, 0.01f)
    }

    @Test
    fun scaleStaysWithinLimits() {
        assertEquals(1f, PhotoZoom().gesture(factor = 0.2f).scale, 1e-4f)
        assertEquals(MAX_PHOTO_SCALE, PhotoZoom().gesture(factor = 100f).scale, 1e-4f)
    }

    @Test
    fun cannotPanWhenNotZoomed() {
        assertUnzoomed(PhotoZoom().gesture(panX = 300f, panY = -300f))
    }

    @Test
    fun panStopsAtPhotoEdges() {
        val zoomed = PhotoZoom(scale = 2f)
        val far = zoomed.gesture(panX = 9000f, panY = -9000f)
        assertEquals(500f, far.x, 0.01f)
        assertEquals(-333.33f, far.y, 0.01f)
    }

    @Test
    fun shortSideStaysCentred() {
        // At 1.2x the photo is 1600 tall, still shorter than the view.
        assertEquals(0f, PhotoZoom(scale = 1.2f).gesture(panY = 500f).y, 1e-4f)
    }

    @Test
    fun focusPointStaysUnderTheFinger() {
        val zoomed = PhotoZoom().gesture(factor = 2f, focusX = 200f)
        assertEquals(-200f, zoomed.x, 0.01f)
    }

    @Test
    fun zoomingOutRecentres() {
        val back = PhotoZoom(scale = 3f, x = 800f, y = 900f).gesture(factor = 0.1f)
        assertUnzoomed(back)
    }

    @Test
    fun sampleSizeLimitsTheLongerSide() {
        assertEquals(1, sampleSize(1600, 1200, 2048))
        assertEquals(1, sampleSize(2048, 2048, 2048))
        assertEquals(2, sampleSize(3000, 4000, 2048))
        assertEquals(4, sampleSize(8000, 6000, 2048))
    }
}
