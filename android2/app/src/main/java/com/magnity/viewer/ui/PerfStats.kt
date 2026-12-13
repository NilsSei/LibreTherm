package com.magnity.viewer.ui

import android.os.Debug
import android.os.SystemClock
import android.view.FrameMetrics

/**
 * What the phone spends beyond the pipeline's own stages, for the Debug overlay and logcat
 * (tag `LibreThermPerf`, a line every 2 s while the overlay is on — a before / after on a
 * phone is one `adb logcat -s LibreThermPerf`): the UI's frames from FrameMetrics, and the
 * garbage collector.
 *
 * UI: frames per second, the whole frame's p50 / p95 (vsync to the GPU done), the main
 * thread's p95 (input, animation, layout, draw: what recomposing costs) and the share of
 * frames over one refresh period. GC: collections per second and their time in the window.
 */
internal class PerfStats {
    /** The display's refresh rate (set by the activity). */
    @Volatile var refreshHz = 60f

    private val totalMs = FloatArray(512)
    private val mainMs = FloatArray(512)
    private var n = 0
    private var late = 0
    private var gcCount0 = -1L
    private var gcMs0 = 0L
    private var at0 = 0L
    private var text = ""

    /** FrameMetrics' thread: one drawn UI frame. */
    fun onUiFrame(m: FrameMetrics) {
        val total = m.getMetric(FrameMetrics.TOTAL_DURATION) / 1e6f
        val main = (m.getMetric(FrameMetrics.INPUT_HANDLING_DURATION) +
                    m.getMetric(FrameMetrics.ANIMATION_DURATION) +
                    m.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION) +
                    m.getMetric(FrameMetrics.DRAW_DURATION)) / 1e6f
        synchronized(this) {
            if (n < totalMs.size) { totalMs[n] = total; mainMs[n] = main; n++ }
            if (total > 1000f / refreshHz) late++
        }
    }

    /** The figures since the last call, at most every 2 s (the last text in between). */
    fun text(): String {
        val now = SystemClock.elapsedRealtime()
        if (at0 != 0L && now - at0 < 2000) return text
        val gcCount = Debug.getRuntimeStat("art.gc.gc-count")?.toLongOrNull() ?: -1L
        val gcMs = Debug.getRuntimeStat("art.gc.gc-time")?.toLongOrNull() ?: 0L
        val total: FloatArray; val main: FloatArray; val lateN: Int
        synchronized(this) {
            total = totalMs.copyOf(n); main = mainMs.copyOf(n); lateN = late
            n = 0; late = 0
        }
        total.sort(); main.sort()
        val secs = if (at0 == 0L) 0f else (now - at0) / 1000f
        fun FloatArray.q(p: Float) = this[((size - 1) * p).toInt()]
        val sb = StringBuilder("UI ")
        if (total.isEmpty() || secs <= 0f) sb.append("—")
        else sb.append("%.0f fps · p50 %.1f · p95 %.1f · main p95 %.1f ms · late %d%%".format(
            total.size / secs, total.q(0.5f), total.q(0.95f), main.q(0.95f), 100 * lateN / total.size))
        if (gcCount0 >= 0 && gcCount >= 0 && secs > 0f)
            sb.append(" · GC %.1f/s %d ms".format((gcCount - gcCount0) / secs, gcMs - gcMs0))
        sb.append(" · native %d MB".format(Debug.getNativeHeapAllocatedSize() shr 20))
        gcCount0 = gcCount; gcMs0 = gcMs; at0 = now
        text = sb.toString()
        return text
    }
}
