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

// Controladores de gestion (TP/SL, margen, lote): lo que sale por el gateway y
// los mensajes que ve el usuario. (V) controller_tpsl.py y controller_lote.py
class TradeDeskControllersTest {

    private class FakeGateway : TradeBrokerGateway {
        val tpsl = mutableListOf<TradeTpslIntent>()
        val cancelados = mutableListOf<String>()
        val margenes = mutableListOf<TradeMarginIntent>()
        val abiertas = mutableListOf<TradeOpenIntent>()
        var stops: List<TradeStop> = emptyList()
        var fallo: Exception? = null

        // modo de margen por broker: por defecto ya esta aislado
        val modos = mutableMapOf<String, String>()
        val cambiosModo = mutableListOf<Triple<String, String, String>>()
        var falloLecturaModo: Exception? = null
        var falloCambioModo: Exception? = null
        var modoIlegible = false
        // orden real de las llamadas: el modo tiene que cambiar antes de abrir
        val eventos = mutableListOf<String>()

        override fun connected(exchange: String): Boolean = true
        override fun reloadKeys() {}
        override suspend fun ticker(exchange: String, symbol: String) = TradeTicker(symbol, 100.0, 0.0)
        override suspend fun positions(exchange: String): List<TradePosition> = emptyList()
        override suspend fun openOrders(exchange: String): List<TradeOpenOrder> = emptyList()
        override suspend fun history(exchange: String, page: Int, size: Int): List<HistoryOrder> = emptyList()
        override suspend fun assets(exchange: String): List<TradeBalance> = emptyList()
        override suspend fun funding(exchange: String, symbol: String) = TradeFunding(0.0, 0.0, 8)
        override suspend fun contracts(exchange: String): Map<String, MarketContract> = emptyMap()
        override suspend fun price(exchange: String, symbol: String): Double = 100.0
        override suspend fun previewSize(
            exchange: String, symbol: String, notional: Double, price: Double
        ): Double = 1.0

        override suspend fun openOrder(intent: TradeOpenIntent): TradeOrderResult {
            fallo?.let { throw it }
            eventos += "abrir"
            abiertas += intent
            return TradeOrderResult("1", 1.0, 100.0)
        }

        override suspend fun closeOrder(intent: TradeCloseIntent) = TradeOrderResult("2", 1.0, 100.0)
        override suspend fun closeAll(exchange: String): List<String> = emptyList()

        override suspend fun stops(exchange: String): List<TradeStop> = stops
        override suspend fun placeTpsl(intent: TradeTpslIntent) {
            fallo?.let { throw it }
            tpsl += intent
        }

        override suspend fun cancelStop(exchange: String, stopId: String, symbol: String) {
            cancelados += stopId
        }

        override suspend fun cancelOrders(exchange: String, orders: List<Pair<String, String>>) {}
        override suspend fun cancelAllOrders(exchange: String) {}
        override suspend fun changeMargin(intent: TradeMarginIntent) {
            fallo?.let { throw it }
            margenes += intent
        }

        override suspend fun marginMode(exchange: String, symbol: String): String? {
            falloLecturaModo?.let { throw it }
            // el broker no contesto el modo: el lote no debe abrir Asi
            if (modoIlegible) return null
            return modos[exchange] ?: "Aislado"
        }

        override suspend fun setMarginMode(exchange: String, symbol: String, mode: String) {
            falloCambioModo?.let { throw it }
            eventos += "modo"
            cambiosModo += Triple(exchange, symbol, mode)
            modos[exchange] = mode
        }

        override suspend fun reverse(position: TradePosition) {}
        override suspend fun modifyNative(intent: TradeModifyIntent) {}
        override fun nativeModify(exchange: String): Boolean = exchange == TradeBrokers.BITUNIX
    }

    private fun posicion(tp: Double = 0.0, sl: Double = 0.0) = TradePosition(
        exchange = TradeBrokers.MEXC,
        symbol = "BTC_USDT",
        side = "LONG",
        qty = 5.0,
        entryPrice = 100.0,
        markPrice = 100.0,
        pnl = 0.0,
        leverage = 10,
        liqPrice = 0.0,
        marginMode = "Aislado",
        tp = tp,
        sl = sl,
        positionId = "77",
        fee = 0.0,
        funding = 0.0,
        openedAt = 0L,
        contractSize = 1.0,
        priceScale = 2,
        margin = 50.0
    )

    private fun form(marginMode: String = "Aislado") = CardForm(
        symbol = "BTCUSDT",
        lev = 10,
        size = 5.0,
        notional = 50.0,
        tp = null,
        sl = null,
        openType = if (marginMode == "Aislado") 1 else 2,
        marginMode = marginMode,
        sizeMode = "Margen",
        price = null
    )

    private fun tpsl(
        gateway: FakeGateway,
        estados: MutableList<String>,
        errores: MutableList<String>
    ) = TradeTpslController(
        gateway = gateway,
        scope = { CoroutineScope(Dispatchers.Unconfined) },
        refresh = { },
        refPrice = { _, _ -> 100.0 },
        status = { estados += it },
        error = { errores += it }
    )

