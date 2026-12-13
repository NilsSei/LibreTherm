package com.magnity.viewer.pipeline

import androidx.compose.runtime.mutableStateOf

/**
 * The unit temperatures are shown in: °C or °F. Display only — every temperature in the
 * pipeline, the settings and the .mgt files stays in °C; only the text people read is
 * converted. Shared by the phone and the desktop app.
 *
 * [fahrenheit] is snapshot state, so composables and draw passes that format through this
 * object redraw when it changes; capture code on other threads reads it as a plain value.
 */
object TempUnit {
    private val f = mutableStateOf(false)
    var fahrenheit: Boolean
        get() = f.value
        set(v) { f.value = v }

    /** An absolute temperature, °C → the shown unit. */
    fun value(c: Float): Float = if (fahrenheit) c * 1.8f + 32f else c
    /** A difference or span, °C → the shown unit. */
    fun delta(c: Float): Float = if (fahrenheit) c * 1.8f else c
    /** A value typed in the shown unit, back to °C. */
    fun toC(v: Float): Float = if (fahrenheit) (v - 32f) / 1.8f else v
    val symbol: String get() = if (fahrenheit) "°F" else "°C"

    /** e.g. "36.6°C" / "97.9°F"; [space] puts a space before the unit. */
    fun fmt(c: Float, digits: Int = 1, space: Boolean = false): String =
        "%.${digits}f".format(value(c)) + (if (space) " " else "") + symbol
    /** A span with its unit, e.g. "0.8 °C" / "1.4 °F". */
    fun fmtDelta(c: Float, digits: Int = 1): String = "%.${digits}f".format(delta(c)) + " " + symbol
    /** The number only, in the shown unit. */
    fun num(c: Float, digits: Int = 1): String = "%.${digits}f".format(value(c))
}
