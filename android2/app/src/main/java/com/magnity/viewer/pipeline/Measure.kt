package com.magnity.viewer.pipeline

import kotlin.math.abs
import kotlin.math.max

/**
 * The user's measurements on the oriented temperature grid (issue #5): several points, boxes
 * and lines at once, each read on every frame and labelled on the picture. Grid coordinates;
 * a box's right / bottom are exclusive, a line's two ends are both measured. Pure Kotlin:
 * the live view, playback and photos share it, and the desktop tests run it.
 */
sealed class Measure {
    data class Point(val x: Int, val y: Int) : Measure()
    data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) : Measure()
    data class Line(val x0: Int, val y0: Int, val x1: Int, val y1: Int) : Measure() {
        /** The grid cells the line passes, both ends included (Bresenham). */
        fun cells(f: (Int, Int) -> Unit) {
            val dx = abs(x1 - x0); val dy = -abs(y1 - y0)
            val sx = if (x0 < x1) 1 else -1; val sy = if (y0 < y1) 1 else -1
            var err = dx + dy
            var x = x0; var y = y0
            while (true) {
                f(x, y)
                if (x == x1 && y == y1) return
                val e2 = 2 * err
                if (e2 >= dy) { err += dy; x += sx }
                if (e2 <= dx) { err += dx; y += sy }
            }
        }
    }

    /** One frame's reading, °C; positions are grid indices (y·w + x). */
    class Reading(val mean: Float, val min: Float, val minPos: Int, val max: Float, val maxPos: Int)

    /** The reading on [t] (a [w]×[h] grid), or null when the measurement lies outside it. */
    fun read(t: FloatArray, w: Int, h: Int): Reading? {
        if (w <= 0 || h <= 0 || t.size < w * h) return null
        var sum = 0.0; var n = 0
        var mn = Float.POSITIVE_INFINITY; var mx = Float.NEGATIVE_INFINITY
        var mnAt = -1; var mxAt = -1
        fun take(x: Int, y: Int) {
            if (x !in 0 until w || y !in 0 until h) return
            val i = y * w + x
            val v = t[i]
            if (!v.isFinite()) return
            sum += v; n++
            if (v < mn) { mn = v; mnAt = i }
            if (v > mx) { mx = v; mxAt = i }
        }
        when (this) {
            is Point -> take(x, y)
            is Box -> for (y in maxOf(top, 0) until minOf(bottom, h))
                for (x in maxOf(left, 0) until minOf(right, w)) take(x, y)
            is Line -> cells { x, y -> take(x, y) }
        }
        return if (n == 0) null else Reading((sum / n).toFloat(), mn, mnAt, mx, mxAt)
    }

    /** What its label and the ROI readout show: a point's temperature, a box's mean, a
     *  line's maximum. */
    fun main(r: Reading): Float = if (this is Line) r.max else r.mean

    /** Squared grid distance from ([x], [y]) to the measurement: a long press removes the
     *  nearest one. */
    fun distance2(x: Float, y: Float): Float = when (this) {
        is Point -> sq(x - (this.x + 0.5f)) + sq(y - (this.y + 0.5f))
        is Box -> sq(max(max(left - x, x - right), 0f)) + sq(max(max(top - y, y - bottom), 0f))
        is Line -> {
            val ax = x0 + 0.5f; val ay = y0 + 0.5f
            val dx = x1 - x0.toFloat(); val dy = y1 - y0.toFloat()
            val l2 = dx * dx + dy * dy
            val u = if (l2 == 0f) 0f else (((x - ax) * dx + (y - ay) * dy) / l2).coerceIn(0f, 1f)
            sq(x - (ax + u * dx)) + sq(y - (ay + u * dy))
        }
    }

    companion object {
        /** At most this many at once; a new one past it replaces the oldest. */
        const val MAX = 6

        private fun sq(v: Float) = v * v

        /** Labels: P1, P2… for points, B1… for boxes, L1… for lines, in the order placed. */
        fun labels(ms: List<Measure>): List<String> {
            var p = 0; var b = 0; var l = 0
            return ms.map {
                when (it) {
                    is Point -> "P${++p}"
                    is Box -> "B${++b}"
                    is Line -> "L${++l}"
                }
            }
        }

        /** [ms] with [m] added, the oldest dropped past [MAX]. */
        fun add(ms: List<Measure>, m: Measure): List<Measure> = (ms + m).takeLast(MAX)

        /** [ms] without the one nearest to ([x], [y]), grid units. */
        fun removeNearest(ms: List<Measure>, x: Float, y: Float): List<Measure> {
            val i = ms.indices.minByOrNull { ms[it].distance2(x, y) } ?: return ms
            return ms.filterIndexed { j, _ -> j != i }
        }

        /** A box from a drag between two cells, either way round. */
        fun box(x0: Int, y0: Int, x1: Int, y1: Int) =
            Box(minOf(x0, x1), minOf(y0, y1), maxOf(x0, x1) + 1, maxOf(y0, y1) + 1)
    }
}
