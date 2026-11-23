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

// Cliente de MEXC contra un servidor de mentira: firma, envelope y errores.
// (V) docs/TRADE_DESK.md §9
class MexcTradeClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: MexcTradeClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = MexcTradeClient(
            apiKey = "mxckey",
            secret = "mxcsecret",
            baseUrl = server.url("/").toString(),
            clock = { 1763000000000L }
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `la consulta publica va con user agent de navegador`() = runBlocking {
        server.enqueue(MockResponse().setBody("{\"success\":true,\"data\":{\"lastPrice\":76830.5,\"riseFallRate\":1.25}}"))

        val ticker = client.ticker("BTCUSDT")

        assertEquals(76830.5, ticker.price, 0.0)
        assertEquals(125.0, ticker.changePct, 1e-9)
        assertEquals("BTCUSDT", ticker.symbol)

        val request = server.takeRequest()
        assertEquals("/api/v1/contract/ticker", request.path?.substringBefore('?'))
        assertEquals(
            "symbol=BTC_USDT",
            request.path?.substringAfter('?')?.let { java.net.URLDecoder.decode(it, "UTF-8") }
        )
        assertTrue(request.getHeader("User-Agent")!!.contains("Chrome"))
    }

    @Test
    fun `la consulta privada va firmada`() = runBlocking {
        server.enqueue(MockResponse().setBody("{\"success\":true,\"data\":[]}"))

        client.assets()

        val request = server.takeRequest()
        assertEquals("/api/v1/private/account/assets", request.path)
        assertEquals("mxckey", request.getHeader("ApiKey"))
        assertEquals("1763000000000", request.getHeader("Request-Time"))
        // firma del query vacio: apiKey + ts + ""
        assertEquals(
            "8259f96dd39ab47344265a70471672ea3790affb1ed92a82d11957252c0f23d4",
            request.getHeader("Signature")
        )
    }

    @Test
    fun `el post se firma sobre el body exacto`() = runBlocking {
        server.enqueue(MockResponse().setBody("{\"success\":true,\"data\":{\"orderId\":7}}"))

        val payload = com.google.gson.JsonObject().apply {
            addProperty("symbol", "BTC_USDT")
            addProperty("price", 76830.5)
            addProperty("vol", 2)
            addProperty("side", 1)
            addProperty("type", 5)
            addProperty("openType", 1)
            addProperty("leverage", 10)
            addProperty("externalOid", "abcdef0123456789abcdef01")
        }
        client.postJson("/api/v1/private/order/create", payload)

        val request = server.takeRequest()
        val body = request.body.readUtf8()
        assertEquals(
            "{\"symbol\":\"BTC_USDT\",\"price\":76830.5,\"vol\":2,\"side\":1," +
                "\"type\":5,\"openType\":1,\"leverage\":10,\"externalOid\":\"abcdef0123456789abcdef01\"}",
            body
        )
        assertEquals(
            "4576a6a9dbcb942e87c9eb26cc34fd5e2ac5a9e7ddd913687ce8a30ce0618897",
            request.getHeader("Signature")
        )
    }

    @Test
    fun `un error de negocio trae el texto de la tabla`() = runBlocking {
        server.enqueue(MockResponse().setBody("{\"success\":false,\"code\":401,\"message\":\"nope\"}"))

        try {
            client.assets()
            fail("debia fallar")
        } catch (e: TradeBrokerError) {
            assertEquals("Sesion no valida. Revisa la API key.", e.message)
            assertEquals(401, e.code)
        }
    }

    @Test
    fun `el error de ip trae el texto del whitelist`() = runBlocking {
        server.enqueue(MockResponse().setBody("{\"success\":false,\"code\":406}"))

        try {
            client.assets()
            fail("debia fallar")
        } catch (e: TradeBrokerError) {
            assertEquals(
                "Tu IP no esta autorizada en MEXC. Agrega la IP actual al whitelist de la key.",
                e.message
            )
        }
    }

    @Test
    fun `el waf de mexc se lee como bloqueo`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(403).setBody("<html>blocked</html>"))

        try {
            client.assets()
            fail("debia fallar")
        } catch (e: TradeBrokerError) {
            assertTrue(e.message!!.contains("WAF"))
        }
    }

    @Test
    fun `las posiciones se normalizan`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                "{\"success\":true,\"data\":[{\"symbol\":\"BTC_USDT\",\"positionType\":1," +
                    "\"holdVol\":2,\"holdAvgPrice\":76000,\"markPrice\":76830.5,\"unRealizedPnl\":12.3," +
                    "\"leverage\":10,\"liquidatePrice\":68000,\"openType\":1,\"positionId\":42," +
                    "\"totalFee\":0.1,\"holdFee\":0.02,\"createTime\":1763000000000}]}"
            )
        )

        val positions = client.positions()

        assertEquals(1, positions.size)
        val position = positions.first()
        assertEquals("BTCUSDT", position.symbol)
        assertEquals("LONG", position.side)
        assertEquals(2.0, position.qty, 0.0)
        assertEquals(76000.0, position.entryPrice, 0.0)
        assertEquals(12.3, position.pnl, 1e-9)
        assertEquals("Aislado", position.marginMode)
        assertEquals("42", position.positionId)
    }
}
