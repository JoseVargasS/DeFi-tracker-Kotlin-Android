package com.defitracker.app.tradedesk.domain

import com.defitracker.app.tradedesk.domain.model.MarketContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Buscador de pares: filtro puro, USDT primero.
// (V) tests/test_search.py
class TradePairsTest {

    private val markets = linkedMapOf(
        "BTC_USDT" to MarketContract("BTC_USDT", "BTC", "USDT", contractSize = 0.0001, maxLeverage = 500),
        "ETH_USDT" to MarketContract("ETH_USDT", "ETH", "USDT", contractSize = 0.01, maxLeverage = 400),
        "SOL_USDT" to MarketContract("SOL_USDT", "SOL", "USDT", contractSize = 0.1, maxLeverage = 100),
        "SOLV_USDT" to MarketContract("SOLV_USDT", "SOLV", "USDT", contractSize = 1.0, maxLeverage = 50),
        "BTC_USDC" to MarketContract("BTC_USDC", "BTC", "USDC", contractSize = 0.0001, maxLeverage = 100)
    )

    @Test
    fun `vacio muestra favoritos y luego usdt`() {
        val vacio = TradePairs.filterMarkets(markets, "")
        assertEquals("BTC_USDT", vacio[0].symbol)
        assertEquals("ETH_USDT", vacio[1].symbol)
        assertTrue(vacio.drop(2).all { it.symbol.endsWith("_USDT") })
    }

    @Test
    fun `prefijo exacto y usdt primero`() {
        val btc = TradePairs.filterMarkets(markets, "btc").map { it.symbol }
        assertEquals("BTC_USDT", btc[0])
        assertEquals("BTC_USDC", btc[1])
    }

    @Test
    fun `contiene y normalizacion`() {
        val sol = TradePairs.filterMarkets(markets, "sol").map { it.symbol }.toSet()
        assertEquals(setOf("SOL_USDT", "SOLV_USDT"), sol)
        assertEquals("SOL_USDT", TradePairs.filterMarkets(markets, "sol/usdt")[0].symbol)
        assertEquals("ETH_USDT", TradePairs.filterMarkets(markets, "  eth  ")[0].symbol)
        assertTrue(TradePairs.filterMarkets(markets, "zzzz").isEmpty())
    }

    @Test
    fun `separadores equivalentes`() {
        for (consulta in listOf("btc-usdt", "btc/usdt", "btc_usdt")) {
            assertEquals("BTC_USDT", TradePairs.filterMarkets(markets, consulta)[0].symbol)
        }
    }
}
