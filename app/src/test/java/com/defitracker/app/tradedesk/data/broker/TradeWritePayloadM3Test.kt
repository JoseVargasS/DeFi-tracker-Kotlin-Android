package com.defitracker.app.tradedesk.data.broker

import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.model.TradeMarginIntent
import com.defitracker.app.tradedesk.domain.model.TradeModifyIntent
import com.defitracker.app.tradedesk.domain.model.TradePosition
import com.defitracker.app.tradedesk.domain.model.TradeTpslIntent
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// Los payloads de escritura NUEVOS de M3: TP/SL, margen, cancelaciones y
// edicion de ordenes. Mismo estilo que TradeWritePayloadTest: MockWebServer,
// runBlocking y el body crudo del request.
class TradeWritePayloadM3Test {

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

    // --------------------------------------------------------------- clientes
    // Cliente nuevo por test: las caches de contrato viven en la instancia.
    private fun mexc() = MexcTradeClient(
        apiKey = "mxckey",
        secret = "mxcsecret",
        baseUrl = server.url("/").toString(),
        clock = { 1763000000000L }
    )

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

    // ---------------------------------------------------------------- helpers
    // El body del request, como objeto.
    private fun bodyDe(request: RecordedRequest): JsonObject =
        Gson().fromJson(request.body.readUtf8(), JsonObject::class.java)

    // El body del request, como array (MEXC cancela con arrays).
    private fun arrayDe(request: RecordedRequest): JsonArray =
        Gson().fromJson(request.body.readUtf8(), JsonArray::class.java)

    // La query del request, decodificada (BingX manda los POST en la query).
    private fun queryDe(request: RecordedRequest): Map<String, String> {
        val query = java.net.URLDecoder.decode(request.path!!.substringAfter('?'), "UTF-8")
        return query.split("&").associate { pair ->
            val index = pair.indexOf('=')
            pair.substring(0, index) to pair.substring(index + 1)
        }
    }

    private fun mexcOk(): MockResponse =
        MockResponse().setBody("{\"success\":true,\"data\":{}}")

    private fun ok(): MockResponse =
        MockResponse().setBody("{\"code\":0,\"data\":{}}")

    // Contrato de Bitunix: priceScale sale de `quotePrecision` (2).
    private fun bitunixContrato(): MockResponse = MockResponse().setBody(
        "{\"code\":0,\"data\":[{\"symbol\":\"BTCUSDT\",\"base\":\"BTC\",\"quote\":\"USDT\"," +
            "\"maxLeverage\":100,\"quotePrecision\":2,\"minTradeVolume\":0.001," +
            "\"basePrecision\":8,\"symbolStatus\":\"OPEN\"}]}"
    )

    // Contrato de BingX: priceScale sale de `pricePrecision` (2).
    private fun bingxContratos(): MockResponse = MockResponse().setBody(
        "{\"code\":0,\"data\":[{\"symbol\":\"BTC-USDT\",\"baseAsset\":\"BTC\"," +
            "\"quoteAsset\":\"USDT\",\"maxLeverage\":100,\"pricePrecision\":2," +
            "\"tradeMinQuantity\":0.001,\"tradeMinUSDT\":5}]}"
    )

    // ------------------------------------------------------------------- MEXC
    @Test
    fun `mexc coloca el tpsl con los tipos a mercado`() = runBlocking {
        server.enqueue(mexcOk())

        mexc().placeTpsl(
            TradeTpslIntent(
                exchange = TradeBrokers.MEXC,
                symbol = "BTCUSDT",
                positionId = "82372349872934",
                side = "LONG",
                qty = 2.0,
                tp = 68000.0,
                sl = 60000.0
            )
        )

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/private/stoporder/place", request.path)
        val body = bodyDe(request)
        // el positionId viaja como numero, no como texto
        assertTrue(body.get("positionId").asJsonPrimitive.isNumber)
        assertEquals(82372349872934L, body.get("positionId").asLong)
        assertTrue(body.get("vol").asJsonPrimitive.isNumber)
        assertEquals(2.0, body.get("vol").asDouble, 1e-9)
        assertEquals(1, body.get("lossTrend").asInt)
        assertEquals(1, body.get("profitTrend").asInt)
        assertEquals(0, body.get("priceProtect").asInt)
        // los dos niveles a mercado: type 0
        assertEquals(68000.0, body.get("takeProfitPrice").asDouble, 1e-9)
        assertEquals(0, body.get("takeProfitType").asInt)
        assertEquals(60000.0, body.get("stopLossPrice").asDouble, 1e-9)
        assertEquals(0, body.get("stopLossType").asInt)
    }

