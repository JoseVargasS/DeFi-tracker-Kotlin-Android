package com.defitracker.app.presentation.crypto_detail

import com.defitracker.app.core.CandleData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// El taker va por INDICE de vela, pero el cache va por time. Al prependear historia o al
// restaurar un snapshot con velas de mas, copiar las listas viejas dejaba las barras
// pintadas sobre otras velas; la serie se rearma siempre contra la lista real.
class TakerSeriesTest {

    private fun candle(timeMs: Long) = CandleData(timeMs, 1.0, 1.0, 1.0, 1.0, 1.0)

    @Test
    fun `index points at the candle time, not at a stored position`() {
        val candles = listOf(candle(1_000L), candle(2_000L), candle(3_000L))
        val cache = mapOf(2_000L to (5.0 to 6.0))

        val (buy, sell) = takerSeriesFor(candles, cache)!!

        // la vela 2000 esta en el indice 1
        assertEquals(listOf(1L to 5.0), buy)
        assertEquals(listOf(1L to 6.0), sell)
    }

    @Test
    fun `after a prepend every series index follows its candle`() {
        val cache = mapOf(
            2_000L to (5.0 to 6.0),
            3_000L to (7.0 to 8.0)
        )
        val before = listOf(candle(2_000L), candle(3_000L))
        // llega una pagina vieja al frente: los indices se corren uno
        val after = listOf(candle(1_000L), candle(2_000L), candle(3_000L))

        val (buyBefore, _) = takerSeriesFor(before, cache)!!
        val (buyAfter, _) = takerSeriesFor(after, cache)!!

        assertEquals(listOf(0L to 5.0, 1L to 7.0), buyBefore)
        assertEquals(listOf(1L to 5.0, 2L to 7.0), buyAfter)
    }

    @Test
    fun `a restore with more candles than the snapshot reuses the cache by time`() {
        val cache = mapOf(
            1_000L to (1.0 to 1.0),
            2_000L to (2.0 to 2.0),
            3_000L to (3.0 to 3.0)
        )
        // el snapshot tenia dos velas; el merge dejo tres
        val merged = listOf(candle(1_000L), candle(2_000L), candle(3_000L))

        val (buy, sell) = takerSeriesFor(merged, cache)!!

        assertEquals(3, buy.size)
        assertEquals(3, sell.size)
        buy.forEach { (idx, value) ->
            assertEquals(merged[idx.toInt()].time, (idx + 1) * 1_000L)
            assertEquals((idx + 1).toDouble(), value, 0.0)
        }
    }

    @Test
    fun `candles without a cached value are skipped`() {
        val candles = listOf(candle(1_000L), candle(2_000L), candle(3_000L))
        val cache = mapOf(3_000L to (9.0 to 10.0))

        val (buy, _) = takerSeriesFor(candles, cache)!!

        assertEquals(listOf(2L to 9.0), buy)
    }

    @Test
    fun `empty cache or empty candles returns null`() {
        assertNull(takerSeriesFor(listOf(candle(1_000L)), emptyMap()))
        assertNull(takerSeriesFor(emptyList(), mapOf(1_000L to (1.0 to 1.0))))
    }
}
