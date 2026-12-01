package com.defitracker.app.presentation.crypto_detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HOUR_MS = 3_600_000L
// 2024-03-01T00:00:00Z, alineado a la hora
private const val BASE = 1_699_920_000_000L

private fun hourCandle(time: Long, high: Double, low: Double, close: Double) =
    CandleData(time, open = close, high = high, low = low, close = close, volume = 10.0)

// La cola del REST corrige OHLC sin traer vela nueva. Descartar ese merge por "mismo
// tamano y mismo time" dejaba la vela viva con solo los precios muestreados cada 2 s.
class TailMergeTest {

    private val current = listOf(
        hourCandle(BASE, high = 101.0, low = 99.0, close = 100.0),
        hourCandle(BASE + HOUR_MS, high = 102.0, low = 98.0, close = 101.0),
        hourCandle(BASE + 2 * HOUR_MS, high = 103.0, low = 100.0, close = 102.0)
    )

    @Test
    fun `la cola corrige la vela viva sin vela nueva y sin subir la version`() {
        // el exchange publica la mecha real que el tick de 2 s no alcanzo a muestrear
        val fresh = current.dropLast(1) + current.last().copy(high = 108.0, low = 95.0)
        val nowMs = BASE + 2 * HOUR_MS + 30 * 60_000L

        val merge = mergeTail(current, fresh, "1h", nowMs)

        assertTrue(merge.changed)
        assertFalse(merge.closedChanged)
        assertFalse(merge.newCandle)
        assertEquals(108.0, merge.candles.last().high, 1e-9)
        assertEquals(95.0, merge.candles.last().low, 1e-9)
        assertEquals(current.size, merge.candles.size)
    }

    @Test
    fun `una vela cerrada reescrita si sube la version`() {
        val fresh = current.mapIndexed { i, c ->
            if (i == 1) c.copy(high = 110.0) else c
        }
        val nowMs = BASE + 2 * HOUR_MS + 30 * 60_000L

        val merge = mergeTail(current, fresh, "1h", nowMs)

        assertTrue(merge.changed)
        assertTrue(merge.closedChanged)
        assertFalse(merge.newCandle)
    }

    @Test
    fun `una vela nueva sube la version aunque los valores no cambien`() {
        // el bucket siguiente ya empezo: la ultima cerrada cambio de estado
        val nowMs = BASE + 3 * HOUR_MS + 5 * 60_000L

        val merge = mergeTail(current, current, "1h", nowMs)

        assertTrue(merge.changed)
        assertTrue(merge.closedChanged)
        assertTrue(merge.newCandle)
        assertEquals(4, merge.candles.size)
        assertEquals(BASE + 3 * HOUR_MS, merge.candles.last().time)
        assertEquals(current.last().close, merge.candles.last().open, 1e-9)
    }

    @Test
    fun `sin diferencias no se toca el estado`() {
        val nowMs = BASE + 2 * HOUR_MS + 30 * 60_000L

        val merge = mergeTail(current, current, "1h", nowMs)

        assertFalse(merge.changed)
        assertFalse(merge.closedChanged)
        assertFalse(merge.newCandle)
    }

    @Test
    fun `el bucket vivo del socket no se pisa con velas cerradas`() {
        // Bitunix solo publica cerradas: la viva la arma el socket con sus trades
        val live = current.last().copy(high = 109.0, low = 94.0, volume = 77.0)
        val withLive = current.dropLast(1) + live
        val closedOnly = current.dropLast(1)
        val nowMs = BASE + 2 * HOUR_MS + 30 * 60_000L

        val merge = mergeTail(withLive, closedOnly, "1h", nowMs)

        assertFalse(merge.changed)
        assertEquals(live, merge.candles.last())
    }

    // Cambio de TF en curso: el estado todavía arrastra las velas de 15m. Mergearlas
    // dejaba velas de otro intervalo dentro de la lista y la viva mal puesta.
    @Test
    fun `velas de otro intervalo se descartan en la cola de 1h`() {
        val finer = (0..5).map { i ->
            hourCandle(BASE + i * 15 * 60_000L, high = 103.0, low = 97.0, close = 101.0)
        }
        val nowMs = BASE + 2 * HOUR_MS + 45 * 60_000L

        val merge = mergeTail(finer, current, "1h", nowMs)

        // la lista es la de 1h, sin ninguna vela de 15m
        assertTrue(merge.changed)
        assertTrue(merge.closedChanged)
        assertEquals(current.size, merge.candles.size)
        assertTrue(merge.candles.all { it.time % HOUR_MS == 0L })
        assertEquals(current.last().time, merge.candles.last().time)
    }

    @Test
    fun `un hueco en la serie del mismo intervalo no descarta la historia`() {
        // falta una vela: el paso entre las dos últimas es mayor que la duración
        val withGap = current.dropLast(1) +
            hourCandle(BASE + 4 * HOUR_MS, high = 104.0, low = 99.0, close = 100.5)
        val nowMs = BASE + 4 * HOUR_MS + 30 * 60_000L

        val merge = mergeTail(withGap, withGap, "1h", nowMs)

        assertFalse(merge.changed)
        assertEquals(withGap.size, merge.candles.size)
        assertEquals(withGap.last().time, merge.candles.last().time)
    }
}