    // ------------------------------------------------------------------- TP/SL
    @Test
    fun `el tpsl cancela los stops viejos y coloca los nuevos`() {
        val gateway = FakeGateway()
        gateway.stops = listOf(
            TradeStop(TradeBrokers.MEXC, "901", "77", "BTC_USDT", 110.0, 90.0)
        )
        val estados = mutableListOf<String>()
        val errores = mutableListOf<String>()

        tpsl(gateway, estados, errores).apply(posicion(), 120.0, 95.0)

        assertEquals(listOf("901"), gateway.cancelados)
        assertEquals(1, gateway.tpsl.size)
        assertEquals(120.0, gateway.tpsl.first().tp!!, 1e-9)
        assertEquals(95.0, gateway.tpsl.first().sl!!, 1e-9)
        // primero el aviso de que viaja (el boton queda apagado), despues el resultado
        assertEquals(
            listOf("Actualizando TP/SL · BTC_USDT…", "TP/SL actualizado · BTC_USDT"),
            estados
        )
        assertTrue(errores.isEmpty())
    }

    // bug 9: un SL del lado de la ganancia se guarda como TP, con aviso
    @Test
    fun `un sl en ganancia se guarda como tp y se avisa`() {
        val gateway = FakeGateway()
        val estados = mutableListOf<String>()
        val errores = mutableListOf<String>()

        tpsl(gateway, estados, errores).apply(posicion(), null, 105.0)

        assertEquals(105.0, gateway.tpsl.first().tp!!, 1e-9)
        assertEquals(null, gateway.tpsl.first().sl)
        assertTrue(estados.any { it.contains("se guardo como TP") })
        assertTrue(errores.isEmpty())
    }

    @Test
    fun `un tp del lado equivocado se explica y no se envia`() {
        val gateway = FakeGateway()
        val estados = mutableListOf<String>()
        val errores = mutableListOf<String>()

        tpsl(gateway, estados, errores).apply(posicion(), 95.0, null)

        assertTrue(gateway.tpsl.isEmpty())
        assertTrue(errores.first().startsWith("TP/SL BTC_USDT: El take profit (95.00)"))
    }

    @Test
    fun `un fallo de transporte en el tpsl deja el resultado desconocido`() {
        val gateway = FakeGateway()
        gateway.fallo = TradeTransportException("timeout")
        val estados = mutableListOf<String>()
        val errores = mutableListOf<String>()

        tpsl(gateway, estados, errores).apply(posicion(), 120.0, 95.0)

        assertEquals(TradeTpslController.DESCONOCIDO_TPSL, errores.first())
    }

    // ------------------------------------------------------------------ margen
    @Test
    fun `el margen se manda con el signo que toca`() {
        val gateway = FakeGateway()
        val estados = mutableListOf<String>()
        val errores = mutableListOf<String>()

        tpsl(gateway, estados, errores).margin(posicion(), 25.0, add = false)

        assertEquals(1, gateway.margenes.size)
        assertEquals(25.0, gateway.margenes.first().amount, 1e-9)
        assertEquals(false, gateway.margenes.first().add)
        assertEquals(
            listOf("Cambiando margen · BTC_USDT…", "Margen quitado · BTC_USDT"),
            estados
        )
    }

    // -------------------------------------------------------------------- lote
    @Test
    fun `el lote en dry-run no envia nada y lo dice`() {
        val gateway = FakeGateway()
        val estados = mutableListOf<String>()
        val errores = mutableListOf<String>()
        val lote = TradeBatchController(
            gateway = gateway,
            scope = { CoroutineScope(Dispatchers.Unconfined) },
            refresh = { },
            status = { estados += it },
            error = { errores += it }
        )

        lote.send(
            listOf(
                TradeBatchController.Item(0, TradeBrokers.MEXC, "BTC_USDT", "LONG", form()),
                TradeBatchController.Item(1, TradeBrokers.BITUNIX, "ETHUSDT", "SHORT", form())
            ),
            dry = true
        )

        assertTrue(gateway.abiertas.isEmpty())
        assertTrue(gateway.cambiosModo.isEmpty())
        assertTrue(estados.first().startsWith("DRY-RUN: no se envio nada"))
        assertEquals(2, estados.first().lines().count { it.contains("simulada") })
        assertTrue(errores.isEmpty())
    }

    @Test
    fun `el lote real envia una por tarjeta y arma el resumen`() {
        val gateway = FakeGateway()
        val estados = mutableListOf<String>()
        val errores = mutableListOf<String>()
        val lote = TradeBatchController(
            gateway = gateway,
            scope = { CoroutineScope(Dispatchers.Unconfined) },
            refresh = { },
            status = { estados += it },
            error = { errores += it }
        )

        lote.send(
            listOf(
                TradeBatchController.Item(0, TradeBrokers.MEXC, "BTC_USDT", "LONG", form()),
                TradeBatchController.Item(1, TradeBrokers.BITUNIX, "ETHUSDT", "SHORT", form())
            ),
            dry = false
        )

        assertEquals(2, gateway.abiertas.size)
        assertTrue(estados.first().startsWith("Lote enviado"))
        assertEquals(2, estados.first().lines().count { it.startsWith("✓") })
    }

