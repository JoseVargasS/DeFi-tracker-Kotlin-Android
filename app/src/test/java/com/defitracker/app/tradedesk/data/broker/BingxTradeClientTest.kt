package com.defitracker.app.tradedesk.data.broker

import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.model.TradeTpslIntent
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
        // sin posiciones cerradas no habria income, pero si hay posicion se pide
        server.enqueue(MockResponse().setBody("{\"code\":0,\"data\":[]}"))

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
    fun `la tasa de funding viene del premium index publico`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"data\":{\"symbol\":\"BTC-USDT\",\"markPrice\":69836.0," +
                    "\"lastFundingRate\":\"0.00010000\",\"nextFundingTime\":1773907200000," +
                    "\"fundingIntervalHours\":8}}"
            )
        )

        val funding = client.funding("BTCUSDT")

        assertEquals(0.0001, funding.rate, 1e-9)
        assertEquals(1773907200.0, funding.nextAtSeconds, 0.0)
        assertEquals(8, funding.cycleHours)
        // el premiumIndex es publico: va sin firmar
        val request = server.takeRequest()
        assertEquals(null, request.getHeader("X-BX-APIKEY"))
        assertTrue(request.path!!.contains("symbol=BTC-USDT"))
        assertTrue(request.path!!.contains("signature=").not())
    }

    @Test
    fun `el fee y el funding de la posicion se suman del income`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"data\":[{\"symbol\":\"BTC-USDT\",\"positionAmt\":0.5," +
                    "\"avgPrice\":60000,\"markPrice\":60100,\"unrealizedProfit\":10," +
                    "\"positionSide\":\"LONG\",\"positionId\":\"7\",\"marginMode\":\"ISOLATED\"," +
                    "\"updateTime\":1763000000000}]}"
            )
        )
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"data\":[" +
                    "{\"symbol\":\"BTC-USDT\",\"incomeType\":\"TRADING_FEE\",\"income\":\"-0.12\"," +
                    "\"asset\":\"USDT\",\"time\":1763000000000}," +
                    "{\"symbol\":\"BTC-USDT\",\"incomeType\":\"FUNDING_FEE\",\"income\":\"0.63539994\"," +
                    "\"asset\":\"USDT\",\"time\":1763000000000}," +
                    // otros tipos de flujo no son costo de la posicion
                    "{\"symbol\":\"BTC-USDT\",\"incomeType\":\"TRANSFER\",\"income\":\"900\"," +
                    "\"asset\":\"USDT\",\"time\":1763000000000}]}"
            )
        )

        val position = client.positions().first()

        // convenio de costo: la comision pagada es positiva y el financiamiento
        // recibido queda negativo (suma al neto), igual que MEXC y Bitunix
        assertEquals(0.12, position.fee, 1e-9)
        assertEquals(-0.63539994, position.funding, 1e-9)
        // el income se pidio firmado, por el par y con tope de filas (la primera
        // consulta de la tanda es la de posiciones)
        server.takeRequest()
        val request = server.takeRequest()
        assertEquals("/openApi/swap/v2/user/income", request.path?.substringBefore('?'))
        assertEquals("bxKey", request.getHeader("X-BX-APIKEY"))
        assertTrue(request.path!!.contains("symbol=BTC-USDT"))
        assertTrue(request.path!!.contains("limit=1000"))
    }

    @Test
    fun `la suma arranca del ultimo cierre del lado opuesto`() = runBlocking {
        // posicion SHORT: el cierre del largo anterior es la frontera. Lo de
        // antes es de la posicion vieja (financiacion y su comision de cierre),
        // lo de despues es de esta (comision de apertura y su financiacion).
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"data\":[{\"symbol\":\"BTC-USDT\",\"positionAmt\":-0.5," +
                    "\"avgPrice\":60000,\"markPrice\":60100,\"unrealizedProfit\":10," +
                    "\"positionSide\":\"SHORT\",\"positionId\":\"7\",\"marginMode\":\"ISOLATED\"," +
                    "\"updateTime\":1763000000000}]}"
            )
        )
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"data\":[" +
                    "{\"symbol\":\"BTC-USDT\",\"incomeType\":\"FUNDING_FEE\",\"income\":\"0.2\"," +
                    "\"asset\":\"USDT\",\"time\":1762900000000}," +
                    "{\"symbol\":\"BTC-USDT\",\"incomeType\":\"TRADING_FEE\",\"income\":\"-0.99\"," +
                    "\"asset\":\"USDT\",\"info\":\"Position closing fee\",\"time\":1762950000000}," +
                    "{\"symbol\":\"BTC-USDT\",\"incomeType\":\"REALIZED_PNL\",\"income\":\"0.05\"," +
                    "\"asset\":\"USDT\",\"info\":\"Close Long\",\"time\":1762950000000}," +
                    "{\"symbol\":\"BTC-USDT\",\"incomeType\":\"TRADING_FEE\",\"income\":\"-0.12\"," +
                    "\"asset\":\"USDT\",\"info\":\"Position opening fee\",\"time\":1763000000000}," +
                    "{\"symbol\":\"BTC-USDT\",\"incomeType\":\"FUNDING_FEE\",\"income\":\"0.5\"," +
                    "\"asset\":\"USDT\",\"time\":1763000000000}]}"
            )
        )

        val position = client.positions().first()

        // solo lo posterior al cierre del largo, y la fila del borde (la comision
        // de cierre de la posicion vieja) queda fuera
        assertEquals(0.12, position.fee, 1e-9)
        assertEquals(-0.5, position.funding, 1e-9)
    }

    @Test
    fun `la suma arranca del ultimo cierre aunque sea del mismo lado`() = runBlocking {
        // venia de flip-ear: la posicion anterior era OTRO SHORT. Su cierre es la
        // frontera; mirar solo el lado opuesto (el ultimo largo, mas viejo) colaba
        // sus fees y su financiamiento en la suma.
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"data\":[{\"symbol\":\"BTC-USDT\",\"positionAmt\":-0.5," +
                    "\"avgPrice\":60000,\"markPrice\":60100,\"unrealizedProfit\":10," +
                    "\"positionSide\":\"SHORT\",\"positionId\":\"7\",\"marginMode\":\"ISOLATED\"," +
                    "\"updateTime\":1763000000000}]}"
            )
        )
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"data\":[" +
                    // de la posicion anterior del MISMO lado: nada de esto es de esta
                    "{\"symbol\":\"BTC-USDT\",\"incomeType\":\"FUNDING_FEE\",\"income\":\"-0.0067\"," +
                    "\"asset\":\"USDT\",\"time\":1762900000000}," +
                    "{\"symbol\":\"BTC-USDT\",\"incomeType\":\"TRADING_FEE\",\"income\":\"-0.0947\"," +
                    "\"asset\":\"USDT\",\"info\":\"Position closing fee\",\"time\":1762950000000}," +
                    "{\"symbol\":\"BTC-USDT\",\"incomeType\":\"REALIZED_PNL\",\"income\":\"-0.05\"," +
                    "\"asset\":\"USDT\",\"info\":\"Close Short\",\"time\":1762950000000}," +
                    // de esta posicion
                    "{\"symbol\":\"BTC-USDT\",\"incomeType\":\"TRADING_FEE\",\"income\":\"-0.0118\"," +
                    "\"asset\":\"USDT\",\"info\":\"Position opening fee\",\"time\":1763000000000}]}"
            )
        )

        val position = client.positions().first()

        // solo su comision de apertura, como la app de BingX
        assertEquals(0.0118, position.fee, 1e-9)
        assertEquals(0.0, position.funding, 0.0)
    }

    @Test
    fun `colocar tp y sl cancela las dos condicionales vivas`() = runBlocking {
        // TP y SL son ordenes SEPARADAS del mismo par y lado: si solo se cancela
        // una, la otra sobrevive y BingX rechaza la nueva (el SL no se coloca).
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"data\":[" +
                    // vive la TP
                    "{\"symbol\":\"BTC-USDT\",\"type\":\"TAKE_PROFIT_MARKET\",\"stopPrice\":61000," +
                    "\"positionSide\":\"SHORT\",\"orderId\":\"tp-1\"}," +
                    // y vive el SL: el grupo tenia DOS ids, no uno
                    "{\"symbol\":\"BTC-USDT\",\"type\":\"STOP_MARKET\",\"stopPrice\":59000," +
                    "\"positionSide\":\"SHORT\",\"orderId\":\"sl-1\"}]}"
            )
        )
        server.enqueue(MockResponse().setBody("{\"code\":0,\"msg\":\"\"}"))
        server.enqueue(MockResponse().setBody("{\"code\":0,\"msg\":\"\"}"))
        // el contrato del par (escala del precio) se pide al colocar
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"data\":[{\"symbol\":\"BTC-USDT\",\"status\":\"1\"," +
                    "\"apiStateOpen\":true,\"pricePrecision\":2,\"tradeMinQuantity\":0.001}]}"
            )
        )
        server.enqueue(MockResponse().setBody("{\"code\":0,\"msg\":\"\"}"))
        server.enqueue(MockResponse().setBody("{\"code\":0,\"msg\":\"\"}"))

        client.placeTpsl(
            TradeTpslIntent(
                exchange = TradeBrokers.BINGX,
                symbol = "BTCUSDT",
                positionId = "7",
                side = "SHORT",
                qty = 0.5,
                tp = 61500.0,
                sl = 58500.0
            )
        )

        // orden de llamadas: GET condicionales -> DELETE x2 -> GET contratos -> POST x2
        server.takeRequest()
        val borradas = (1..2).map { server.takeRequest().path.orEmpty() }
        assertTrue(borradas.all { it.startsWith("/openApi/swap/v2/trade/order") })
        assertTrue(borradas.any { it.contains("orderId=tp-1") })
        assertTrue(borradas.any { it.contains("orderId=sl-1") })
        server.takeRequest()
        // y ya sin viejas se colocan las nuevas
        val puestas = (1..2).map { server.takeRequest() }
        assertTrue(puestas.all { it.method == "POST" })
        assertTrue(puestas.any { it.path.orEmpty().contains("stopPrice=61500") })
        assertTrue(puestas.any { it.path.orEmpty().contains("stopPrice=58500") })
    }

    @Test
    fun `borrar el tp deja el sl vivo y ninguna condicional repetida`() = runBlocking {
        // el delete pasa por el mismo placeTpsl: cancela las dos viejas y deja
        // solo la que queda, con un toque
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"data\":[" +
                    "{\"symbol\":\"BTC-USDT\",\"type\":\"TAKE_PROFIT_MARKET\",\"stopPrice\":61000," +
                    "\"positionSide\":\"SHORT\",\"orderId\":\"tp-1\"}," +
                    "{\"symbol\":\"BTC-USDT\",\"type\":\"STOP_MARKET\",\"stopPrice\":59000," +
                    "\"positionSide\":\"SHORT\",\"orderId\":\"sl-1\"}]}"
            )
        )
        server.enqueue(MockResponse().setBody("{\"code\":0,\"msg\":\"\"}"))
        server.enqueue(MockResponse().setBody("{\"code\":0,\"msg\":\"\"}"))
        // el contrato del par (escala del precio) se pide al colocar
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"data\":[{\"symbol\":\"BTC-USDT\",\"status\":\"1\"," +
                    "\"apiStateOpen\":true,\"pricePrecision\":2,\"tradeMinQuantity\":0.001}]}"
            )
        )
        server.enqueue(MockResponse().setBody("{\"code\":0,\"msg\":\"\"}"))

        client.placeTpsl(
            TradeTpslIntent(
                exchange = TradeBrokers.BINGX,
                symbol = "BTCUSDT",
                positionId = "7",
                side = "SHORT",
                qty = 0.5,
                tp = null,
                sl = 59000.0
            )
        )

        // orden de llamadas: GET condicionales -> DELETE x2 -> GET contratos -> POST
        server.takeRequest()
        val borradas = (1..2).map { server.takeRequest().path.orEmpty() }
        assertTrue(borradas.any { it.contains("orderId=tp-1") })
        assertTrue(borradas.any { it.contains("orderId=sl-1") })
        server.takeRequest()
        // solo se vuelve a colocar el SL
        val puestas = (1..1).map { server.takeRequest() }
        assertTrue(puestas.single().path.orEmpty().contains("stopPrice=59000"))
    }

    @Test
    fun `si el income falla la posicion se lee igual`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                "{\"code\":0,\"data\":[{\"symbol\":\"BTC-USDT\",\"positionAmt\":0.5," +
                    "\"avgPrice\":60000,\"markPrice\":60100,\"unrealizedProfit\":10," +
                    "\"positionSide\":\"LONG\",\"positionId\":\"7\",\"marginMode\":\"ISOLATED\"," +
                    "\"updateTime\":1763000000000}]}"
            )
        )
        server.enqueue(
            MockResponse().setBody("{\"code\":\"100419\",\"msg\":\"ip not authorized\"}")
        )

        val positions = client.positions()

        assertEquals(1, positions.size)
        assertEquals(0.0, positions.first().fee, 0.0)
        assertEquals(0.0, positions.first().funding, 0.0)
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
