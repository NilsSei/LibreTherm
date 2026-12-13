package com.magnity.viewer.pipeline

import java.util.Random
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** FlatField: a lens ring is captured and taken off; a moving view or a hot object is refused;
 *  a stock lens is saved and said to have no ring; the stored form reads back the same. */
class FlatFieldTest {
    private val w = 160
    private val h = 120

    /** A centre-warm ring [depth] °C deep, [shift] px off-centre. */
    private fun ring(depth: Float, shift: Float = 0f) = FloatArray(w * h) {
        val x = it % w - (w - 1) / 2f - shift; val y = it / w - (h - 1) / 2f
        val r = hypot(x, y) / hypot(w / 2f, h / 2f)
        20f + depth * (1f - r * r)
    }

    private fun capture(frame: (Int) -> FloatArray): FlatField.Result {
        val cap = FlatField.Capture(w, h)
        var i = 0
        while (!cap.done) cap.add(frame(i++))
        return cap.result()
    }

    private fun noisy(base: FloatArray, sigma: Float, rng: Random) =
        FloatArray(base.size) { base[it] + sigma * rng.nextGaussian().toFloat() }

    @Test
    fun ringIsTakenOff() {
        val rng = Random(1)
        val res = capture { noisy(ring(3f), 0.1f, rng) }
        val ff = assertNotNull(res.field, "a 3 °C ring was refused (span ${res.spanC}, moved ${res.movedC})")
        assertFalse(res.small)
        val t = ring(3f)
        assertTrue(ff.apply(t, w, h))
        val mean = t.average().toFloat()
        val worst = t.maxOf { abs(it - mean) }
        assertTrue(worst < 0.08f, "left %.3f °C after the flat field".format(worst))
    }

    @Test
    fun movingViewIsRefused() {
        val rng = Random(2)
        val res = capture { i -> noisy(ring(3f, if (i < FlatField.FRAMES / 2) 0f else 12f), 0.1f, rng) }
        assertTrue(res.moved, "moved %.2f °C".format(res.movedC))
        assertNull(res.field)
    }

    @Test
    fun hotObjectIsRefused() {
        val rng = Random(3)
        val lamp = ring(0f).also { a -> for (y in 0 until 20) for (x in 0 until 20) a[y * w + x] += 40f }
        val res = capture { noisy(lamp, 0.1f, rng) }
        assertFalse(res.moved)
        assertNull(res.field, "a 40 °C lamp in the corner was saved (span ${res.spanC})")
    }

    @Test
    fun stockLensIsSavedAsSmall() {
        val rng = Random(4)
        val fpn = FloatArray(w * h) { 0.08f * rng.nextGaussian().toFloat() }
        val base = FloatArray(w * h) { 20f + fpn[it] + 0.3f * ((it % w) / (w - 1f) - 0.5f) }
        val res = capture { noisy(base, 0.1f, rng) }
        assertNotNull(res.field, "a stock lens was refused (span ${res.spanC}, moved ${res.movedC})")
        assertTrue(res.small, "span ${res.spanC} °C")
    }

    @Test
    fun storedFormReadsBack() {
        val ff = assertNotNull(capture { ring(4f) }.field)
        val back = assertNotNull(FlatField.decode(ff.encode()))
        val a = ring(4f).also { ff.apply(it, w, h) }
        val b = ring(4f).also { back.apply(it, w, h) }
        assertContentEquals(a, b)
        assertFalse(back.apply(FloatArray(10), 5, 2), "applied to a frame of another size")
    }
}
