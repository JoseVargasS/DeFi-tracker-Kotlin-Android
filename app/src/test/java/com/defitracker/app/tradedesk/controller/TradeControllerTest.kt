package com.defitracker.app.tradedesk.controller

import com.defitracker.app.tradedesk.data.broker.TradeBrokerError
import com.defitracker.app.tradedesk.data.broker.TradeTransportException
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.model.CardForm
import com.defitracker.app.tradedesk.domain.model.HistoryOrder
import com.defitracker.app.tradedesk.domain.model.MarketContract
import com.defitracker.app.tradedesk.domain.model.TradeBalance
import com.defitracker.app.tradedesk.domain.model.TradeCloseIntent
import com.defitracker.app.tradedesk.domain.model.TradeFunding
import com.defitracker.app.tradedesk.domain.model.TradeMarginIntent
import com.defitracker.app.tradedesk.domain.model.TradeModifyIntent
import com.defitracker.app.tradedesk.domain.model.TradeOpenIntent
import com.defitracker.app.tradedesk.domain.model.TradeOpenOrder
import com.defitracker.app.tradedesk.domain.model.TradeOrderResult
import com.defitracker.app.tradedesk.domain.model.TradePosition
import com.defitracker.app.tradedesk.domain.model.TradeStop
import com.defitracker.app.tradedesk.domain.model.TradeTicker
import com.defitracker.app.tradedesk.domain.model.TradeTpslIntent
import com.defitracker.app.tradedesk.session.TradeBrokerGateway
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// El controller decide que se envia: DRY-RUN no manda nada, un fallo de
// transporte deja el resultado desconocido y nunca se reenvia solo.
// (V) docs/TRADE_DESK.md §9
class TradeControllerTest {

    private class FakeGateway : TradeBrokerGateway {
        var openCalls = 0
        var closeCalls = 0
        var fallo: Exception? = null

        // lo que devuelve el broker cuando se lee la cuenta
        var abiertas: List<TradePosition> = emptyList()
        var falloLectura: Exception? = null
        var precioTicker = 50_000.0
        val preciosPedidos = mutableListOf<String>()
        var precioDelPreview: Double? = null
        // los brokers con claves: "cerrar todo" recorre solo estos
        var conectados: Set<String> = setOf(TradeBrokers.MEXC)

        override fun connected(exchange: String): Boolean = exchange in conectados
        override fun reloadKeys() {}
        override suspend fun ticker(exchange: String, symbol: String) =
            TradeTicker(symbol, precioTicker, 0.0)

        override suspend fun positions(exchange: String): List<TradePosition> {
            falloLectura?.let { throw it }
            return abiertas
        }

        override suspend fun openOrders(exchange: String): List<TradeOpenOrder> = emptyList()
        override suspend fun history(exchange: String, page: Int, size: Int): List<HistoryOrder> = emptyList()
        override suspend fun assets(exchange: String): List<TradeBalance> = emptyList()
        override suspend fun funding(exchange: String, symbol: String) = TradeFunding(0.0, 0.0, 8)
        override suspend fun contracts(exchange: String): Map<String, MarketContract> = emptyMap()

        override suspend fun price(exchange: String, symbol: String): Double {
            preciosPedidos += symbol
            return precioTicker
        }

        override suspend fun previewSize(
            exchange: String,
            symbol: String,
            notional: Double,
            price: Double
        ): Double {
            precioDelPreview = price
            return 0.001
        }

        override suspend fun openOrder(intent: TradeOpenIntent): TradeOrderResult {
            openCalls++
            fallo?.let { throw it }
            return TradeOrderResult("1", 0.001, 100.0)
        }

        override suspend fun closeOrder(intent: TradeCloseIntent): TradeOrderResult {
            closeCalls++
            fallo?.let { throw it }
            return TradeOrderResult("2", 0.001, 100.0)
        }

        override suspend fun closeAll(exchange: String): List<String> = emptyList()

