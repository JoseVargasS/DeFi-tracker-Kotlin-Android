package com.defitracker.app.tradedesk.data.broker

import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.model.TradeCloseIntent
import com.defitracker.app.tradedesk.domain.model.TradeOpenIntent
import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// Los payloads de escritura de los tres brokers: lo que sale por el cable.
// (V) plan §4.2, §4.3, §4.4 y §10.3
class TradeWritePayloadTest {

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

    // El body del request, como objeto.
    private fun bodyDe(request: okhttp3.mockwebserver.RecordedRequest): JsonObject =
        Gson().fromJson(request.body.readUtf8(), JsonObject::class.java)

    // ------------------------------------------------------------------- MEXC
    @Test
    fun `mexc abre con el payload que espera el broker`() = runBlocking {
        val client = MexcTradeClient(
            apiKey = "mxckey",
            secret = "mxcsecret",
            baseUrl = server.url("/").toString(),
            clock = { 1763000000000L }
        )
        server.enqueue(
            MockResponse().setBody(
                "{\"success\":true,\"data\":{\"symbol\":\"BTC_USDT\",\"baseCoin\":\"BTC\"," +
                    "\"quoteCoin\":\"USDT\",\"contractSize\":1,\"maxLeverage\":100,\"priceScale\":2," +
                    "\"minVol\":1,\"volUnit\":1,\"volScale\":0,\"maxVol\":1000}}"
            )
        )
        server.enqueue(MockResponse().setBody("{\"success\":true,\"data\":{\"orderId\":77}}"))

        val resultado = client.openOrder(
            TradeOpenIntent(
                exchange = TradeBrokers.MEXC,
                symbol = "BTCUSDT",
                side = "LONG",
                notional = 100000.0,
                leverage = 1,
                openType = 1,
                refPrice = 50000.0
            )
        )

        assertEquals("77", resultado.orderId)
        assertEquals(2.0, resultado.qty, 1e-12)

        server.takeRequest() // el contrato del par
        val request = server.takeRequest()
        assertEquals("/api/v1/private/order/create", request.path)
        val body = bodyDe(request)
        assertEquals("BTC_USDT", body.get("symbol").asString)
        assertEquals(1, body.get("side").asInt)
        assertEquals(5, body.get("type").asInt)
        assertEquals(1, body.get("openType").asInt)
        assertEquals(1, body.get("leverage").asInt)
        assertEquals(2, body.get("vol").asInt)
        assertEquals(50000.0, body.get("price").asDouble, 1e-9)
        // el externalOid es el idempotente: 24 hex
        assertTrue(body.get("externalOid").asString.matches(Regex("[0-9a-f]{24}")))
    }

