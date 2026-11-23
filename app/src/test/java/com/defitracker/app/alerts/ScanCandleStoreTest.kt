package com.defitracker.app.alerts

import com.defitracker.app.presentation.crypto_detail.CandleData
import com.defitracker.app.presentation.crypto_detail.RSI_DIV_EARLY_LOOKBACK
import com.defitracker.app.presentation.crypto_detail.calculateRsi
import com.defitracker.app.presentation.crypto_detail.detectRsiDivergences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// El escaner ahora pega solo la cola; el resultado tiene que ser identico al de
// bajar el historial completo. Esta es la prueba que lo fija.
class ScanCandleStoreTest {

    private val pasoMs = 5 * 60 * 1000L
    private val inicio = 1_700_000_000_000L

    // Serie sintetica con picos y valles para que el RSI y las divergencias
    // tengan algo que detectar.
    private fun serie(desde: Int, hasta: Int): List<CandleData> = (desde until hasta).map { i ->
        val base = 100.0 + Math.sin(i / 7.0) * 12.0 + if (i % 23 == 0) 6.0 else 0.0
        CandleData(
            time = inicio + i * pasoMs,
            open = base,
            high = base + 1.2,
            low = base - 1.2,
            close = base + Math.cos(i / 3.0),
            volume = 1_000.0 + i
        )
    }

    @Test
    fun `la cola pegada deja las mismas velas que la carga completa`() {
        val completa = serie(0, 400)
        val primeraVuelta = serie(0, 340)
        val cola = serie(330, 400) // solape de 10 velas con lo guardado

        val mezclada = ScanCandles.merge(primeraVuelta, cola)

        assertEquals(completa, mezclada)
    }

    @Test
    fun `el merge no duplica la vela de borde`() {
        val guardadas = serie(0, 10)
        val cola = serie(9, 14) // arranca en la ultima guardada

        val mezclada = ScanCandles.merge(guardadas, cola)

        assertEquals(serie(0, 14), mezclada)
        assertEquals(mezclada.map { it.time }.distinct().size, mezclada.size)
    }

    @Test
    fun `el RSI y las divergencias salen iguales por los dos caminos`() {
        val completa = serie(0, 400)
        val mezclada = ScanCandles.merge(serie(0, 340), serie(330, 400))

        val rsiCompleta = calculateRsi(completa)
        val rsiMezclada = calculateRsi(mezclada)
        assertEquals(rsiCompleta.size, rsiMezclada.size)
        for (i in rsiCompleta.indices) {
            assertEquals(rsiCompleta[i], rsiMezclada[i], 1e-12)
        }

        fun firmas(candles: List<CandleData>, rsi: List<Double>, lookback: Int) =
            detectRsiDivergences(candles, rsi, lookback).map { "${it.idx1}-${it.idx2}-${it.kind}" }

        assertEquals(
            firmas(completa, rsiCompleta, 5),
            firmas(mezclada, rsiMezclada, 5)
        )
        assertEquals(
            firmas(completa, rsiCompleta, RSI_DIV_EARLY_LOOKBACK),
            firmas(mezclada, rsiMezclada, RSI_DIV_EARLY_LOOKBACK)
        )
    }

    @Test
    fun `la ventana se recorta a mil velas`() {
        val guardadas = serie(0, 1_000)
        val cola = serie(995, 1_010)

        val mezclada = ScanCandles.merge(guardadas, cola)

        assertEquals(ScanCandles.MAX_CANDLES, mezclada.size)
        assertEquals(serie(10, 1_010), mezclada)
    }

    @Test
    fun `hay que recargar todo sin datos, con hueco o pasadas seis horas`() {
        val velas = serie(0, 100)
        val ahora = velas.last().time + pasoMs

        // sin datos
        assertTrue(ScanCandles.needsFullLoad(null, ahora, pasoMs, null))
        // al dia
        assertFalse(ScanCandles.needsFullLoad(velas, ahora, pasoMs, ahora - 60_000L))
        // hueco: la ultima vela quedo a mas de 3 duraciones
        assertTrue(ScanCandles.needsFullLoad(velas, ahora + 3 * pasoMs, pasoMs, ahora))
        // seis horas
        assertTrue(
            ScanCandles.needsFullLoad(
                velas,
                ahora,
                pasoMs,
                ahora - ScanCandles.FULL_RELOAD_MS
            )
        )
    }

    @Test
    fun `el store guarda por par y temporidad y decide la recarga`() {
        var ahora = inicio + 100 * pasoMs
        val store = ScanCandleStore(ahora = { ahora })
        val velas = serie(0, 100)

        assertNull(store.velas("Bitunix", "BTCUSDT", "5m"))
        assertTrue(store.necesitaCargaCompleta("Bitunix", "BTCUSDT", "5m", pasoMs))

        store.guardar("Bitunix", "BTCUSDT", "5m", velas)
        assertEquals(velas, store.velas("Bitunix", "BTCUSDT", "5m"))
        // otro par no comparte estado
        assertNull(store.velas("Bitunix", "ETHUSDT", "5m"))
        assertFalse(store.necesitaCargaCompleta("Bitunix", "BTCUSDT", "5m", pasoMs))

        // pasa la ventana de recarga
        ahora += ScanCandles.FULL_RELOAD_MS
        assertTrue(store.necesitaCargaCompleta("Bitunix", "BTCUSDT", "5m", pasoMs))
    }

    @Test
    fun `guardar una lista vacia no borra lo que habia`() {
        val store = ScanCandleStore()
        val velas = serie(0, 50)
        store.guardar("MEXC", "BTC_USDT", "15m", velas)

        store.guardar("MEXC", "BTC_USDT", "15m", emptyList())

        assertEquals(velas, store.velas("MEXC", "BTC_USDT", "15m"))
    }
}
