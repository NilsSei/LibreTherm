package com.magnity.viewer.pipeline

import com.magnity.viewer.pipeline.FusionCalibration.CalibSample
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FusionCalibrationTest {
    private fun s(invZ: Float, zoom: Float = 2.24f) = CalibSample(invZ, zoom, 0.01f + 0.04f * invZ, -0.02f + 0.03f * invZ)

    @Test
    fun threeDistancesFitTheParallaxLine() {
        val fit = FusionCalibration.fit(listOf(s(0f), s(0.25f), s(0.5f)))
        assertTrue(fit.lineFit)
        assertEquals(2.24f, fit.zoom, 1e-5f)
        assertEquals(0.01f, fit.dx0, 1e-5f); assertEquals(0.04f, fit.kx, 1e-5f)
        assertEquals(-0.02f, fit.dy0, 1e-5f); assertEquals(0.03f, fit.ky, 1e-5f)
        val (zoom, dx, dy) = fit.at(1f / 3f)
        assertEquals(2.24f, zoom, 1e-5f)
        assertEquals(0.01f + 0.04f / 3f, dx, 1e-5f)
        assertEquals(-0.02f + 0.01f, dy, 1e-5f)
    }

    @Test
    fun twoDistancesInterpolate() {
        val fit = FusionCalibration.fit(listOf(s(0.1f, 2.0f), s(0.5f, 2.4f)))
        assertFalse(fit.lineFit)
        assertEquals(2.2f, fit.at(0.3f).first, 1e-5f)       // zoom between the two samples
    }

    @Test
    fun distances() {
        assertEquals(Float.POSITIVE_INFINITY, FusionCalibration.distanceM(0f))
        assertEquals(2f, FusionCalibration.distanceM(0.5f), 1e-6f)
        assertTrue(FusionCalibration.inRange(1f / 3f, listOf(0.5f, 0.2f)))      // 3 m within 2…5 m
        assertFalse(FusionCalibration.inRange(1f / 10f, listOf(0.5f, 0.2f)))    // 10 m is not
    }

    @Test
    fun samplesReadBack() {
        val a = listOf(s(0f), s(0.25f).copy(focusD = 0.37f), s(0.5f))
        val b = FusionCalibration.decodeSamples(FusionCalibration.encodeSamples(a))
        assertEquals(a.size, b.size)
        for (i in a.indices) {
            assertEquals(a[i].invZ, b[i].invZ, 1e-5f); assertEquals(a[i].zoom, b[i].zoom, 1e-5f)
            assertEquals(a[i].dx, b[i].dx, 1e-5f); assertEquals(a[i].dy, b[i].dy, 1e-5f)
            assertEquals(a[i].focusD ?: -1f, b[i].focusD ?: -1f, 1e-5f)
        }
        assertTrue(FusionCalibration.decodeSamples("").isEmpty())
    }
}