    // ---------------------------------------------------------------- Bitunix
    @Test
    fun `bitunix pone el apalancamiento y manda la orden firmada`() = runBlocking {
        val client = BitunixTradeClient(
            apiKey = "buKey",
            secret = "buSecret",
            baseUrl = server.url("/").toString(),
            clock = { 1763000000000L },
            nonce = { "abc123def456" }
        )
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"data\":[{\"symbol\":\"BTCUSDT\",\"base\":\"BTC\",\"quote\":\"USDT\"," +
                    "\"maxLeverage\":100,\"quotePrecision\":2,\"minTradeVolume\":0.001," +
                    "\"basePrecision\":8,\"symbolStatus\":\"OPEN\"}]}"
            )
        )
        server.enqueue(MockResponse().setBody("{\"code\":0,\"data\":{}}"))
        server.enqueue(MockResponse().setBody("{\"code\":0,\"data\":{\"positionMode\":\"HEDGE\"}}"))
        server.enqueue(MockResponse().setBody("{\"code\":0,\"data\":{\"orderId\":\"55\"}}"))

        val resultado = client.openOrder(
            TradeOpenIntent(
                exchange = TradeBrokers.BITUNIX,
                symbol = "BTCUSDT",
                side = "LONG",
                notional = 100.0,
                leverage = 1,
                openType = 1,
                refPrice = 50000.0
            )
        )

        assertEquals("55", resultado.orderId)
        assertEquals(0.002, resultado.qty, 1e-12)

        server.takeRequest() // el contrato del par
        val apalancamiento = server.takeRequest()
        assertEquals("/api/v1/futures/account/change_leverage", apalancamiento.path)
        val cuerpoApalancamiento = bodyDe(apalancamiento)
        assertEquals("BTCUSDT", cuerpoApalancamiento.get("symbol").asString)
        assertEquals(1, cuerpoApalancamiento.get("leverage").asInt)
        assertEquals("USDT", cuerpoApalancamiento.get("marginCoin").asString)

        server.takeRequest() // el modo de posicion

        val orden = server.takeRequest()
        assertEquals("/api/v1/futures/trade/place_order", orden.path)
        assertEquals("buKey", orden.getHeader("api-key"))
        val body = bodyDe(orden)
        assertEquals("BTCUSDT", body.get("symbol").asString)
        assertEquals("0.002", body.get("qty").asString)
        assertEquals("BUY", body.get("side").asString)
        assertEquals("MARKET", body.get("orderType").asString)
        // en modo HEDGE la orden dice que es apertura
        assertEquals("OPEN", body.get("tradeSide").asString)
    }

    // ------------------------------------------------------------------ BingX
    @Test
    fun `bingx manda el post en la query y sin content type`() = runBlocking {        val client = BingxTradeClient(
            apiKey = "bxKey",
            secret = "bxSecret",
            baseUrl = server.url("/").toString(),
            clock = { 1763000000000L }
        )
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"data\":[{\"symbol\":\"BTC-USDT\",\"baseAsset\":\"BTC\"," +
                    "\"quoteAsset\":\"USDT\",\"maxLeverage\":100,\"pricePrecision\":2," +
                    "\"tradeMinQuantity\":0.001,\"tradeMinUSDT\":5}]}"
            )
        )
        server.enqueue(MockResponse().setBody("{\"code\":0,\"data\":{}}"))
        server.enqueue(MockResponse().setBody("{\"code\":0,\"data\":{\"orderId\":\"99\"}}"))

        val resultado = client.openOrder(
            TradeOpenIntent(
                exchange = TradeBrokers.BINGX,
                symbol = "BTCUSDT",
                side = "LONG",
                notional = 100.0,
                leverage = 1,
                openType = 1,
                refPrice = 50000.0
            )
        )

        assertEquals("99", resultado.orderId)
        assertEquals(0.002, resultado.qty, 1e-12)

        server.takeRequest() // el catalogo de contratos
        server.takeRequest() // el apalancamiento

        val orden = server.takeRequest()
        assertEquals("/openApi/swap/v2/trade/order", orden.path?.substringBefore('?'))
        // con Content-Type el broker responde 109400
        assertNull(orden.getHeader("Content-Type"))
        val query = java.net.URLDecoder.decode(orden.path!!.substringAfter('?'), "UTF-8")
        val params = query.split("&").associate { pair ->
            val index = pair.indexOf('=')
            pair.substring(0, index) to pair.substring(index + 1)
        }
        assertEquals("BTC-USDT", params["symbol"])
        assertEquals("BUY", params["side"])
        assertEquals("LONG", params["positionSide"])
        assertEquals("MARKET", params["type"])
        assertEquals("0.002", params["quantity"])
        assertEquals("1763000000000", params["timestamp"])
        assertTrue(params["signature"]!!.length == 64)
    }

    // ------------------------------------------------------------------ cierres
    @Test
    fun `mexc cierra con el lado contrario y el volumen pedido`() = runBlocking {
        val client = MexcTradeClient(
            apiKey = "mxckey",
            secret = "mxcsecret",
            baseUrl = server.url("/").toString(),
            clock = { 1763000000000L }
        )
        server.enqueue(
            MockResponse().setBody(
                "{\"success\":true,\"data\":{\"symbol\":\"BTC_USDT\",\"baseCoin\":\"BTC\"," +
                    "\"quoteCoin\":\"USDT\",\"contractSize\":1,\"maxLeverage\":100,\"priceScale\":2," +
                    "\"minVol\":1,\"volUnit\":1,\"volScale\":0,\"maxVol\":1000}}"
            )
        )
        server.enqueue(MockResponse().setBody("{\"success\":true,\"data\":{\"orderId\":91}}"))

        val resultado = client.closeOrder(
            TradeCloseIntent(
                exchange = TradeBrokers.MEXC,
                symbol = "BTCUSDT",
                positionId = "77",
                side = "LONG",
                qty = 2.0,
                holdQty = 5.0,
                // cruzado en la posicion: el cierre lo hereda
                openType = 2,
                refPrice = 50000.0
            )
        )

        assertEquals("91", resultado.orderId)
        server.takeRequest() // el contrato del par
        val request = server.takeRequest()
        assertEquals("/api/v1/private/order/create", request.path)
        val body = bodyDe(request)
        assertEquals("BTC_USDT", body.get("symbol").asString)
        // 4 cierra long
        assertEquals(4, body.get("side").asInt)
        assertEquals(5, body.get("type").asInt)
        assertEquals(2, body.get("openType").asInt)
        assertEquals(2, body.get("vol").asInt)
        assertEquals(50000.0, body.get("price").asDouble, 1e-9)
    }

    @Test
    fun `bitunix cierra todo el volumen con el atajo del broker`() = runBlocking {
        val client = BitunixTradeClient(
            apiKey = "buKey",
            secret = "buSecret",
            baseUrl = server.url("/").toString(),
            clock = { 1763000000000L },
            nonce = { "abc123def456" }
        )
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"data\":[{\"symbol\":\"BTCUSDT\",\"base\":\"BTC\",\"quote\":\"USDT\"," +
                    "\"maxLeverage\":100,\"quotePrecision\":2,\"minTradeVolume\":0.001," +
                    "\"basePrecision\":8,\"symbolStatus\":\"OPEN\"}]}"
            )
        )
        server.enqueue(MockResponse().setBody("{\"code\":0,\"data\":{}}"))

        val resultado = client.closeOrder(
            TradeCloseIntent(
                exchange = TradeBrokers.BITUNIX,
                symbol = "BTCUSDT",
                positionId = "9931",
                side = "LONG",
                // sin volumen ni precio = cerrar todo a mercado
                qty = 0.0,
                holdQty = 0.002,
                openType = 1,
                refPrice = 50000.0
            )
        )

        assertEquals("9931", resultado.orderId)
        server.takeRequest() // el contrato del par
        val request = server.takeRequest()
        assertEquals("/api/v1/futures/trade/flash_close_position", request.path)
        val body = bodyDe(request)
        // el id va como texto: son 18 digitos y no caben en un numero
        assertEquals("9931", body.get("positionId").asString)
    }

    @Test
    fun `bingx cierra al lado contrario sin reduce only en hedge`() = runBlocking {
        val client = BingxTradeClient(
            apiKey = "bxKey",
            secret = "bxSecret",
            baseUrl = server.url("/").toString(),
            clock = { 1763000000000L }
        )
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"data\":[{\"symbol\":\"BTC-USDT\",\"baseAsset\":\"BTC\"," +
                    "\"quoteAsset\":\"USDT\",\"maxLeverage\":100,\"pricePrecision\":2," +
                    "\"tradeMinQuantity\":0.001,\"tradeMinUSDT\":5}]}"
            )
        )
        server.enqueue(MockResponse().setBody("{\"code\":0,\"data\":{\"orderId\":\"77\"}}"))

        val resultado = client.closeOrder(
            TradeCloseIntent(
                exchange = TradeBrokers.BINGX,
                symbol = "BTCUSDT",
                positionId = "77",
                side = "SHORT",
                qty = 0.002,
                holdQty = 0.004,
                openType = 1,
                refPrice = 50000.0
            )
        )

        assertEquals("77", resultado.orderId)
        server.takeRequest() // el catalogo de contratos
        val orden = server.takeRequest()
        assertEquals("/openApi/swap/v2/trade/order", orden.path?.substringBefore('?'))
        val query = java.net.URLDecoder.decode(orden.path!!.substringAfter('?'), "UTF-8")
        val params = query.split("&").associate { pair ->
            val index = pair.indexOf('=')
            pair.substring(0, index) to pair.substring(index + 1)
        }
        assertEquals("BTC-USDT", params["symbol"])
        // cerrar un SHORT es comprar
        assertEquals("BUY", params["side"])
        assertEquals("SHORT", params["positionSide"])
        assertEquals("MARKET", params["type"])
        assertEquals("0.002", params["quantity"])
        // en HEDGE el broker responde 109400 si va reduceOnly
        assertNull(params["reduceOnly"])
    }
}
