package com.defitracker.app.presentation.crypto_detail

import com.defitracker.app.core.CandleData
import com.defitracker.app.core.withFormedLiveCandle
import com.defitracker.app.core.withLiveCandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

// Bitunix publica solo velas cerradas: el bucket en curso se sintetiza en la app.
// Sin el, el tick la toma por cerrada y el chart se recarga en loop.
class LiveCandleBucketTest {

    private fun candle(time: Long, close: Double = 100.0) = CandleData(
        time = time,
        open = close,
        high = close,
        low = close,
        close = close,
        volume = 7.0,
        takerBuyVol = 3.0
    )

    @Test
    fun `bitunix closed-only history gets the current minute flat`() {
        val last = 1_700_000_040_000L
        val rows = listOf(candle(last - 60_000, 99.0), candle(last, 101.0))

        val out = rows.withLiveCandle("1m", nowMs = last + 60_000 + 5_000)

        assertEquals(3, out.size)
        val live = out.last()
        assertEquals(last + 60_000, live.time)
        assertEquals(101.0, live.close, 0.0)
        assertEquals(101.0, live.open, 0.0)
        assertEquals(0.0, live.volume, 0.0)
    }

    @Test
    fun `binance live candle already in the list is left untouched`() {
        val last = 1_700_000_040_000L
        val rows = listOf(candle(last - 60_000), candle(last))

        val out = rows.withLiveCandle("1m", nowMs = last + 5_000)

        assertSame(rows, out)
    }

    @Test
    fun `weekly series keeps its monday phase`() {
        val last = 1_793_577_600_000L // lunes
        val rows = listOf(candle(last - 604_800_000), candle(last))

        val out = rows.withLiveCandle("1w", nowMs = last + 604_800_000 + 1_000)

        val live = out.last()
        assertEquals(last + 604_800_000, live.time)
        assertEquals(0L, live.time % 86_400_000L)
    }

    @Test
    fun `month uses the utc month start instead of 30 days`() {
        val oct = 1_790_812_800_000L
        val sep = 1_788_220_800_000L
        val rows = listOf(candle(sep), candle(oct))
        // 11 nov 2026: el bucket en curso empieza el 1 nov, no 30 dias despues del 1 oct
        val now = 1_794_355_200_000L

        val live = rows.withLiveCandle("1mo", nowMs = now).last()

        assertEquals(1_793_491_200_000L, live.time)
    }

    @Test
    fun `aggregated bucket already current is a no-op`() {
        val last = 1_700_000_040_000L - 1_700_000_040_000L % 432_000_000L
        val rows = listOf(candle(last - 432_000_000), candle(last))

        val out = rows.withLiveCandle("5d", nowMs = last + 60_000)

        assertSame(rows, out)
    }

    @Test
    fun `la vela en curso se arma con el bucket antes del primer pintado`() {
        val last = 1_700_000_040_000L
        val now = last + 60_000 + 30_000
        val rows = listOf(candle(last - 60_000, 99.0), candle(last, 101.0))
        val bucket = com.defitracker.app.domain.model.LiveBucket(
            startMs = last + 60_000,
            open = 100.5,
            high = 102.0,
            low = 100.0,
            close = 101.8,
            volume = 12.0,
            firstTradeMs = last + 60_000 + 200L,
            lastTradeMs = now
        )

        val live = rows.withFormedLiveCandle("1m", price = 101.5, bucket = bucket, nowMs = now).last()

        assertEquals(last + 60_000, live.time)
        assertEquals(100.5, live.open, 0.0)
        assertEquals(102.0, live.high, 0.0)
        assertEquals(100.0, live.low, 0.0)
        assertEquals(101.5, live.close, 0.0)
        assertEquals(12.0, live.volume, 0.0)
    }

