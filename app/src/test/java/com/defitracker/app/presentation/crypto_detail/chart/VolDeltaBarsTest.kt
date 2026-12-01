package com.defitracker.app.presentation.crypto_detail.chart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolDeltaBarsTest {

    @Test
    fun oneEntryPerCandleWithZeroGaps() {
        // cache disperso: M < N indices con dato, el resto de velas sin fila taker aun
        val bars = buildVolDeltaBars(
            candleCount = 8,
            volDelta = listOf(0L to 5.0, 3L to -2.5, 5L to 1.0)
        )

        assertEquals(8, bars.size)
        assertEquals((0..7).map { it.toFloat() }, bars.map { it.x })
        // huecos = altura 0 sobre la linea cero: invisibles pero presentes
        listOf(1, 2, 4, 6, 7).forEach { i -> assertEquals(0f, bars[i].value, 0f) }
        assertEquals(5.0f, bars[0].value, 0f)
        assertEquals(-2.5f, bars[3].value, 0f)
        assertEquals(1.0f, bars[5].value, 0f)
    }

    @Test
    fun signDrivesColorChoice() {
        val bars = buildVolDeltaBars(
            candleCount = 4,
            volDelta = listOf(0L to 5.0, 2L to -2.5)
        )

        assertTrue(bars[0].positive)
        // hueco = 0.0: invisible, el color da igual
        assertEquals(0f, bars[1].value, 0f)
        assertFalse(bars[2].positive)
        // barra de altura 0: invisible, el color no importa
        assertTrue(bars[3].positive)
        assertEquals(0f, bars[3].value, 0f)
    }

    @Test
    fun withoutTakerEveryBarIsZero() {
        val bars = buildVolDeltaBars(candleCount = 5, volDelta = emptyList())

        assertEquals(5, bars.size)
        bars.forEach { bar ->
            assertEquals(0f, bar.value, 0f)
            assertTrue(bar.positive)
        }
    }
}