    @Test
    fun `un transporte incierto en el lote se marca con signo de pregunta`() {
        val gateway = FakeGateway()
        gateway.fallo = TradeTransportException("timeout")
        val estados = mutableListOf<String>()
        val errores = mutableListOf<String>()
        val lote = TradeBatchController(
            gateway = gateway,
            scope = { CoroutineScope(Dispatchers.Unconfined) },
            refresh = { },
            status = { estados += it },
            error = { errores += it }
        )

        lote.send(
            listOf(TradeBatchController.Item(0, TradeBrokers.MEXC, "BTC_USDT", "LONG", form())),
            dry = false
        )

        assertTrue(errores.first().startsWith("Lote con problemas"))
        assertTrue(errores.first().contains("? BTC_USDT LONG: estado desconocido"))
    }

    // ------------------------------------------------- modo de margen en el lote
    // El lote se lanza y el test espera a que termine: el segundo `ritmo.await()`
    // (el de abrir) siempre cede, asi que con Unconfined quedaria colgado.
    private fun enviar(gateway: FakeGateway, items: List<TradeBatchController.Item>, dry: Boolean) = runBlocking {
        val lote = TradeBatchController(
            gateway = gateway,
            scope = { CoroutineScope(Dispatchers.Default) },
            refresh = { },
            status = { },
            error = { }
        )
        lote.send(items, dry)
        withTimeoutOrNull(5_000L) {
            while (gateway.eventos.size < 2 && gateway.abiertas.isEmpty()) delay(10L)
        }
    }

    private fun lote(gateway: FakeGateway, estados: MutableList<String>, errores: MutableList<String>) =
        TradeBatchController(
            gateway = gateway,
            scope = { CoroutineScope(Dispatchers.Unconfined) },
            refresh = { },
            status = { estados += it },
            error = { errores += it }
        )

    @Test
    fun `el lote no cambia el modo si ya esta vigente`() {
        val gateway = FakeGateway()
        val estados = mutableListOf<String>()
        val errores = mutableListOf<String>()

        lote(gateway, estados, errores).send(
            listOf(TradeBatchController.Item(0, TradeBrokers.BITUNIX, "ETHUSDT", "LONG", form())),
            dry = false
        )

        assertTrue(gateway.cambiosModo.isEmpty())
        assertEquals(listOf("abrir"), gateway.eventos)
        assertEquals(1, gateway.abiertas.size)
    }

    @Test
    fun `el lote cambia el modo antes de abrir cuando difiere`() {
        val gateway = FakeGateway()
        gateway.modos[TradeBrokers.BINGX] = "Cruzado"

        enviar(
            gateway,
            listOf(TradeBatchController.Item(0, TradeBrokers.BINGX, "BTC-USDT", "LONG", form())),
            dry = false
        )

        assertEquals(
            listOf(Triple(TradeBrokers.BINGX, "BTC-USDT", "Aislado")),
            gateway.cambiosModo
        )
        assertEquals(listOf("modo", "abrir"), gateway.eventos)
        assertEquals(1, gateway.abiertas.size)
    }

    @Test
    fun `si el cambio de modo falla el lote no abre y muestra el error`() {
        val gateway = FakeGateway()
        gateway.modos[TradeBrokers.BITUNIX] = "Cruzado"
        gateway.falloCambioModo = TradeBrokerError(
            "el par tiene posiciones abiertas",
            broker = TradeBrokers.BITUNIX
        )
        val estados = mutableListOf<String>()
        val errores = mutableListOf<String>()

        lote(gateway, estados, errores).send(
            listOf(TradeBatchController.Item(0, TradeBrokers.BITUNIX, "ETHUSDT", "LONG", form())),
            dry = false
        )

        assertTrue(gateway.abiertas.isEmpty())
        assertTrue(errores.first().startsWith("Lote con problemas"))
        assertTrue(errores.first().contains("el par tiene posiciones abiertas"))
    }

    @Test
    fun `si no se puede leer el modo el lote no abre`() {
        val gateway = FakeGateway()
        gateway.modoIlegible = true
        val estados = mutableListOf<String>()
        val errores = mutableListOf<String>()

        lote(gateway, estados, errores).send(
            listOf(TradeBatchController.Item(0, TradeBrokers.BITUNIX, "ETHUSDT", "LONG", form())),
            dry = false
        )

        assertTrue(gateway.abiertas.isEmpty())
        assertTrue(gateway.cambiosModo.isEmpty())
        assertTrue(errores.first().contains("no se abre para no usar el equivocado"))
    }
}
