package com.defitracker.app.presentation.crypto_detail

import com.defitracker.app.core.Brokers
import com.defitracker.app.core.CandleData
import com.defitracker.app.core.MAX_HISTORY_CANDLES
import com.defitracker.app.core.capHistory
import com.defitracker.app.core.forSourceInterval
import com.defitracker.app.core.intervalForSource
import com.defitracker.app.core.mergeOlderCandles
import com.defitracker.app.core.olderBeforeTimeMs
import com.defitracker.app.core.withLiveCandlePrice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

private const val DAY_MS = 86_400_000L
private const val FIVE_MIN_MS = 300_000L
// 2024-03-01T00:00:00Z: alineado a dia y a bloque de 5 dias
private const val BASE = 1_699_920_000_000L

// El chart y el escaner de alertas piden las mismas velas: el mapeo de TF vive en un solo lugar.
class ChartIntervalsTest {

    @Test
    fun `cada fuente pide el intervalo en su formato`() {
        assertEquals("5m", intervalForSource(Brokers.MEXC, "5m"))
        assertEquals("60", intervalForSource(Brokers.TV, "1h"))
        assertEquals("5m", intervalForSource(Brokers.BINANCE, "5m"))
        assertEquals("5m", intervalForSource(Brokers.BITUNIX, "5m"))
        assertEquals("5m", intervalForSource(Brokers.BINGX, "5m"))
    }

    @Test
    fun `los TFs de calendario se piden como los de Binance`() {
        assertEquals("1d", intervalForSource(Brokers.BINANCE, "5d"))
        assertEquals("1w", intervalForSource(Brokers.BITUNIX, "2w"))
        assertEquals("1M", intervalForSource(Brokers.BINGX, "1mo"))
    }

    @Test
    fun `MEXC no agrega aca y el resto si`() {
        val candles = (0 until 10).map {
            CandleData(time = BASE + it * DAY_MS, open = 1.0, high = 2.0, low = 0.5, close = 1.5, volume = 10.0)
        }
        assertEquals(10, candles.forSourceInterval(Brokers.MEXC, "5d").size)
        assertEquals(2, candles.forSourceInterval(Brokers.BITUNIX, "5d").size)
        assertEquals(2, candles.forSourceInterval(Brokers.BINGX, "5d").size)
    }

    @Test
    fun `el agregado de 5 dias junta open, high, low, close y volumen`() {
        val candles = (0 until 10).map { i ->
            CandleData(
                time = BASE + i * DAY_MS,
                open = i.toDouble(),
                high = 100.0 + i,
                low = -i.toDouble(),
                close = i + 0.5,
                volume = 3.0
            )
        }
        val buckets = candles.forSourceInterval(Brokers.BINANCE, "5d")
        assertEquals(2, buckets.size)
        val first = buckets.first()
        assertEquals(BASE, first.time)
        assertEquals(0.0, first.open, 1e-9)
        assertEquals(104.0, first.high, 1e-9)
        assertEquals(-4.0, first.low, 1e-9)
        assertEquals(4.5, first.close, 1e-9)
        assertEquals(15.0, first.volume, 1e-9)
    }

    @Test
    fun `la vela en curso se llena con el precio cuando la fuente no la publica`() {
        val candles = (0 until 3).map {
            CandleData(time = BASE + it * FIVE_MIN_MS, open = 10.0, high = 10.0, low = 10.0, close = 10.0)
        }
        val now = candles.last().time + FIVE_MIN_MS + 60_000L
        val withLive = candles.withLiveCandlePrice("5m", price = 12.0, nowMs = now)
        assertEquals(4, withLive.size)
        assertEquals(candles.last().time + FIVE_MIN_MS, withLive.last().time)
        assertEquals(12.0, withLive.last().close, 1e-9)
        assertEquals(12.0, withLive.last().high, 1e-9)
        assertEquals(10.0, withLive.last().low, 1e-9)
    }

    @Test
    fun `si la vela en curso ya viene publicada el precio le crece la mecha`() {
        // Binance/MEXC/BingX ya publican el bucket abierto: el precio le crece high/low y
        // fija el close; antes el guard de tamano la dejaba intacta y la vela viva avanzaba
        // solo de close
        val candles = (0 until 3).map {
            CandleData(time = BASE + it * FIVE_MIN_MS, open = 10.0, high = 10.0, low = 10.0, close = 10.0)
        }
        val now = candles.last().time + 60_000L
        val alta = candles.withLiveCandlePrice("5m", price = 12.0, nowMs = now)
        assertEquals(3, alta.size)
        assertEquals(12.0, alta.last().close, 1e-9)
        assertEquals(12.0, alta.last().high, 1e-9)
        assertEquals(10.0, alta.last().low, 1e-9)

        val baja = candles.withLiveCandlePrice("5m", price = 9.0, nowMs = now)
        assertEquals(3, baja.size)
        assertEquals(9.0, baja.last().close, 1e-9)
        assertEquals(10.0, baja.last().high, 1e-9)
        assertEquals(9.0, baja.last().low, 1e-9)
    }

    @Test
    fun `si la ultima vela cerro no se le escribe el precio`() {
        // hueco entre la penultima y la ultima: el bucket en curso la deja atras, y
        // escribirle el precio corromperia una vela ya cerrada
        val candles = listOf(
            CandleData(time = BASE, open = 10.0, high = 10.0, low = 10.0, close = 10.0),
            CandleData(time = BASE + FIVE_MIN_MS, open = 10.0, high = 10.0, low = 10.0, close = 10.0),
            CandleData(time = BASE + 3 * FIVE_MIN_MS, open = 10.0, high = 10.0, low = 10.0, close = 10.0)
        )
        val now = BASE + FIVE_MIN_MS + 60_000L
        val withLive = candles.withLiveCandlePrice("5m", price = 12.0, nowMs = now)
        assertEquals(3, withLive.size)
        assertEquals(10.0, withLive.last().close, 1e-9)
        assertEquals(10.0, withLive.last().high, 1e-9)
    }

