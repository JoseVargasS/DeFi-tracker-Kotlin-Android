package com.defitracker.app.tradedesk.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Backoff del poller y caducidad del precio de referencia.
// (V) session.py: TICKER_SEG, PRECIO_MAX_EDAD
class TradePollingTest {

    @Test
    fun `el backoff arranca en 0,7 y duplica hasta 5`() {
        val backoff = TradeBackoff()

        assertEquals(0.70, backoff.waitSeconds, 1e-9)
        assertEquals(1.40, backoff.failed(), 1e-9)
        assertEquals(2.80, backoff.failed(), 1e-9)
        assertEquals(5.00, backoff.failed(), 1e-9)
        // el tope no se pasa
        assertEquals(5.00, backoff.failed(), 1e-9)
    }

    @Test
    fun `un acierto vuelve el backoff a 0,7`() {
        val backoff = TradeBackoff()
        backoff.failed()
        backoff.failed()

        assertEquals(0.70, backoff.succeeded(), 1e-9)
    }

    @Test
    fun `el precio se guarda por par y broker`() {
        val cache = TradePriceCache()
        cache.put("mexc", "BTC_USDT", 76830.5, 1.5)

        val precio = cache.get("mexc", "BTCUSDT")
        assertEquals(76830.5, precio!!.price, 0.0)
        assertEquals(1.5, precio.changePct, 0.0)
        // el simbolo se normaliza: BTC_USDT y BTCUSDT son el mismo par
        assertEquals(76830.5, cache.get("mexc", "BTC_USDT")!!.price, 0.0)
        // otro broker es otro precio
        assertNull(cache.get("bitunix", "BTCUSDT"))
    }

    @Test
    fun `un precio viejo no se usa para enviar`() {
        var ahora = 1_000_000L
        val cache = TradePriceCache(maxAgeMs = 5_000L, now = { ahora })
        cache.put("mexc", "BTCUSDT", 76830.5, 1.5)

        ahora += 4_999L
        assertEquals(76830.5, cache.get("mexc", "BTCUSDT")!!.price, 0.0)

        ahora += 2L
        assertNull(cache.get("mexc", "BTCUSDT"))
        // el valor viejo sigue a mano para pintar
        assertEquals(76830.5, cache.last("mexc", "BTCUSDT")!!.price, 0.0)
    }
}
