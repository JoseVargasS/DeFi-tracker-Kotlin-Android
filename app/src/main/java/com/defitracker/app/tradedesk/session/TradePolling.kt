package com.defitracker.app.tradedesk.session

import com.defitracker.app.tradedesk.domain.TradeSymbols

// Espera del poller: 0,7 s entre requests y hasta 5 s cuando el broker falla.
// (V) session.py: `espera = min(5.0, espera * 2) if fallo else TICKER_SEG`
class TradeBackoff(
    private val initialSeconds: Double = TradeSession.TICKER_SEG,
    private val maxSeconds: Double = TradeSession.MAX_ESPERA_SEG
) {
    var waitSeconds: Double = initialSeconds
        private set

    // Un fallo duplica la espera, hasta el tope.
    fun failed(): Double {
        waitSeconds = minOf(maxSeconds, waitSeconds * 2.0)
        return waitSeconds
    }

    // Un acierto vuelve a la espera normal.
    fun succeeded(): Double {
        waitSeconds = initialSeconds
        return waitSeconds
    }
}

// Precio por par y broker, con su hora.
// (V) session.py: precios_par + PRECIO_MAX_EDAD
data class TradePrice(val price: Double, val changePct: Double, val atMs: Long)

class TradePriceCache(
    private val maxAgeMs: Long = TradeSession.PRECIO_MAX_EDAD_MS,
    private val now: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private val prices = LinkedHashMap<String, TradePrice>()

    fun put(broker: String, symbol: String, price: Double, changePct: Double) {
        prices[key(broker, symbol)] = TradePrice(price, changePct, now())
    }

    // Null si el precio no existe o ya es viejo: el cliente pide ticker.
    fun get(broker: String, symbol: String): TradePrice? {
        val entry = prices[key(broker, symbol)] ?: return null
        if (now() - entry.atMs > maxAgeMs) return null
        return entry
    }

    // El precio aunque sea viejo: solo para pintar.
    fun last(broker: String, symbol: String): TradePrice? = prices[key(broker, symbol)]

    fun ageMs(broker: String, symbol: String): Long? =
        prices[key(broker, symbol)]?.let { now() - it.atMs }

    private fun key(broker: String, symbol: String): String =
        "$broker|${TradeSymbols.canonical(symbol)}"
}