        // M3: la gestion no la usan estos casos
        override suspend fun stops(exchange: String): List<TradeStop> = emptyList()
        override suspend fun placeTpsl(intent: TradeTpslIntent) {}
        override suspend fun cancelStop(exchange: String, stopId: String, symbol: String) {}
        override suspend fun cancelOrders(exchange: String, orders: List<Pair<String, String>>) {}
        override suspend fun cancelAllOrders(exchange: String) {}
        override suspend fun changeMargin(intent: TradeMarginIntent) {}
        override suspend fun marginMode(exchange: String, symbol: String): String? = null
        override suspend fun setMarginMode(exchange: String, symbol: String, mode: String) {}
        override suspend fun reverse(position: TradePosition) {}
        override suspend fun modifyNative(intent: TradeModifyIntent) {}
        override fun nativeModify(exchange: String): Boolean = false
    }

    private val form = CardForm(
        symbol = "BTCUSDT",
        lev = 1,
        size = 100.0,
        notional = 100.0,
        tp = null,
        sl = null,
        openType = 1,
        marginMode = "Aislado",
        sizeMode = "Margen",
        price = null
    )

    private fun controller(
        gateway: TradeBrokerGateway,
        estados: MutableList<String>,
        errores: MutableList<String>,
        antes: List<TradePosition> = emptyList()
    ): TradeController {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        return TradeController(
            gateway = gateway,
            scope = { scope },
            refresh = { },
            snapshots = { antes },
            status = { estados += it },
            error = { errores += it },
            // la espera al broker es de la red: aqui se comprueba al instante
            cierreEsperaMs = 0
        )
    }

    @Test
    fun `con dry-run no se envia nada`() {
        val gateway = FakeGateway()
        val estados = mutableListOf<String>()
        val errores = mutableListOf<String>()

        controller(gateway, estados, errores).open(
            exchange = TradeBrokers.MEXC,
            symbol = "BTCUSDT",
            form = form,
            side = "LONG",
            dry = true,
            refPrice = 50000.0
        )

        assertEquals(0, gateway.openCalls)
        assertTrue(estados.first().startsWith("DRY-RUN LONG"))
        assertTrue(estados.first().contains("(no enviado)"))
        assertTrue(errores.isEmpty())
    }

    @Test
    fun `un fallo de transporte deja el resultado desconocido`() {
        val gateway = FakeGateway()
        gateway.fallo = TradeTransportException("timeout")
        val estados = mutableListOf<String>()
        val errores = mutableListOf<String>()

        controller(gateway, estados, errores).open(
            exchange = TradeBrokers.MEXC,
            symbol = "BTCUSDT",
            form = form,
            side = "LONG",
            dry = false,
            refPrice = 50000.0
        )

        assertEquals(1, gateway.openCalls)
        assertEquals(TradeController.DESCONOCIDO_ABRIR, errores.first())
    }

    @Test
    fun `un error de negocio se avisa con el texto del broker`() {
        val gateway = FakeGateway()
        gateway.fallo = TradeBrokerError("Parametro invalido.", code = 600)
        val estados = mutableListOf<String>()
        val errores = mutableListOf<String>()

        controller(gateway, estados, errores).open(
            exchange = TradeBrokers.MEXC,
            symbol = "BTCUSDT",
            form = form,
            side = "LONG",
            dry = false,
            refPrice = 50000.0
        )

        assertEquals(1, gateway.openCalls)
        assertEquals("Orden rechazada: Parametro invalido.", errores.first())
    }

    // El precio de la pantalla caduca a los 5 s: sin el, la prueba en DRY-RUN
    // decia "sin precio" en vez de calcular como el escritorio.
    @Test
    fun `con el precio de la tarjeta caducado se pide uno fresco`() {
        val gateway = FakeGateway()
        val estados = mutableListOf<String>()
        val errores = mutableListOf<String>()

        controller(gateway, estados, errores).open(
            exchange = TradeBrokers.MEXC,
            symbol = "BTCUSDT",
            form = form,
            side = "LONG",
            dry = true,
            refPrice = 0.0
        )

        assertEquals(listOf("BTCUSDT"), gateway.preciosPedidos)
        assertEquals(50_000.0, gateway.precioDelPreview!!, 1e-9)
        assertTrue(estados.first().startsWith("DRY-RUN LONG"))
        assertTrue(errores.isEmpty())
    }