    @Test
    fun `mexc omite el lado del tpsl que no tiene precio`() = runBlocking {
        server.enqueue(mexcOk())

        mexc().placeTpsl(
            TradeTpslIntent(
                exchange = TradeBrokers.MEXC,
                symbol = "BTCUSDT",
                positionId = "82372349872934",
                side = "LONG",
                qty = 2.0,
                tp = 68000.0,
                sl = null
            )
        )

        val body = bodyDe(server.takeRequest())
        assertEquals(68000.0, body.get("takeProfitPrice").asDouble, 1e-9)
        assertEquals(0, body.get("takeProfitType").asInt)
        // sin SL no se manda ni el precio ni su tipo
        assertNull(body.get("stopLossPrice"))
        assertNull(body.get("stopLossType"))
    }

    @Test
    fun `mexc cancela ordenes con el array de ids como texto`() = runBlocking {
        server.enqueue(mexcOk())

        mexc().cancelOrders(listOf("111" to "BTCUSDT", "222" to "BTCUSDT"))

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/v1/private/order/cancel", request.path)
        // array de strings suelto, no {"orderIds": [...]}
        val body = arrayDe(request)
        assertEquals(2, body.size())
        assertTrue(body.get(0).asJsonPrimitive.isString)
        assertEquals("111", body.get(0).asString)
        assertEquals("222", body.get(1).asString)
    }

    @Test
    fun `mexc cancela el stop con un array de objetos`() = runBlocking {
        server.enqueue(mexcOk())

        mexc().cancelStop("82372349872934")

        val request = server.takeRequest()
        assertEquals("/api/v1/private/stoporder/cancel", request.path)
        // array de objetos con el id numerico
        val body = arrayDe(request)
        assertEquals(1, body.size())
        val item = body.get(0).asJsonObject
        assertTrue(item.get("stopPlanOrderId").asJsonPrimitive.isNumber)
        assertEquals(82372349872934L, item.get("stopPlanOrderId").asLong)
    }

    @Test
    fun `mexc cambia el margen con add y sub`() = runBlocking {
        server.enqueue(mexcOk())
        server.enqueue(mexcOk())
        val client = mexc()

        client.changeMargin(
            TradeMarginIntent(
                exchange = TradeBrokers.MEXC,
                symbol = "BTCUSDT",
                positionId = "82372349872934",
                side = "LONG",
                amount = 25.0,
                add = true
            )
        )
        client.changeMargin(
            TradeMarginIntent(
                exchange = TradeBrokers.MEXC,
                symbol = "BTCUSDT",
                positionId = "82372349872934",
                side = "LONG",
                amount = 12.5,
                add = false
            )
        )

        val anadir = server.takeRequest()
        assertEquals("/api/v1/private/position/change_margin", anadir.path)
        val cuerpoAnadir = bodyDe(anadir)
        assertEquals(82372349872934L, cuerpoAnadir.get("positionId").asLong)
        assertEquals(25.0, cuerpoAnadir.get("amount").asDouble, 1e-9)
        assertEquals("ADD", cuerpoAnadir.get("type").asString)

        val quitar = server.takeRequest()
        assertEquals("/api/v1/private/position/change_margin", quitar.path)
        val cuerpoQuitar = bodyDe(quitar)
        // en MEXC el amount va siempre positivo: el signo lo da el type
        assertEquals(12.5, cuerpoQuitar.get("amount").asDouble, 1e-9)
        assertEquals("SUB", cuerpoQuitar.get("type").asString)
    }

