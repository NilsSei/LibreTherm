package com.magnity.viewer.pipeline

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class TempUnitTest {
    @AfterTest
    fun celsius() { TempUnit.fahrenheit = false }

    @Test
    fun celsiusIsUnchanged() {
        TempUnit.fahrenheit = false
        assertEquals(36.6f, TempUnit.value(36.6f))
        assertEquals("°C", TempUnit.symbol)
        assertEquals(12.5f, TempUnit.toC(12.5f))
    }

    @Test
    fun fahrenheitConvertsBothWays() {
        TempUnit.fahrenheit = true
        assertEquals(212f, TempUnit.value(100f), 1e-4f)
        assertEquals(-40f, TempUnit.value(-40f), 1e-4f)
        assertEquals(18f, TempUnit.delta(10f), 1e-4f)          // a span, not a temperature
        for (c in listOf(-20f, 0f, 21.3f, 550f)) assertEquals(c, TempUnit.toC(TempUnit.value(c)), 1e-3f)
        assertEquals("°F", TempUnit.symbol)
        assertEquals("98.6", TempUnit.num(37f))
    }
}