    @Test
    fun `la historia vieja se pega delante sin duplicar el borde`() {
        val current = listOf(
            testCandle(2, 10.0, 11.0, 9.0, 10.5),
            testCandle(3, 10.5, 12.0, 10.0, 11.5)
        )
        val older = listOf(
            testCandle(0, 8.0, 9.0, 7.0, 8.5),
            testCandle(1, 8.5, 10.0, 8.0, 10.0),
            // el exchange repite la vela del corte
            testCandle(2, 10.0, 11.0, 9.0, 10.5)
        )

        val merged = mergeOlderCandles(older, current)

        assertEquals(4, merged.size)
        assertEquals(listOf(0L, 60_000L, 120_000L, 180_000L), merged.map { it.time })
        assertEquals(11.5, merged.last().close, 1e-9)
    }

    @Test
    fun `sin nada mas atras la lista queda igual`() {
        val current = listOf(testCandle(2, 10.0, 11.0, 9.0, 10.5))

        assertSame(current, mergeOlderCandles(emptyList(), current))
        assertSame(current, mergeOlderCandles(listOf(testCandle(2, 10.0, 11.0, 9.0, 10.5)), current))
    }

    @Test
    fun `el borde de un TF normal se pide tal cual`() {
        assertEquals(BASE, olderBeforeTimeMs(BASE, "5m", Brokers.BINANCE))
        assertEquals(BASE, olderBeforeTimeMs(BASE, "1h", Brokers.MEXC))
        assertEquals(BASE, olderBeforeTimeMs(BASE, "1d", Brokers.BITUNIX))
    }

    @Test
    fun `un TF de calendario se pide desde el borde del bucket`() {
        assertEquals(BASE + 432_000_000L, olderBeforeTimeMs(BASE, "5d", Brokers.BINANCE))
        assertEquals(BASE + 1_209_600_000L, olderBeforeTimeMs(BASE, "2w", Brokers.BINGX))
        assertEquals(0L, olderBeforeTimeMs(0L, "5d", Brokers.BINANCE))
    }

    @Test
    fun `MEXC con factor mayor a uno rehace el bucket agregado`() {
        // 6h se arma con 6 velas de 1h: el bucket real son 6 horas
        assertEquals(BASE + 21_600_000L, olderBeforeTimeMs(BASE, "6h", Brokers.MEXC))
        // factor 1: se pide desde la primera vela
        assertEquals(BASE, olderBeforeTimeMs(BASE, "1h", Brokers.MEXC))
    }

    @Test
    fun `el tope de historia conserva las velas mas nuevas`() {
        val many = (0 until MAX_HISTORY_CANDLES + 5).map { i ->
            testCandle(i, 1.0, 1.0, 1.0, 1.0)
        }
        val capped = capHistory(many)
        assertEquals(MAX_HISTORY_CANDLES, capped.size)
        assertEquals(many.last().time, capped.last().time)
        val short = listOf(testCandle(0, 1.0, 1.0, 1.0, 1.0))
        assertSame(short, capHistory(short))
    }

    @Test
    fun `el prepend conserva el zoom y la vela del borde izquierdo`() {
        // 1001 velas en 500px con zoom 1 = medio pixel por vela
        assertEquals(0.5f, pixelsPerCandle(500f, 1001, 1f), 1e-6f)
        assertEquals(0f, pixelsPerCandle(500f, 1, 1f), 0f)

        // px(i) = i * (w / (n - 1)) * scale + trans; el borde izquierdo es px = 0
        val width = 1000f
        fun leftIndex(vals: FloatArray, n: Int): Float =
            -vals[2] / (width / (n - 1) * vals[0])

        val vals = FloatArray(9)
        vals[0] = 20f
        vals[2] = -2000f
        val lowBefore = leftIndex(vals, 2000)
        prependMatrixValues(vals, 1000, 2000, 3000, width)
        assertEquals(lowBefore + 1000f, leftIndex(vals, 3000), 0.01f)
        // mismo px por vela: el chart no se aleja solo al prependear
        assertEquals(width / 1999f * 20f, width / 2999f * vals[0], 1e-3f)

        // sin prepend no toca nada
        val untouched = floatArrayOf(20f, 0f, -2000f)
        prependMatrixValues(untouched, 0, 2000, 3000, width)
        assertEquals(-2000f, untouched[2], 0f)
        assertEquals(20f, untouched[0], 0f)
    }

    @Test
    fun `el encuadre Y cubre las ultimas velas con aire`() {
        assertNull(yFitRange(emptyList(), 100))
        assertNull(yFitRange(candlesFromCloses(listOf(5.0)), 100))
        val candles = listOf(
            testCandle(0, 1.0, 1.0, 1.0, 1.0),
            testCandle(1, 10.0, 12.0, 8.0, 10.0),
            testCandle(2, 20.0, 22.0, 18.0, 20.0)
        )
        // solo la ultima: 18..22 -> 17.68 / 22.32
        val one = yFitRange(candles, 1)!!
        assertEquals(17.68f, one.first, 1e-4f)
        assertEquals(22.32f, one.second, 1e-4f)
        // la ventana incluye las dos ultimas: 8..22 -> 6.88 / 23.12
        val two = yFitRange(candles, 2)!!
        assertEquals(6.88f, two.first, 1e-4f)
        assertEquals(23.12f, two.second, 1e-4f)
    }
}