    @Test
    fun `mexc pone el reverse con el simbolo y el volumen de la posicion`() = runBlocking {
        server.enqueue(mexcOk())

        mexc().reverse(
            TradePosition(
                exchange = TradeBrokers.MEXC,
                symbol = "BTCUSDT",
                side = "LONG",
                qty = 2.0,
                entryPrice = 50000.0,
                markPrice = 51000.0,
                pnl = 20.0,
                leverage = 2,
                liqPrice = 45000.0,
                marginMode = "Aislado",
                tp = 0.0,
                sl = 0.0,
                positionId = "82372349872934",
                fee = 0.0,
                funding = 0.0,
                openedAt = 1763000000000L
            )
        )

        val request = server.takeRequest()
        assertEquals("/api/v1/private/position/reverse", request.path)
        val body = bodyDe(request)
        assertEquals("BTC_USDT", body.get("symbol").asString)
        assertTrue(body.get("positionId").asJsonPrimitive.isNumber)
        assertEquals(82372349872934L, body.get("positionId").asLong)
        assertTrue(body.get("vol").asJsonPrimitive.isNumber)
        assertEquals(2.0, body.get("vol").asDouble, 1e-9)
    }

    // ---------------------------------------------------------------- Bitunix
    @Test
    fun `bitunix coloca el tpsl a nivel de posicion sin qty`() = runBlocking {
        server.enqueue(bitunixContrato())
        server.enqueue(ok())

        bitunix().placeTpsl(
            TradeTpslIntent(
                exchange = TradeBrokers.BITUNIX,
                symbol = "BTCUSDT",
                positionId = "82372349872934",
                side = "LONG",
                qty = 2.0,
                tp = 68000.0,
                sl = 60000.0
            )
        )

        server.takeRequest() // el contrato del par (para la escala del precio)
        val request = server.takeRequest()
        assertEquals("/api/v1/futures/tpsl/position/place_order", request.path)
        val body = bodyDe(request)
        assertEquals("BTCUSDT", body.get("symbol").asString)
        // el positionId va como texto: son 18 digitos y no caben en un numero
        assertTrue(body.get("positionId").asJsonPrimitive.isString)
        assertEquals("82372349872934", body.get("positionId").asString)
        assertEquals("68000.00", body.get("tpPrice").asString)
        assertEquals("LAST_PRICE", body.get("tpStopType").asString)
        assertEquals("60000.00", body.get("slPrice").asString)
        assertEquals("LAST_PRICE", body.get("slStopType").asString)
        // es a nivel de posicion: no lleva cantidad
        assertNull(body.get("qty"))
    }

    @Test
    fun `bitunix cambia el margen con el importe en negativo al quitar`() = runBlocking {
        server.enqueue(ok())
        server.enqueue(ok())
        val client = bitunix()

        client.changeMargin(
            TradeMarginIntent(
                exchange = TradeBrokers.BITUNIX,
                symbol = "BTCUSDT",
                positionId = "82372349872934",
                side = "LONG",
                amount = 25.0,
                add = true
            )
        )
        client.changeMargin(
            TradeMarginIntent(
                exchange = TradeBrokers.BITUNIX,
                symbol = "BTCUSDT",
                positionId = "82372349872934",
                side = "LONG",
                amount = 25.0,
                add = false
            )
        )

        val anadir = server.takeRequest()
        assertEquals("/api/v1/futures/account/adjust_position_margin", anadir.path)
        val cuerpoAnadir = bodyDe(anadir)
        assertEquals("USDT", cuerpoAnadir.get("marginCoin").asString)
        assertTrue(cuerpoAnadir.get("amount").asJsonPrimitive.isString)
        assertEquals("25", cuerpoAnadir.get("amount").asString)
        assertEquals("BTCUSDT", cuerpoAnadir.get("symbol").asString)
        assertEquals("LONG", cuerpoAnadir.get("side").asString)

        val quitar = server.takeRequest()
        assertEquals("/api/v1/futures/account/adjust_position_margin", quitar.path)
        val cuerpoQuitar = bodyDe(quitar)
        assertEquals("USDT", cuerpoQuitar.get("marginCoin").asString)
        // Bitunix espera el signo en el importe
        assertEquals("-25", cuerpoQuitar.get("amount").asString)
        assertTrue(cuerpoQuitar.get("positionId").asJsonPrimitive.isString)
        assertEquals("82372349872934", cuerpoQuitar.get("positionId").asString)
    }

