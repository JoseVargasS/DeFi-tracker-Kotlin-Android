package com.defitracker.app.tradedesk.session

import com.defitracker.app.tradedesk.data.broker.BingxTradeClient
import com.defitracker.app.tradedesk.data.broker.BitunixTradeClient
import com.defitracker.app.tradedesk.data.broker.MexcTradeClient
import com.defitracker.app.tradedesk.data.broker.TradeBrokerClient
import com.defitracker.app.tradedesk.data.keys.TradeKeyStore
import com.defitracker.app.tradedesk.data.keys.TradeKeys
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.model.HistoryOrder
import com.defitracker.app.tradedesk.domain.model.MarketContract
import com.defitracker.app.tradedesk.domain.model.TradeBalance
import com.defitracker.app.tradedesk.domain.model.TradeFunding
import com.defitracker.app.tradedesk.domain.model.TradeOpenOrder
import com.defitracker.app.tradedesk.domain.model.TradePosition
import com.defitracker.app.tradedesk.domain.model.TradeTicker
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
}