    // Si el socket entro tarde al bucket, el open es el cierre previo. Cuando el precio se
    // movio, ese open cae fuera del rango de trades del bucket: el cuerpo se pintaba
    // despegado de su mecha y el encuadre Y (solo high/low) lo dejaba cortado.
    @Test
    fun `el open de la vela viva queda dentro de su mecha`() {
        val last = 1_700_000_040_000L
        val now = last + 60_000 + 30_000
        fun bucket(open: Double, high: Double, low: Double, close: Double) =
            com.defitracker.app.domain.model.LiveBucket(
                startMs = last + 60_000,
                open = open,
                high = high,
                low = low,
                close = close,
                volume = 12.0,
                firstTradeMs = last + 65_000,
                lastTradeMs = now
            )
        val current = bucket(101.0, 102.0, 100.0, 101.5)

        val arriba = listOf(candle(last - 60_000, 104.0), candle(last, 105.0))
            .withFormedLiveCandle("1m", price = 101.5, bucket = current, nowMs = now)
            .last()
        assertEquals(105.0, arriba.open, 0.0)
        assertEquals(105.0, arriba.high, 0.0)
        assertEquals(100.0, arriba.low, 0.0)

        val abajo = listOf(candle(last - 60_000, 96.0), candle(last, 95.0))
            .withFormedLiveCandle("1m", price = 101.5, bucket = current, nowMs = now)
            .last()
        assertEquals(95.0, abajo.open, 0.0)
        assertEquals(102.0, abajo.high, 0.0)
        assertEquals(95.0, abajo.low, 0.0)
    }

    @Test
    fun `bucket de otro periodo ya no aplica y manda el precio`() {
        val last = 1_700_000_040_000L
        val now = last + 60_000 + 30_000
        val rows = listOf(candle(last - 60_000, 99.0), candle(last, 101.0))
        val staleBucket = com.defitracker.app.domain.model.LiveBucket(
            startMs = last,
            open = 90.0,
            high = 95.0,
            low = 89.0,
            close = 91.0,
            volume = 50.0,
            firstTradeMs = last,
            lastTradeMs = last
        )

        val live = rows.withFormedLiveCandle("1m", price = 102.0, bucket = staleBucket, nowMs = now).last()

        assertEquals(last + 60_000, live.time)
        assertEquals(101.0, live.open, 0.0)
        assertEquals(102.0, live.close, 0.0)
        assertEquals(102.0, live.high, 0.0)
        assertEquals(101.0, live.low, 0.0)
    }

    @Test
    fun `sin precio ni bucket la vela sigue plana`() {
        val last = 1_700_000_040_000L
        val now = last + 60_000 + 30_000
        val rows = listOf(candle(last - 60_000, 99.0), candle(last, 101.0))

        val live = rows.withFormedLiveCandle("1m", price = 0.0, bucket = null, nowMs = now).last()

        assertEquals(101.0, live.open, 0.0)
        assertEquals(101.0, live.close, 0.0)
    }

    // Serie con huecos: `withLiveCandle` no sintetiza vela, asi que la ultima
    // esta CERRADA. Escribirle el precio le corrompia close/high/low.
    @Test
    fun `una vela cerrada no se toca aunque llegue precio nuevo`() {
        val last = 1_700_000_040_000L
        // hueco de 2 minutos: la serie no esta alineada y no se agrega vela
        val rows = listOf(candle(last - 120_000, 98.0), candle(last, 101.0))
        val now = last + 90_000

        val out = rows.withFormedLiveCandle("1m", price = 105.0, bucket = null, nowMs = now)

        assertEquals(2, out.size)
        val ultima = out.last()
        assertEquals(last, ultima.time)
        assertEquals(101.0, ultima.close, 0.0)
        assertEquals(101.0, ultima.high, 0.0)
        assertEquals(101.0, ultima.low, 0.0)
    }

    // El socket puede alcanzar el bucket despues de su inicio: ahi no se sabe el
    // open real y se usa el cierre de la vela anterior.
    @Test
    fun `el bucket que empieza tarde usa el cierre anterior como open`() {
        val last = 1_700_000_040_000L
        val now = last + 60_000 + 30_000
        val rows = listOf(candle(last - 60_000, 99.0), candle(last, 101.0))
        val bucket = com.defitracker.app.domain.model.LiveBucket(
            startMs = last + 60_000,
            open = 100.5,
            high = 102.0,
            low = 100.0,
            close = 101.8,
            volume = 12.0,
            // primer trade 5 s despues del inicio: el open real se perdio
            firstTradeMs = last + 60_000 + 5_000L,
            lastTradeMs = now
        )

        val live = rows.withFormedLiveCandle("1m", price = 101.5, bucket = bucket, nowMs = now).last()

        assertEquals(last + 60_000, live.time)
        // open = cierre de la vela anterior, no el open del bucket
        assertEquals(101.0, live.open, 0.0)
        assertEquals(101.5, live.close, 0.0)
    }
}
