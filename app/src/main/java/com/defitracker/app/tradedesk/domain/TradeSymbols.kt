package com.defitracker.app.tradedesk.domain

// Simbolos de la mesa: canonico sin separadores y la forma que habla cada broker.
// (V) docs/TRADE_DESK.md §6: BTC_USDT (MEXC), BTCUSDT (Bitunix), BTC-USDT (BingX)
object TradeSymbols {

    // BTC_USDT / BTCUSDT / BTC-USDT -> BTCUSDT
    fun canonical(symbol: String?): String =
        (symbol.orEmpty()).replace("_", "").replace("-", "").uppercase()

    // MEXC: BTCUSDT -> BTC_USDT
    fun mexc(symbol: String?): String {
        val limpio = canonical(symbol)
        return if (limpio.endsWith("USDT")) limpio.dropLast(4) + "_USDT" else limpio
    }

    // Bitunix: BTCUSDT
    fun bitunix(symbol: String?): String = canonical(symbol)

    // BingX: BTCUSDT -> BTC-USDT
    fun bingx(symbol: String?): String {
        val limpio = canonical(symbol)
        return if (limpio.endsWith("USDT")) limpio.dropLast(4) + "-USDT" else limpio
    }

    // Como lo muestra la mesa: el simbolo sin separadores (BTCUSDT)
    fun display(symbol: String?): String = canonical(symbol)

    // La forma del catalogo de MEXC: BTCUSDT / BTC-USDT / BTC_USDT -> BTC_USDT
    // (V) bitunix.py: con_guion
    fun underscore(symbol: String?): String {
        val limpio = canonical(symbol)
        return if (limpio.endsWith("USDT")) limpio.dropLast(4) + "_USDT" else limpio
    }
}