    @Test
    fun `bitunix agrupa la cancelacion por simbolo`() = runBlocking {
        server.enqueue(ok())
        server.enqueue(ok())

        bitunix().cancelOrders(
            listOf(
                "111" to "BTCUSDT",
                "222" to "BTCUSDT",
                "333" to "ETHUSDT"
            )
        )

        val bitcoin = server.takeRequest()
        assertEquals("/api/v1/futures/trade/cancel_orders", bitcoin.path)
        val cuerpoBitcoin = bodyDe(bitcoin)
        assertEquals("BTCUSDT", cuerpoBitcoin.get("symbol").asString)
        val listaBitcoin = cuerpoBitcoin.getAsJsonArray("orderList")
        assertEquals(2, listaBitcoin.size())
        assertEquals(
            "111",
            listaBitcoin.get(0).asJsonObject.get("orderId").asString
        )
        assertEquals(
            "222",
            listaBitcoin.get(1).asJsonObject.get("orderId").asString
        )

        val ether = server.takeRequest()
        assertEquals("/api/v1/futures/trade/cancel_orders", ether.path)
        val cuerpoEther = bodyDe(ether)
        assertEquals("ETHUSDT", cuerpoEther.get("symbol").asString)
        val listaEther = cuerpoEther.getAsJsonArray("orderList")
        assertEquals(1, listaEther.size())
        // el orderId va como texto
        assertTrue(
            listaEther.get(0).asJsonObject.get("orderId").asJsonPrimitive.isString
        )
        assertEquals(
            "333",
            listaEther.get(0).asJsonObject.get("orderId").asString
        )
    }

    @Test
    fun `bitunix modifica la orden con qty y precio como texto`() = runBlocking {
        server.enqueue(bitunixContrato())
        server.enqueue(ok())

        bitunix().modifyOrder(
            TradeModifyIntent(
                exchange = TradeBrokers.BITUNIX,
                symbol = "BTCUSDT",
                side = "LONG",
                orderId = "555",
                qty = 0.002,
                price = 50000.0
            )
        )

        server.takeRequest() // el contrato del par (escala del precio)
        val request = server.takeRequest()
        assertEquals("/api/v1/futures/trade/modify_order", request.path)
        val body = bodyDe(request)
        assertEquals("555", body.get("orderId").asString)
        assertEquals("BTCUSDT", body.get("symbol").asString)
        assertTrue(body.get("qty").asJsonPrimitive.isString)
        assertEquals("0.002", body.get("qty").asString)
        assertTrue(body.get("price").asJsonPrimitive.isString)
        assertEquals("50000.00", body.get("price").asString)
    }

