package com.defitracker.app.presentation.crypto_detail

import com.defitracker.app.core.CandleData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// La ventana del cambio de TF: selectedInterval avanza al toque pero las velas siguen
// siendo las del intervalo anterior hasta que contesta la red. candlesInterval es lo
// que hace esa ventana visible: con el, syncTail sabe que no debe mezillar la cola
// nueva sobre velas viejas (que era el bug de las velas de otro TF dentro de la serie).
class CryptoDetailStateTest {

    private fun candle(time: Long, close: Double = 1.0) =
        CandleData(time = time, open = 1.0, high = 1.0, low = 1.0, close = close)

    private fun computation(candles: List<CandleData>) = ChartComputation(candles = candles)

    @Test
    fun `las velas viajan con su intervalo`() {
        val state = CryptoDetailState(selectedInterval = "1h", candlesInterval = "15m")

        val out = state.withComputation(computation(listOf(candle(3_600_000L))), "1h")

        assertEquals("1h", out.candlesInterval)
        assertEquals(listOf(candle(3_600_000L)), out.candles)
    }

    @Test
    fun `un estado nuevo no tiene velas ni intervalo`() {
        // sin velas no hay intervalo que afirmar: el primer fetch lo fija
        val fresh = CryptoDetailState()

        assertTrue(fresh.candles.isEmpty())
        assertEquals("", fresh.candlesInterval)
    }

    @Test
    fun `selectedInterval y candlesInterval pueden discrepar`() {
        // es justo la ventana que hay que poder detectar
        val switching = CryptoDetailState(selectedInterval = "1h", candlesInterval = "15m")

        assertNotEquals(switching.selectedInterval, switching.candlesInterval)
    }

    @Test
    fun `volcar un computo vacio deja el intervalo de esas velas`() {
        // la carga fallo o vino vacia: el intervalo sigue siendo el que se pidio
        val state = CryptoDetailState(selectedInterval = "1h", candlesInterval = "15m")

        val out = state.withComputation(computation(emptyList()), "1h")

        assertEquals("1h", out.candlesInterval)
        assertTrue(out.candles.isEmpty())
    }
}