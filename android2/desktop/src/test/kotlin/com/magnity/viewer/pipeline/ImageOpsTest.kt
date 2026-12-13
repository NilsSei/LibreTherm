package com.magnity.viewer.pipeline

import java.util.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ImageOpsTest {
    private val w = 16
    private val h = 9
    private val a = FloatArray(w * h) { it * 0.5f }

    @Test
    fun fourQuarterTurnsAreTheIdentity() {
        var x = a; var cw = w; var ch = h
        repeat(4) {
            x = ImageOps.rotate(x, cw, ch, 90)
            val t = cw; cw = ch; ch = t
        }
        assertContentEquals(a, x)
        assertEquals(h to w, ImageOps.orientedSize(w, h, 90))
        assertEquals(w to h, ImageOps.orientedSize(w, h, 180))
    }

    @Test
    fun mirrorTwiceIsTheIdentity() {
        assertContentEquals(a, ImageOps.flipHorizontal(ImageOps.flipHorizontal(a, w, h), w, h))
    }

    @Test
    fun medianRemovesAnImpulse() {
        val f = FloatArray(w * h) { 20f }.also { it[4 * w + 7] = 80f }
        assertEquals(20f, ImageOps.median3x3(f, w, h).max())
    }

    @Test
    fun autoRangeKeepsTheMinimumSpan() {
        val rng = Random(1)
        val flat = FloatArray(160 * 120) { 22f + 0.02f * rng.nextGaussian().toFloat() }
        val (lo, hi) = ImageOps.autoRange(flat, 1f)
        assertEquals(1f, hi - lo, 1e-4f)
        assertEquals(22f, (lo + hi) / 2, 0.01f)
        val wide = FloatArray(160 * 120) { 10f + 30f * it / (160 * 120f) }
        val (lo2, hi2) = ImageOps.autoRange(wide, 1f)
        assertTrue(lo2 in 10f..10.5f && hi2 >= 39.5f, "range $lo2 … $hi2")
    }
}
