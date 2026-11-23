package com.defitracker.app.tradedesk.data.broker

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

// Cliente de BingX contra un servidor de mentira: firma en la query, envelope
// `code` y error de IP.
// (V) docs/TRADE_DESK.md §9
class BingxTradeClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: BingxTradeClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = BingxTradeClient(
            apiKey = "bxKey",
            secret = "bxSecret",
            baseUrl = server.url("/").toString(),
            clock = { 1763000000000L }
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `la consulta publica va sin firmar`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"data\":{\"ticker\":[{\"symbol\":\"BTC-USDT\",\"lastPrice\":76830.5,\"openPrice\":76000}]}}"
            )
        )

        val ticker = client.ticker("BTCUSDT")

        assertEquals(76830.5, ticker.price, 0.0)
        assertEquals(1.0927631578947368, ticker.changePct, 1e-9)

        val request = server.takeRequest()
        assertEquals("/openApi/swap/v2/quote/ticker", request.path?.substringBefore('?'))
        // el ticker publico no va firmado: sin key y sin signature
        assertEquals(null, request.getHeader("X-BX-APIKEY"))
        assertTrue(request.path!!.substringAfter('?').contains("symbol=BTC-USDT"))
        assertTrue(request.getHeader("User-Agent")!!.contains("Chrome"))
    }

    @Test
    fun `las consultas privadas llevan la firma con el timestamp al final`() = runBlocking {
        server.enqueue(MockResponse().setBody("{\"code\":0,\"data\":[]}"))

        client.positions()

        val request = server.takeRequest()
        val query = request.path!!.substringAfter('?')
        val params = query.split("&").associate { pair ->
            val index = pair.indexOf('=')
            pair.substring(0, index) to pair.substring(index + 1)
        }
        assertEquals("1763000000000", params["timestamp"])
        // query firmado: timestamp=1763000000000 (sin otros params)
        assertEquals(
            "29d99c8737bcb371556da42e4e29c03decf1433f4badaa0f0fca389a0c423eee",
            params["signature"]
        )
        assertEquals("bxKey", request.getHeader("X-BX-APIKEY"))
    }

    @Test
    fun `el error de ip trae el texto del whitelist`() = runBlocking {
        server.enqueue(
            MockResponse().setBody("{\"code\":\"100419\",\"msg\":\"ip not authorized\"}")
        )

        try {
            client.positions()
            fail("debia fallar")
        } catch (e: TradeBrokerError) {
            assertEquals(
                "Tu IP no esta autorizada en BingX. Agrega la IP actual al whitelist de la key.",
                e.message
            )
        }
    }

    @Test
    fun `las posiciones se normalizan a la forma de la mesa`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"data\":[{\"symbol\":\"BTC-USDT\",\"positionAmt\":-0.001," +
                    "\"avgPrice\":76000,\"markPrice\":76830.5,\"unrealizedProfit\":-0.83," +
                    "\"leverage\":\"10X\",\"liquidationPrice\":82000,\"marginMode\":\"CROSSED\"," +
                    "\"positionId\":\"7\",\"updateTime\":1763000000000}]}"
            )
        )

        val positions = client.positions()

        assertEquals(1, positions.size)
        val position = positions.first()
        assertEquals("BTCUSDT", position.symbol)
        assertEquals("SHORT", position.side)
        assertEquals(0.001, position.qty, 1e-12)
        assertEquals(76000.0, position.entryPrice, 0.0)
        assertEquals(-0.83, position.pnl, 1e-9)
        assertEquals(10, position.leverage)
        assertEquals("Cruzado", position.marginMode)
        assertEquals("7", position.positionId)
    }

    @Test
    fun `el balance viene envuelto en un objeto`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"data\":{\"balance\":{\"asset\":\"USDT\",\"balance\":500.0," +
                    "\"equity\":512.3,\"availableMargin\":480.0,\"unrealizedProfit\":12.3}}}"
            )
        )

        val assets = client.assets()

        assertEquals(1, assets.size)
        assertEquals("USDT", assets.first().asset)
        assertEquals(512.3, assets.first().equity, 1e-9)
        assertEquals(480.0, assets.first().available, 1e-9)
    }
}
