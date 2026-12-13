package com.magnity.viewer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.magnity.viewer.R
import com.magnity.viewer.pipeline.Measure

/**
 * The user's points, boxes and lines (issue #5) on a picture whose grid cell (x, y) spans
 * [left] + x·[cellW] … (live view and playback). A point shows its °C, a box its mean at the
 * top-right corner, a box's / line's own max and min a dot each; the tag (P1, B1, L1) goes
 * on a point's / box's value and on a line's max. [t]: the grid's °C, null = no temperatures
 * (the camera's own video). [label] draws a value the screen's way (upright, kept on the
 * picture); [onScreen] skips what a zoom has moved off it.
 */
internal fun DrawScope.drawMeasures(
    ms: List<Measure>, t: FloatArray?, gw: Int, gh: Int,
    left: Float, top: Float, cellW: Float, cellH: Float,
    onScreen: (Offset) -> Boolean,
    label: (Offset, Color, Float, String?) -> Unit,
) {
    val tags = Measure.labels(ms)
    fun at(x: Int, y: Int) = Offset(left + (x + 0.5f) * cellW, top + (y + 0.5f) * cellH)
    fun extreme(pos: Int, color: Color, v: Float, tag: String? = null) {
        val c = at(pos % gw, pos / gw)
        if (!onScreen(c)) return
        drawCircle(Color.Black, 9f, c)
        drawCircle(color, 6f, c)
        label(c, color, v, tag)
    }
    ms.forEachIndexed { k, m ->
        val rd = t?.let { m.read(it, gw, gh) }
        when (m) {
            is Measure.Point -> {
                val c = at(m.x, m.y)
                drawLine(Color.White, c - Offset(18f, 0f), c + Offset(18f, 0f), 3f)
                drawLine(Color.White, c - Offset(0f, 18f), c + Offset(0f, 18f), 3f)
                if (rd != null && onScreen(c)) label(c, Color.White, m.main(rd), tags[k])
            }
            is Measure.Box -> {
                val tl = Offset(left + m.left * cellW, top + m.top * cellH)
                val sz = Size((m.right - m.left) * cellW, (m.bottom - m.top) * cellH)
                drawRect(Color.Black, tl, sz, style = Stroke(6f))
                drawRect(Color.White, tl, sz, style = Stroke(3f))
                if (rd != null) {
                    extreme(rd.maxPos, HOT, rd.max)
                    extreme(rd.minPos, COLD, rd.min)
                    val corner = Offset(tl.x + sz.width - 24f, tl.y)
                    if (onScreen(corner)) label(corner, Color.White, m.main(rd), tags[k])
                }
            }
            is Measure.Line -> {
                val a = at(m.x0, m.y0); val b = at(m.x1, m.y1)
                drawLine(Color.Black, a, b, 7f, cap = StrokeCap.Round)
                drawLine(Color.White, a, b, 3f, cap = StrokeCap.Round)
                if (rd != null) {
                    extreme(rd.maxPos, HOT, rd.max, tags[k])
                    extreme(rd.minPos, COLD, rd.min)
                }
            }
        }
    }
}

/** While measuring: see-through chips over the picture's top right — what a drag draws (box
 *  or line; the chosen one lit) and clear-all. */
@Composable
internal fun MeasureTools(line: Boolean, onLine: (Boolean) -> Unit, onClear: () -> Unit,
                          modifier: Modifier) {
    @Composable
    fun chip(text: String, lit: Boolean, onClick: () -> Unit) {
        val shape = RoundedCornerShape(8.dp)
        Box(Modifier.height(32.dp).widthIn(min = 52.dp).clip(shape)
                .background(if (lit) Color(0xAA1F6FEB) else Color(0x66000000))
                .border(1.dp, Color(0x99FFFFFF), shape)
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center) {
            Text(text, color = Color(0xEEFFFFFF), fontSize = 13.sp, maxLines = 1, softWrap = false)
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.End) {
        chip(stringResource(R.string.measure_box), !line) { onLine(false) }
        chip(stringResource(R.string.measure_line), line) { onLine(true) }
        chip(stringResource(R.string.measure_clear), false, onClear)
    }
}