    // "Respondio OK" no es "cerro": se relee el broker y se avisa si queda algo.
    @Test
    fun `cerrar todo avisa si el broker sigue con la posicion abierta`() {
        val gateway = FakeGateway()
        val abierta = posicion("BTC_USDT")
        gateway.abiertas = listOf(abierta)
        val estados = mutableListOf<String>()
        val errores = mutableListOf<String>()

        controller(gateway, estados, errores, antes = listOf(abierta)).closeAll(dry = false)

        assertEquals(listOf("mexc: sigue abierto BTC_USDT"), errores)
        assertTrue(estados.isEmpty())
    }

    @Test
    fun `cerrar todo cierra cuando el broker ya no lista nada`() {
        val gateway = FakeGateway()
        val abierta = posicion("BTC_USDT")
        val estados = mutableListOf<String>()
        val errores = mutableListOf<String>()

        controller(gateway, estados, errores, antes = listOf(abierta)).closeAll(dry = false)

        assertEquals(listOf("Todas las posiciones cerradas"), estados)
        assertTrue(errores.isEmpty())
    }

    @Test
    fun `si no se puede comprobar el cierre se avisa`() {
        val gateway = FakeGateway()
        gateway.falloLectura = TradeTransportException("timeout")
        val estados = mutableListOf<String>()
        val errores = mutableListOf<String>()

        controller(gateway, estados, errores, antes = listOf(posicion("BTC_USDT")))
            .closeAll(dry = false)

        assertEquals(listOf("mexc: no se pudo comprobar el cierre"), errores)
        assertTrue(estados.isEmpty())
    }

    private fun posicion(symbol: String) = TradePosition(
        exchange = TradeBrokers.MEXC,
        symbol = symbol,
        side = "LONG",
        qty = 5.0,
        entryPrice = 50_000.0,
        markPrice = 50_100.0,
        pnl = 1.0,
        leverage = 1,
        liqPrice = 0.0,
        marginMode = "Aislado",
        tp = 0.0,
        sl = 0.0,
        positionId = "77",
        fee = 0.1,
        funding = 0.0,
        openedAt = 1_763_000_000_000L
    )

    private fun posicion(exchange: String, positionId: String) = TradePosition(
        exchange = exchange,
        symbol = if (exchange == TradeBrokers.BITUNIX) "BTCUSDT" else "BTC-USDT",
        side = "LONG",
        qty = 5.0,
        entryPrice = 50_000.0,
        markPrice = 50_100.0,
        pnl = 1.0,
        leverage = 1,
        liqPrice = 0.0,
        marginMode = "Aislado",
        tp = 0.0,
        sl = 0.0,
        positionId = positionId,
        fee = 0.1,
        funding = 0.0,
        openedAt = 1_763_000_000_000L
    )

    // Cerrar dos brokers tiene que salir en paralelo: en fila se pagaba el tiempo de
    // red de los dos exchanges uno detras del otro. El gateway no contesta el cierre
    // de Bitunix hasta que el de BingX tambien este en vuelo, asi que una fila se cuelga.
    @Test
    fun `cerrar las marcadas manda los brokers en paralelo`() = runBlocking {
        val llegaron = CountDownLatch(2)
        val base = FakeGateway()
        val gateway = object : TradeBrokerGateway by base {
            override suspend fun closeOrder(intent: TradeCloseIntent): TradeOrderResult {
                llegaron.countDown()
                if (!llegaron.await(3, TimeUnit.SECONDS)) {
                    throw TradeTransportException("el otro broker nunca salio: se mando en fila")
                }
                return TradeOrderResult("2", 5.0, 100.0)
            }
        }
        val estados = mutableListOf<String>()
        val errores = mutableListOf<String>()
        val scope = CoroutineScope(Dispatchers.Default)
        val controller = TradeController(
            gateway = gateway,
            scope = { scope },
            refresh = { },
            snapshots = { emptyList() },
            status = { estados += it },
            error = { errores += it },
            cierreEsperaMs = 0
        )

        controller.closeSelected(
            listOf(
                posicion(TradeBrokers.BITUNIX, "1"),
                posicion(TradeBrokers.BINGX, "2")
            ),
            dry = false
        )
        // el job corre en el scope: se espera el aviso final, con tope para no colgar
        withTimeoutOrNull(5_000) {
            while (estados.isEmpty()) delay(10)
        }

        assertEquals(listOf("Cerradas 2"), estados)
        assertTrue(errores.isEmpty())
    }
}