    // ------------------------------------------------------------------ BingX
    @Test
    fun `bingx coloca el tpsl como dos ordenes condicionales`() = runBlocking {
        // 1) no hay condicionales vivas que cancelar
        server.enqueue(MockResponse().setBody("{\"code\":0,\"data\":[]}"))
        // 2) el catalogo de contratos (escala del stopPrice)
        server.enqueue(bingxContratos())
        // 3) y 4) una orden condicional por nivel
        server.enqueue(MockResponse().setBody("{\"code\":0,\"data\":{\"orderId\":\"9001\"}}"))
        server.enqueue(MockResponse().setBody("{\"code\":0,\"data\":{\"orderId\":\"9002\"}}"))

        bingx().placeTpsl(
            TradeTpslIntent(
                exchange = TradeBrokers.BINGX,
                symbol = "BTCUSDT",
                positionId = "77",
                side = "LONG",
                qty = 2.0,
                tp = 68000.0,
                sl = 60000.0
            )
        )

        val abiertas = server.takeRequest()
        assertEquals(
            "/openApi/swap/v2/trade/openOrders",
            abiertas.path?.substringBefore('?')
        )
        val contratos = server.takeRequest()
        assertEquals(
            "/openApi/swap/v2/quote/contracts",
            contratos.path?.substringBefore('?')
        )

        val takeProfit = server.takeRequest()
        assertEquals("POST", takeProfit.method)
        assertEquals(
            "/openApi/swap/v2/trade/order",
            takeProfit.path?.substringBefore('?')
        )
        // BingX manda los POST en la query, con el cuerpo vacio
        assertEquals(0L, takeProfit.body.size)
        val paramsTp = queryDe(takeProfit)
        assertEquals("BTC-USDT", paramsTp["symbol"])
        // un LONG cierra vendiendo
        assertEquals("SELL", paramsTp["side"])
        assertEquals("LONG", paramsTp["positionSide"])
        assertEquals("TAKE_PROFIT_MARKET", paramsTp["type"])
        assertEquals("68000.00", paramsTp["stopPrice"])
        assertEquals("2", paramsTp["quantity"])
        assertEquals("true", paramsTp["closePosition"])
        assertEquals("MARK_PRICE", paramsTp["workingType"])
        // closePosition y reduceOnly no se pueden combinar
        assertNull(paramsTp["reduceOnly"])

        val stopLoss = server.takeRequest()
        assertEquals("POST", stopLoss.method)
        assertEquals(
            "/openApi/swap/v2/trade/order",
            stopLoss.path?.substringBefore('?')
        )
        val paramsSl = queryDe(stopLoss)
        assertEquals("BTC-USDT", paramsSl["symbol"])
        assertEquals("STOP_MARKET", paramsSl["type"])
        assertEquals("60000.00", paramsSl["stopPrice"])
        assertEquals("2", paramsSl["quantity"])
        assertEquals("true", paramsSl["closePosition"])
        assertEquals("MARK_PRICE", paramsSl["workingType"])
        assertNull(paramsSl["reduceOnly"])
    }

    @Test
    fun `bingx cambia el margen con type 1 y 2`() = runBlocking {
        server.enqueue(ok())
        server.enqueue(ok())
        val client = bingx()

        client.changeMargin(
            TradeMarginIntent(
                exchange = TradeBrokers.BINGX,
                symbol = "BTCUSDT",
                positionId = "77",
                side = "LONG",
                amount = 25.0,
                add = true
            )
        )
        client.changeMargin(
            TradeMarginIntent(
                exchange = TradeBrokers.BINGX,
                symbol = "BTCUSDT",
                positionId = "77",
                side = "SHORT",
                amount = 10.0,
                add = false
            )
        )

        val anadir = server.takeRequest()
        assertEquals(
            "/openApi/swap/v2/trade/positionMargin",
            anadir.path?.substringBefore('?')
        )
        val paramsAnadir = queryDe(anadir)
        assertEquals("BTC-USDT", paramsAnadir["symbol"])
        assertEquals("25.0", paramsAnadir["amount"])
        assertEquals("1", paramsAnadir["type"])
        assertEquals("LONG", paramsAnadir["positionSide"])

        val quitar = server.takeRequest()
        assertEquals(
            "/openApi/swap/v2/trade/positionMargin",
            quitar.path?.substringBefore('?')
        )
        val paramsQuitar = queryDe(quitar)
        assertEquals("BTC-USDT", paramsQuitar["symbol"])
        // el importe va siempre positivo: el sentido lo da el type
        assertEquals("10.0", paramsQuitar["amount"])
        assertEquals("2", paramsQuitar["type"])
        assertEquals("SHORT", paramsQuitar["positionSide"])
    }
}
