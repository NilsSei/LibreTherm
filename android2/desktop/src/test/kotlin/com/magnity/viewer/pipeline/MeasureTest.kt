package com.magnity.viewer.pipeline

import com.magnity.viewer.pipeline.Measure.Box
import com.magnity.viewer.pipeline.Measure.Line
import com.magnity.viewer.pipeline.Measure.Point
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Measure (issue #5): what points, boxes and lines read, their labels, the list's limit. */
class MeasureTest {
    private val w = 20
    private val h = 10
    private val t = FloatArray(w * h) { 20f + (it % w) * 0.5f }.also { it[4 * w + 7] = 80f; it[6 * w + 15] = -5f }

    @Test
    fun pointReadsItsPixel() {
        val r = assertNotNull(Point(7, 4).read(t, w, h))
        assertEquals(80f, r.mean); assertEquals(80f, Point(7, 4).main(r))
        assertNull(Point(25, 4).read(t, w, h))
    }

    @Test
    fun boxReadsMeanMaxMinInside() {
        val b = Box(5, 3, 10, 6)                       // x 5..9, y 3..5
        val r = assertNotNull(b.read(t, w, h))
        assertEquals(80f, r.max); assertEquals(4 * w + 7, r.maxPos)
        assertEquals(22.5f, r.min)                      // the left column
        // three rows of x 5..9 (22.5 … 24.5 °C), one pixel (7, 4) at 80 instead of 23.5
        assertEquals((3 * (22.5f + 23f + 23.5f + 24f + 24.5f) - 23.5f + 80f) / 15f, r.mean, 1e-4f)
        assertEquals(r.mean, b.main(r))
        assertEquals(Box(2, 1, 6, 9), Measure.box(5, 8, 2, 1))          // either way round
        assertNotNull(Box(-5, -5, 2, 2).read(t, w, h))                    // clipped to the grid
        assertNull(Box(30, 0, 40, 5).read(t, w, h))
    }

    @Test
    fun lineWalksItsCellsBothEnds() {
        val cells = mutableListOf<Pair<Int, Int>>()
        Line(0, 0, 4, 2).cells { x, y -> cells += x to y }
        assertEquals(0 to 0, cells.first()); assertEquals(4 to 2, cells.last())
        assertEquals(5, cells.size)                     // one cell per step along the long axis
        val r = assertNotNull(Line(3, 6, 18, 6).read(t, w, h))
        assertEquals(-5f, r.min); assertEquals(6 * w + 15, r.minPos)
        assertEquals(29f, r.max)                        // x = 18
        assertEquals(r.max, Line(3, 6, 18, 6).main(r))  // a line shows its maximum
    }

    @Test
    fun labelsLimitAndRemoval() {
        var ms: List<Measure> = emptyList()
        for (i in 0 until 4) ms = Measure.add(ms, Point(i, 0))
        ms = Measure.add(ms, Box(0, 0, 2, 2))
        ms = Measure.add(ms, Line(0, 5, 9, 5))
        assertEquals(listOf("P1", "P2", "P3", "P4", "B1", "L1"), Measure.labels(ms))
        ms = Measure.add(ms, Point(9, 9))               // a seventh replaces the oldest
        assertEquals(Measure.MAX, ms.size)
        assertEquals(Point(1, 0), ms.first())
        ms = Measure.removeNearest(ms, 5.2f, 5.4f)      // on the line
        assertEquals(listOf("P1", "P2", "P3", "B1", "P4"), Measure.labels(ms))
        assertEquals(emptyList(), Measure.removeNearest(emptyList(), 1f, 1f))
    }
}
