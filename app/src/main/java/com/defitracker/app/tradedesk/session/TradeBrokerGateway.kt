package com.defitracker.app.tradedesk.session

import com.defitracker.app.tradedesk.data.broker.BingxTradeClient
import com.defitracker.app.tradedesk.data.broker.BitunixTradeClient
import com.defitracker.app.tradedesk.data.broker.MexcTradeClient
import com.defitracker.app.tradedesk.data.broker.TradeBrokerClient
import com.defitracker.app.tradedesk.data.broker.TradeBrokerError
import com.defitracker.app.tradedesk.data.keys.TradeKeyStore
import com.defitracker.app.tradedesk.data.keys.TradeKeys
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeMarginModes
import com.defitracker.app.tradedesk.domain.TradeRateGate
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
import kotlinx.coroutines.CancellationException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

// La superficie de lectura de los tres brokers, igual para todos.
// La sesion no sabe de HTTP: solo llama a esta interfaz.
interface TradeBrokerGateway {
    // true si el broker tiene claves: sin ellas no hay cuenta ni precios privados.
    fun connected(exchange: String): Boolean

    // relee las claves del keystore (el usuario las puede cambiar).
    fun reloadKeys()

    suspend fun ticker(exchange: String, symbol: String): TradeTicker
    suspend fun positions(exchange: String): List<TradePosition>
    suspend fun openOrders(exchange: String): List<TradeOpenOrder>

    // pagina 1 = lo mas reciente. MEXC pagina; los otros dos saltan.
    suspend fun history(exchange: String, page: Int, size: Int): List<HistoryOrder>

    suspend fun assets(exchange: String): List<TradeBalance>
    suspend fun funding(exchange: String, symbol: String): TradeFunding
    suspend fun contracts(exchange: String): Map<String, MarketContract>

    // ---------------------------------------------------------------- escritura
    // Cantidad que se enviaria con ese nocional (DRY-RUN y resumen).
    suspend fun previewSize(exchange: String, symbol: String, notional: Double, price: Double): Double

    // Precio fresco del broker. Se usa cuando el de la pantalla ya caduco:
    // el escritorio pide ticker antes que calcular con un precio viejo.
    suspend fun price(exchange: String, symbol: String): Double

    // Abrir y cerrar: el que decide es el broker, la sesion no sabe de HTTP.
    suspend fun openOrder(intent: TradeOpenIntent): TradeOrderResult
    suspend fun closeOrder(intent: TradeCloseIntent): TradeOrderResult

    // Cerrar todas las posiciones de un broker. Devuelve los fallos por par.
    suspend fun closeAll(exchange: String): List<String>

    // ------------------------------------------------------------- M3: gestión
    // TP/SL vigentes del broker (MEXC y Bitunix los tienen en su propio
    // endpoint; BingX los lee de las condicionales vivas).
    suspend fun stops(exchange: String): List<TradeStop>

    suspend fun placeTpsl(intent: TradeTpslIntent)
    suspend fun cancelStop(exchange: String, stopId: String, symbol: String)
    suspend fun cancelOrders(exchange: String, orders: List<Pair<String, String>>)
    suspend fun cancelAllOrders(exchange: String)
    suspend fun changeMargin(intent: TradeMarginIntent)
    // Modo de margen de la cuenta para ese par. null = el broker lo aplica en la
    // propia orden (MEXC, openType). Lanza si el broker no responde.
    suspend fun marginMode(exchange: String, symbol: String): String?
    // Cambiar el modo antes de abrir; MEXC no lo necesita (openType).
    suspend fun setMarginMode(exchange: String, symbol: String, mode: String)
    suspend fun reverse(position: TradePosition)

    // Editar una orden viva sin cancelar. Solo Bitunix lo hace; el resto
    // cancela y reenvia, y eso lo orquesta el controller.
    suspend fun modifyNative(intent: TradeModifyIntent)
    fun nativeModify(exchange: String): Boolean
}

