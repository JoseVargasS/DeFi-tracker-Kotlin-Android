package com.defitracker.app.presentation.crypto_detail

import com.defitracker.app.core.CandleData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// viewportKey() decide si el chart se reconstruye entero o solo se parchea la ultima
// vela. Ya regreso una vez en chart congelado: la clave ignoraba que entraba una vela
// nueva. Reglas: el tick de precio NO cambia la clave (parche en su lugar); una vela
// nueva, un cambio de TF, de par o historia pegada SI la cambian (reconstruir).
class ViewportKeyTest {

    private fun candle(time: Long, close: Double = 1.0) =
        CandleData(time = time, open = 1.0, high = 1.0, low = 1.0, close = close)

    private fun state(
        symbol: String = "BTCUSDT",
        interval: String = "1h",
        candles: List<CandleData> = emptyList()
    ) = CryptoDetailState(symbol = symbol, selectedInterval = interval, candles = candles)

    @Test
    fun `un tick de precio no cambia la clave`() {
        val antes = state(candles = listOf(candle(3_600_000L, close = 100.0), candle(7_200_000L, close = 101.0)))
        // el tick mueve close/high/low de la ultima vela: mismos first/last/size
        val despues = antes.copy(
            candles = listOf(candle(3_600_000L, close = 100.0), candle(7_200_000L, close = 95.0))
        )

        assertEquals(antes.viewportKey(), despues.viewportKey())
    }

    @Test
    fun `una vela nueva si cambia la clave`() {
        val antes = state(candles = listOf(candle(3_600_000L), candle(7_200_000L)))
        val despues = antes.copy(
            candles = listOf(candle(3_600_000L), candle(7_200_000L), candle(10_800_000L))
        )

        assertNotEquals(antes.viewportKey(), despues.viewportKey())
    }

    @Test
    fun `cambiar de timeframe cambia la clave`() {
        val velas = listOf(candle(3_600_000L), candle(7_200_000L))

        assertNotEquals(state(interval = "15m").viewportKey(), state(interval = "1h").viewportKey())
        assertNotEquals(
            state(interval = "15m", candles = velas).viewportKey(),
            state(interval = "1h", candles = velas).viewportKey()
        )
    }

    @Test
    fun `cambiar de par cambia la clave`() {
        val velas = listOf(candle(3_600_000L))

        assertNotEquals(state(symbol = "BTCUSDT").viewportKey(), state(symbol = "ETHUSDT").viewportKey())
        assertNotEquals(
            state(symbol = "BTCUSDT", candles = velas).viewportKey(),
            state(symbol = "ETHUSDT", candles = velas).viewportKey()
        )
    }

    @Test
    fun `pegar historia vieja cambia la clave`() {
        // cargar la tanda anterior mueve el borde izquierdo: sin clave nueva el chart
        // se quedaba con las velas de antes y el viewport saltaba N velas al pasado
        val antes = state(candles = listOf(candle(3_600_000L), candle(7_200_000L)))
        val despues = antes.copy(
            candles = listOf(candle(0L), candle(3_600_000L), candle(7_200_000L))
        )

        assertNotEquals(antes.viewportKey(), despues.viewportKey())
    }

    @Test
    fun `la clave no lleva el precio`() {
        // documento del por que: si el precio entrara, cada tick de 2 s reconstruiria
        // el dataset entero (el sintoma del chart que se recarga solo)
        val velas = listOf(candle(3_600_000L, close = 100.0))
        val clave = CryptoDetailState(candles = velas).viewportKey()

        assertTrue("la clave no debia mencionar el precio: $clave", !clave.contains("100.0"))
    }
}