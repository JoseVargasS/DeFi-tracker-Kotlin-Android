package com.defitracker.app.tradedesk.data.broker

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

// Cliente de Bitunix contra un servidor de mentira: firma doble SHA-256,
// envelope `code` y filas normalizadas.
// (V) docs/TRADE_DESK.md §9
class BitunixTradeClientTest {

    private lateinit var server: MockWebServer
    private lateinit var client: BitunixTradeClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = BitunixTradeClient(
            apiKey = "buKey",
            secret = "buSecret",
            baseUrl = server.url("/").toString(),
            clock = { 1763000000000L },
            nonce = { "abc123def456" }
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `la consulta va firmada con el doble sha y los params sin separadores`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"data\":{\"tickers\":[{\"symbol\":\"BTCUSDT\",\"lastPrice\":76830.5,\"open\":76000}]}}"
            )
        )

        val ticker = client.ticker("BTC_USDT")

        assertEquals(76830.5, ticker.price, 0.0)
        assertEquals(1.0927631578947368, ticker.changePct, 1e-9)

        val request = server.takeRequest()
        assertEquals("/api/v1/futures/market/tickers", request.path?.substringBefore('?'))
        assertEquals("buKey", request.getHeader("api-key"))
        assertEquals("abc123def456", request.getHeader("nonce"))
        assertEquals("1763000000000", request.getHeader("timestamp"))
        assertEquals(
            "8886a422c661d9bf855c01d3e6c7f03bdf2ad389c0ab96982b9d715014a00ef4",
            request.getHeader("sign")
        )
        assertTrue(request.getHeader("User-Agent")!!.contains("Chrome"))
    }

    // El endpoint real contesta `data` como lista suelta (comprobado contra
    // fapi.bitunix.com): con el parseo que solo aceptaba objetos la tarjeta se
    // quedaba sin precio para siempre.
    @Test
    fun `el ticker real llega como lista suelta`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"msg\":\"Success\",\"data\":[{\"symbol\":\"BTCUSDT\"," +
                    "\"markPrice\":\"63458.2\",\"lastPrice\":\"63462.1\",\"open\":\"64632\"}]}"
            )
        )

        val ticker = client.ticker("BTC_USDT")

        assertEquals(63462.1, ticker.price, 0.0)
        // (63462.1 - 64632) / 64632 * 100
        assertEquals(-1.81009407, ticker.changePct, 1e-8)
    }

    @Test
    fun `las posiciones llevan la firma aunque las publique el mismo endpoint`() = runBlocking {
        server.enqueue(MockResponse().setBody("{\"code\":0,\"data\":[]}"))

        client.positions()

        val request = server.takeRequest()
        assertEquals("buKey", request.getHeader("api-key"))
        assertEquals("abc123def456", request.getHeader("nonce"))
        assertTrue(request.getHeader("sign")!!.length == 64)
    }

    @Test
    fun `sin key las peticiones publicas salen sin cabeceras`() = runBlocking {
        val sinKey = BitunixTradeClient(
            apiKey = "",
            secret = "",
            baseUrl = server.url("/").toString(),
            clock = { 1763000000000L },
            nonce = { "abc123def456" }
        )
        server.enqueue(MockResponse().setBody("{\"code\":0,\"data\":[]}"))

        sinKey.contracts()

        assertNull(server.takeRequest().getHeader("api-key"))
    }

    @Test
    fun `el error de negocio mira el cuerpo y no el status`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("{\"code\":10007,\"msg\":\"Signature Error\"}")
        )

        try {
            client.positions()
            fail("debia fallar")
        } catch (e: TradeBrokerError) {
            assertEquals("10007: Signature Error", e.message)
        }
    }

    @Test
    fun `las posiciones se normalizan a la forma de la mesa`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"data\":[{\"symbol\":\"BTCUSDT\",\"side\":\"BUY\",\"qty\":0.001," +
                    "\"avgOpenPrice\":76000,\"markPrice\":76830.5,\"unrealizedPNL\":0.83," +
                    "\"leverage\":10,\"liqPrice\":68000,\"positionId\":9,\"fee\":-0.02," +
                    "\"funding\":-0.01,\"ctime\":\"1763000000000\"}]}"
            )
        )

        val positions = client.positions()

        assertEquals(1, positions.size)
        val position = positions.first()
        assertEquals("BTCUSDT", position.symbol)
        assertEquals("LONG", position.side)
        assertEquals(0.001, position.qty, 1e-12)
        assertEquals(76000.0, position.entryPrice, 0.0)
        assertEquals(0.83, position.pnl, 1e-9)
        assertEquals(0.02, position.fee, 1e-9)
        assertEquals(0.01, position.funding, 1e-9)
    }

    @Test
    fun `un financiamiento recibido queda negativo en el convenio de costo`() = runBlocking {
        // verificado en device: Bitunix lo manda firmado, +0,6354 = te pagaron
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"data\":[{\"symbol\":\"BTCUSDT\",\"side\":\"SELL\",\"qty\":0.5," +
                    "\"avgOpenPrice\":60000,\"markPrice\":60100,\"unrealizedPNL\":10," +
                    "\"leverage\":10,\"liqPrice\":68000,\"positionId\":9,\"fee\":-0.99711024," +
                    "\"funding\":0.6353999434272,\"ctime\":\"1763000000000\"}]}"
            )
        )

        val position = client.positions().first()

        // costo: la comision pagada es positiva y lo recibido negativo, para que
        // el neto reste lo uno y sume lo otro
        assertEquals(0.99711024, position.fee, 1e-9)
        assertEquals(-0.6353999434272, position.funding, 1e-9)
        assertEquals("9", position.positionId)
    }

    @Test
    fun `el funding de bitunix viene en porcentaje y se divide entre cien`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"data\":{\"fundingRate\":\"0.01\",\"nextFundingTime\":1763000000000,\"fundingInterval\":8}}"
            )
        )

        val funding = client.funding("BTCUSDT")

        assertEquals(0.0001, funding.rate, 1e-12)
        assertEquals(1763000000.0, funding.nextAtSeconds, 0.0)
        assertEquals(8, funding.cycleHours)
    }

    @Test
    fun `el historial distingue abrir de cerrar por reduceOnly`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"data\":[" +
                    "{\"symbol\":\"BTCUSDT\",\"side\":\"BUY\",\"qty\":0.001,\"avgPrice\":76000," +
                    "\"profit\":0,\"totalFee\":0.02,\"reduceOnly\":false,\"ctime\":\"1763000000000\"}," +
                    "{\"symbol\":\"BTCUSDT\",\"side\":\"SELL\",\"qty\":0.001,\"avgPrice\":77000," +
                    "\"profit\":1.0,\"totalFee\":0.02,\"reduceOnly\":true,\"ctime\":\"1763000100000\"}]}"
            )
        )

        val history = client.history()

        assertEquals(2, history.size)
        // abrir long: side 1
        assertEquals(1, history[0].side)
        assertEquals(false, history[0].reduceOnly)
        // cerrar long: side 4
        assertEquals(4, history[1].side)
        assertEquals(true, history[1].reduceOnly)
    }
}