// Gateway real: arma un cliente por broker con las claves del keystore.
// (V) session.py: `self.mx`, `self.bitunix`, `self.bingx`
@Singleton
class KeyStoreTradeBrokerGateway @Inject constructor(
    private val keyStore: TradeKeyStore
) : TradeBrokerGateway {

    private val clients = ConcurrentHashMap<String, TradeBrokerClient>()
    private var creds: Map<String, TradeKeys> = emptyMap()

    init {
        reloadKeys()
    }

    override fun reloadKeys() {
        creds = TradeBrokers.ALL.mapNotNull { broker ->
            keyStore.load(broker)?.let { broker to it }
        }.toMap()
        clients.clear()
    }

    override fun connected(exchange: String): Boolean = creds.containsKey(exchange)

    // El cliente se cachea: cada uno tiene su propio pool de conexiones.
    private fun client(exchange: String): TradeBrokerClient? {
        clients[exchange]?.let { return it }
        val keys = creds[exchange]
        val client = when (exchange) {
            TradeBrokers.MEXC -> MexcTradeClient(keys?.key.orEmpty(), keys?.secret.orEmpty())
            TradeBrokers.BITUNIX -> BitunixTradeClient(keys?.key.orEmpty(), keys?.secret.orEmpty())
            TradeBrokers.BINGX -> BingxTradeClient(keys?.key.orEmpty(), keys?.secret.orEmpty())
            else -> null
        } ?: return null
        clients[exchange] = client
        return client
    }

    override suspend fun ticker(exchange: String, symbol: String): TradeTicker =
        when (val c = client(exchange)) {
            is MexcTradeClient -> c.ticker(symbol)
            is BitunixTradeClient -> c.ticker(symbol)
            is BingxTradeClient -> c.ticker(symbol)
            else -> throw IllegalStateException("Broker desconocido: $exchange")
        }

    override suspend fun positions(exchange: String): List<TradePosition> =
        when (val c = client(exchange)) {
            is MexcTradeClient -> c.positions()
            is BitunixTradeClient -> c.positions()
            is BingxTradeClient -> c.positions()
            else -> emptyList()
        }

    override suspend fun openOrders(exchange: String): List<TradeOpenOrder> =
        when (val c = client(exchange)) {
            is MexcTradeClient -> c.openOrders()
            is BitunixTradeClient -> c.openOrders()
            is BingxTradeClient -> c.openOrders()
            else -> emptyList()
        }

    override suspend fun history(exchange: String, page: Int, size: Int): List<HistoryOrder> =
        when (val c = client(exchange)) {
            // MEXC pagina por numero de pagina
            is MexcTradeClient -> c.history(page = page, size = size)
            // Bitunix y BingX saltan: skip = (pagina - 1) * size
            is BitunixTradeClient -> c.history(limit = size, skip = (page - 1) * size)
            is BingxTradeClient -> c.history(limit = size, skip = (page - 1) * size)
            else -> emptyList()
        }

    override suspend fun assets(exchange: String): List<TradeBalance> =
        when (val c = client(exchange)) {
            is MexcTradeClient -> c.assets()
            is BitunixTradeClient -> c.assets()
            is BingxTradeClient -> c.assets()
            else -> emptyList()
        }

    override suspend fun funding(exchange: String, symbol: String): TradeFunding =
        when (val c = client(exchange)) {
            is MexcTradeClient -> c.funding(symbol)
            is BitunixTradeClient -> c.funding(symbol)
            is BingxTradeClient -> c.funding(symbol)
            else -> TradeFunding(0.0, 0.0, 8)
        }

    override suspend fun contracts(exchange: String): Map<String, MarketContract> =
        when (val c = client(exchange)) {
            is MexcTradeClient -> c.contracts()
            is BitunixTradeClient -> c.contracts()
            is BingxTradeClient -> c.contracts()
            else -> emptyMap()
        }

    // ---------------------------------------------------------------- escritura
    override suspend fun price(exchange: String, symbol: String): Double =
        ticker(exchange, symbol).price

    override suspend fun previewSize(
        exchange: String,
        symbol: String,
        notional: Double,
        price: Double
    ): Double =
        when (val c = client(exchange)) {
            is MexcTradeClient -> c.sizeFor(symbol, notional, price)
            is BitunixTradeClient -> c.sizeFor(symbol, notional, price)
            is BingxTradeClient -> c.sizeFor(symbol, notional, price)
            else -> 0.0
        }

    override suspend fun openOrder(intent: TradeOpenIntent): TradeOrderResult =
        when (val c = client(intent.exchange)) {
            is MexcTradeClient -> c.openOrder(intent)
            is BitunixTradeClient -> c.openOrder(intent)
            is BingxTradeClient -> c.openOrder(intent)
            else -> throw TradeBrokerError("Broker no disponible", broker = intent.exchange)
        }

    override suspend fun closeOrder(intent: TradeCloseIntent): TradeOrderResult =
        when (val c = client(intent.exchange)) {
            is MexcTradeClient -> c.closeOrder(intent)
            is BitunixTradeClient -> c.closeOrder(intent)
            is BingxTradeClient -> c.closeOrder(intent)
            else -> throw TradeBrokerError("Broker no disponible", broker = intent.exchange)
        }

    // MEXC tiene endpoint propio; Bitunix y BingX cierran una por una (su
    // endpoint masivo no existe o responde OK sin cerrar nada).
    override suspend fun closeAll(exchange: String): List<String> {
        val c = client(exchange) ?: return listOf("$exchange: sin claves")
        if (c is MexcTradeClient) {
            c.closeAll()
            return emptyList()
        }
        val gate = TradeRateGate.forBroker(exchange)
        val errores = mutableListOf<String>()
        for (posicion in positions(exchange)) {
            gate.await()
            try {
                closeOrder(
                    TradeCloseIntent(
                        exchange = exchange,
                        symbol = posicion.symbol,
                        positionId = posicion.positionId,
                        side = posicion.side,
                        qty = 0.0,
                        holdQty = posicion.qty,
                        openType = TradeMarginModes.openType(posicion.marginMode),
                        price = null,
                        refPrice = posicion.markPrice
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errores += "${posicion.symbol}: ${e.message ?: "error"}"
            }
        }
        return errores
    }

    // ------------------------------------------------------------- M3: gestión
    override suspend fun stops(exchange: String): List<TradeStop> =
        when (val c = client(exchange)) {
            is MexcTradeClient -> c.stops()
            is BitunixTradeClient -> c.stops()
            is BingxTradeClient -> c.stops()
            else -> emptyList()
        }

    override suspend fun placeTpsl(intent: TradeTpslIntent) {
        when (val c = client(intent.exchange)) {
            is MexcTradeClient -> c.placeTpsl(intent)
            is BitunixTradeClient -> c.placeTpsl(intent)
            is BingxTradeClient -> c.placeTpsl(intent)
            else -> throw TradeBrokerError("Broker no disponible", broker = intent.exchange)
        }
    }

    override suspend fun cancelStop(exchange: String, stopId: String, symbol: String) {
        when (val c = client(exchange)) {
            is MexcTradeClient -> c.cancelStop(stopId)
            is BitunixTradeClient -> c.cancelStop(stopId, symbol)
            is BingxTradeClient -> c.cancelStop(stopId, symbol)
            else -> throw TradeBrokerError("Broker no disponible", broker = exchange)
        }
    }

    override suspend fun cancelOrders(exchange: String, orders: List<Pair<String, String>>) {
        when (val c = client(exchange)) {
            is MexcTradeClient -> c.cancelOrders(orders)
            is BitunixTradeClient -> c.cancelOrders(orders)
            is BingxTradeClient -> c.cancelOrders(orders)
            else -> throw TradeBrokerError("Broker no disponible", broker = exchange)
        }
    }

    override suspend fun cancelAllOrders(exchange: String) {
        when (val c = client(exchange)) {
            is MexcTradeClient -> c.cancelAllOrders()
            is BitunixTradeClient -> c.cancelAllOrders()
            is BingxTradeClient -> c.cancelAllOrders()
            else -> throw TradeBrokerError("Broker no disponible", broker = exchange)
        }
    }

    override suspend fun changeMargin(intent: TradeMarginIntent) {
        when (val c = client(intent.exchange)) {
            is MexcTradeClient -> c.changeMargin(intent)
            is BitunixTradeClient -> c.changeMargin(intent)
            is BingxTradeClient -> c.changeMargin(intent)
            else -> throw TradeBrokerError("Broker no disponible", broker = intent.exchange)
        }
    }

    // MEXC aplica el modo en el openType de la orden: no hay modo de cuenta que
    // leer ni cambiar. Bitunix y BingX si lo guardan por par.
    override suspend fun marginMode(exchange: String, symbol: String): String? =
        when (val c = client(exchange)) {
            is BitunixTradeClient -> c.marginMode(symbol)
            is BingxTradeClient -> c.marginMode(symbol)
            else -> null
        }

    override suspend fun setMarginMode(exchange: String, symbol: String, mode: String) {
        when (val c = client(exchange)) {
            is BitunixTradeClient -> c.setMarginMode(symbol, mode)
            is BingxTradeClient -> c.setMarginMode(symbol, mode)
            is MexcTradeClient -> Unit // el modo viaja en openType
            else -> throw TradeBrokerError("Broker no disponible", broker = exchange)
        }
    }

    override suspend fun reverse(position: TradePosition) {
        when (val c = client(position.exchange)) {
            is MexcTradeClient -> c.reverse(position)
            is BitunixTradeClient -> c.reverse(position)
            is BingxTradeClient -> c.reverse(position)
            else -> throw TradeBrokerError("Broker no disponible", broker = position.exchange)
        }
    }

    override suspend fun modifyNative(intent: TradeModifyIntent) {
        val c = client(intent.exchange)
        if (c is BitunixTradeClient) {
            c.modifyOrder(intent)
        } else {
            throw TradeBrokerError(
                "Este broker no edita ordenes: se cancelan y se reenvian.",
                broker = intent.exchange
            )
        }
    }

    override fun nativeModify(exchange: String): Boolean = exchange == TradeBrokers.BITUNIX
}
