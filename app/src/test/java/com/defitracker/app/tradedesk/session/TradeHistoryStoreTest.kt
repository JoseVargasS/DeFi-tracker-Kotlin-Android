package com.defitracker.app.tradedesk.session

import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.archive.TradeArchive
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
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

// Historial: paginas, cache por orden y fusion con el archivo local.
// (V) session.py: cargar_historial
class TradeHistoryStoreTest {

    @get:Rule
    val folder = TemporaryFolder()

    private class FakeGateway : TradeBrokerGateway {
        var conectados: Set<String> = setOf(TradeBrokers.MEXC)
        var filas: MutableMap<String, List<HistoryOrder>> = mutableMapOf()
        var fallo: Exception? = null
        val pedidos: MutableList<Pair<String, Int>> = mutableListOf()

        override fun connected(exchange: String): Boolean = exchange in conectados
        override fun reloadKeys() {}
        override suspend fun ticker(exchange: String, symbol: String) = TradeTicker(symbol, 1.0, 0.0)
        override suspend fun positions(exchange: String): List<TradePosition> = emptyList()
        override suspend fun openOrders(exchange: String): List<TradeOpenOrder> = emptyList()

        override suspend fun history(exchange: String, page: Int, size: Int): List<HistoryOrder> {
            pedidos += exchange to page
            fallo?.let { throw it }
            return filas[exchange].orEmpty()
        }

        override suspend fun assets(exchange: String): List<TradeBalance> = emptyList()
        override suspend fun funding(exchange: String, symbol: String) = TradeFunding(0.0, 0.0, 8)
        override suspend fun contracts(exchange: String): Map<String, MarketContract> = emptyMap()

        // escrituras: el historial no las usa
        override suspend fun price(exchange: String, symbol: String): Double = 1.0

        override suspend fun previewSize(
            exchange: String,
            symbol: String,
            notional: Double,
            price: Double
        ): Double = 0.0

        override suspend fun openOrder(intent: TradeOpenIntent) =
            TradeOrderResult("1", 0.0, 0.0)

        override suspend fun closeOrder(intent: TradeCloseIntent) =
            TradeOrderResult("2", 0.0, 0.0)

        override suspend fun closeAll(exchange: String): List<String> = emptyList()

        // M3: la gestion no la usa el historial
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

    private fun orden(
        id: String,
        positionId: String? = null,
        side: Int = 1,
        qty: Double = 1.0,
        price: Double = 100.0,
        pnl: Double = 0.0,
        fee: Double = 0.1,
        ms: Long = 1_000L
    ) = HistoryOrder(
        exchange = TradeBrokers.MEXC,
        symbol = "BTCUSDT",
        side = side,
        qty = qty,
        price = price,
        pnl = pnl,
        fee = fee,
        timeMs = ms,
        positionId = positionId,
        orderId = id
    )

    private fun store(gateway: FakeGateway): TradeHistoryStore =
        TradeHistoryStore(gateway, TradeArchive(File(folder.root, "operaciones.json")))

    @Test
    fun `la primera carga pide la pagina 1 y agrupa en operaciones`() = runBlocking {
        val gateway = FakeGateway()
        gateway.filas[TradeBrokers.MEXC] = listOf(
            orden("o1", positionId = "7", side = 1, ms = 1_000L),
            orden("o2", positionId = "7", side = 4, price = 110.0, pnl = 10.0, ms = 2_000L)
        )

        val result = store(gateway).load(false)!!

        assertEquals(listOf(TradeBrokers.MEXC to 1), gateway.pedidos)
        assertEquals(1, result.rows.size)
        assertEquals("pos|mexc|7", result.rows.first().key)
        assertEquals(10.0, result.rows.first().pnl, 1e-9)
        assertEquals("Cerrada", result.rows.first().state)
        assertTrue(result.errors.isEmpty())
    }

    @Test
    fun `un refresco no duplica filas`() = runBlocking {
        val gateway = FakeGateway()
        gateway.filas[TradeBrokers.MEXC] = listOf(
            orden("o1", positionId = "7", side = 1, ms = 1_000L),
            orden("o2", positionId = "7", side = 4, price = 110.0, pnl = 10.0, ms = 2_000L)
        )
        val store = store(gateway)

        assertEquals(1, store.load(false)!!.rows.size)
        assertEquals(1, store.load(false)!!.rows.size)
        assertEquals(listOf(1, 1), gateway.pedidos.map { it.second })
    }

    @Test
    fun `ver mas pide la pagina siguiente`() = runBlocking {
        val gateway = FakeGateway()
        gateway.filas[TradeBrokers.MEXC] = List(50) { orden("o$it", positionId = "p$it") }
        val store = store(gateway)

        assertTrue(store.load(false)!!.more)
        store.load(true)
        assertEquals(listOf(1, 2), gateway.pedidos.map { it.second })
    }

    @Test
    fun `una pagina corta avisa que no hay mas`() = runBlocking {
        val gateway = FakeGateway()
        gateway.filas[TradeBrokers.MEXC] = listOf(orden("o1", positionId = "7"))
        val store = store(gateway)

        val result = store.load(false)!!

        assertFalse(result.more)
        assertFalse(store.more)
    }

    @Test
    fun `un broker que falla no tapa al otro`() = runBlocking {
        val gateway = FakeGateway()
        gateway.conectados = setOf(TradeBrokers.MEXC, TradeBrokers.BITUNIX)
        gateway.filas[TradeBrokers.MEXC] = listOf(orden("o1", positionId = "7"))
        gateway.fallo = IllegalStateException("sin red")

        val result = store(gateway).load(false)!!

        // el broker que falla no trae filas, pero el otro si
        assertTrue(result.errors.isNotEmpty())
        assertTrue(result.errors.first().contains("historial"))
    }

    @Test
    fun `el archivo local guarda lo que el broker ya no devuelve`() = runBlocking {
        val gateway = FakeGateway()
        gateway.filas[TradeBrokers.MEXC] = listOf(
            orden("o1", positionId = "7", side = 1, ms = 1_000L),
            orden("o2", positionId = "7", side = 4, price = 110.0, pnl = 10.0, ms = 2_000L)
        )
        val archivo = File(folder.root, "operaciones.json")
        val store = TradeHistoryStore(gateway, TradeArchive(archivo))
        store.load(false)

        // el broker ya no devuelve nada: lo archivado sigue en pantalla
        gateway.filas[TradeBrokers.MEXC] = emptyList()
        val result = store.load(false)!!

        assertEquals(1, result.rows.size)
        assertTrue(archivo.exists())
    }
}
