package com.defitracker.app.tradedesk.data.broker

import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

// Modo de margen de Bitunix y BingX: leer el vigente y cambiarlo antes de abrir.
// MEXC no tiene endpoint: lo lleva en el `openType` de la orden.
// (V) docs/TRADE_DESK.md §4
class TradeMarginModePayloadTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun bodyDe(request: okhttp3.mockwebserver.RecordedRequest): JsonObject =
        Gson().fromJson(request.body.readUtf8(), JsonObject::class.java)

    private fun paramsDe(path: String): Map<String, String> =
        java.net.URLDecoder.decode(path.substringAfter('?'), "UTF-8")
            .split("&")
            .associate { pair ->
                val index = pair.indexOf('=')
                pair.substring(0, index) to pair.substring(index + 1)
            }

    private fun bitunix() = BitunixTradeClient(
        apiKey = "buKey",
        secret = "buSecret",
        baseUrl = server.url("/").toString(),
        clock = { 1763000000000L },
        nonce = { "abc123def456" }
    )

    private fun bingx() = BingxTradeClient(
        apiKey = "bxKey",
        secret = "bxSecret",
        baseUrl = server.url("/").toString(),
        clock = { 1763000000000L }
    )

    // ---------------------------------------------------------------- Bitunix
    @Test
    fun `bitunix lee el modo de margen del par`() = runBlocking {
        server.enqueue(MockResponse().setBody("{\"code\":0,\"data\":{\"marginMode\":\"CROSS\"}}"))

        val modo = bitunix().marginMode("BTCUSDT")

        assertEquals("Cruzado", modo)
        val request = server.takeRequest()
        assertEquals("/api/v1/futures/account/get_leverage_margin_mode", request.path?.substringBefore('?'))
        val params = paramsDe(request.path!!)
        assertEquals("BTCUSDT", params["symbol"])
        assertEquals("USDT", params["marginCoin"])
    }

    @Test
    fun `bitunix cambia el modo con el payload que espera el broker`() = runBlocking {
        server.enqueue(MockResponse().setBody("{\"code\":0,\"data\":{}}"))

        bitunix().setMarginMode("BTCUSDT", "Aislado")

        val request = server.takeRequest()
        assertEquals("/api/v1/futures/account/change_margin_mode", request.path)
        val body = bodyDe(request)
        assertEquals("ISOLATION", body.get("marginMode").asString)
        assertEquals("BTCUSDT", body.get("symbol").asString)
        assertEquals("USDT", body.get("marginCoin").asString)
    }

    @Test
    fun `bitunix cruzado viaja como CROSS`() = runBlocking {
        server.enqueue(MockResponse().setBody("{\"code\":0,\"data\":{}}"))

        bitunix().setMarginMode("BTC_USDT", "Cruzado")

        val body = bodyDe(server.takeRequest())
        assertEquals("CROSS", body.get("marginMode").asString)
        assertEquals("BTCUSDT", body.get("symbol").asString)
    }

    @Test
    fun `bitunix sin modo en la respuesta es un error visible`() = runBlocking {
        server.enqueue(MockResponse().setBody("{\"code\":0,\"data\":{}}"))

        val error = runCatching { bitunix().marginMode("BTCUSDT") }.exceptionOrNull()

        assertEquals(true, error is TradeBrokerError)
    }

    // ------------------------------------------------------------------ BingX
    @Test
    fun `bingx lee el modo de margen del par`() = runBlocking {
        server.enqueue(MockResponse().setBody("{\"code\":0,\"data\":{\"marginType\":\"CROSSED\"}}"))

        val modo = bingx().marginMode("BTCUSDT")

        assertEquals("Cruzado", modo)
        val request = server.takeRequest()
        assertEquals("/openApi/swap/v2/trade/marginType", request.path?.substringBefore('?'))
        assertEquals("BTC-USDT", paramsDe(request.path!!)["symbol"])
    }

    @Test
    fun `bingx cambia el modo en la query y sin content type`() = runBlocking {
        server.enqueue(MockResponse().setBody("{\"code\":0,\"data\":{}}"))

        bingx().setMarginMode("BTCUSDT", "Aislado")

        val request = server.takeRequest()
        assertEquals("/openApi/swap/v2/trade/marginType", request.path?.substringBefore('?'))
        // con Content-Type el broker responde 109400
        assertNull(request.getHeader("Content-Type"))
        val params = paramsDe(request.path!!)
        assertEquals("BTC-USDT", params["symbol"])
        assertEquals("ISOLATED", params["marginType"])
        assertEquals("1763000000000", params["timestamp"])
    }

    @Test
    fun `bingx cruzado viaja como CROSSED`() = runBlocking {
        server.enqueue(MockResponse().setBody("{\"code\":0,\"data\":{}}"))

        bingx().setMarginMode("BTC_USDT", "Cruzado")

        assertEquals("CROSSED", paramsDe(server.takeRequest().path!!)["marginType"])
    }

    @Test
    fun `bingx sin modo en la respuesta es un error visible`() = runBlocking {
        server.enqueue(MockResponse().setBody("{\"code\":0,\"data\":{}}"))

        val error = runCatching { bingx().marginMode("BTCUSDT") }.exceptionOrNull()

        assertEquals(true, error is TradeBrokerError)
    }
}
