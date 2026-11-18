package com.defitracker.app.tradedesk.session

import com.defitracker.app.tradedesk.data.broker.TradeIpClient
import com.defitracker.app.tradedesk.data.store.TradeConfigStore
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeSymbols
import com.defitracker.app.tradedesk.domain.archive.TradeArchive
import com.defitracker.app.tradedesk.domain.model.MarketContract
import com.defitracker.app.tradedesk.domain.model.OperationRow
import com.defitracker.app.tradedesk.domain.model.TradeCard
import com.defitracker.app.tradedesk.domain.model.TradeConfig
import com.defitracker.app.tradedesk.domain.model.TradeOpenOrder
import com.defitracker.app.tradedesk.domain.model.TradePosition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

// Sesion de solo lectura: consulta los tres brokers y publica el estado.
//
// - un job de precios por broker (round-robin sobre sus tarjetas, 0,7 s)
// - un job de cuenta (posiciones y ordenes cada 3 s)
// - un job secundario (historial, saldos, funding, IP)
// - un job de catalogo al entrar
//
// Solo primer plano: la pantalla arranca la sesion al abrirla y la detiene al
// salir. Un broker lento no frena a los demas: cada uno va en su propio job.
// (V) session.py + session_cuenta.py
@Singleton
class TradeSession @Inject constructor(
    private val gateway: TradeBrokerGateway,
    private val configStore: TradeConfigStore,
    private val archive: TradeArchive,
    private val ipClient: TradeIpClient
) {

    val state = TradeState()

    private val historyStore = TradeHistoryStore(gateway, archive)

    private val lock = Any()
    private val cards = MutableStateFlow<List<TradeCard>>(emptyList())
    private val cardPrices = mutableMapOf<String, TradePrice>()
    private val contracts = mutableMapOf<String, MarketContract>()
    private val available = mutableMapOf<String, Set<String>>()
    private val lastPositions = mutableMapOf<String, List<TradePosition>>()
    private val lastOrders = mutableMapOf<String, List<TradeOpenOrder>>()

    private val prices = TradePriceCache()
    private var scope: CoroutineScope? = null

    @Volatile
    private var historyVisible = false

    // ------------------------------------------------------------------ ciclo
    fun start() {
        synchronized(lock) {
            if (scope != null) return
            gateway.reloadKeys()
            cards.value = configStore.read().cards
            val nuevo = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            scope = nuevo
            nuevo.launch { catalogJob() }
            nuevo.launch { ipJob() }
            nuevo.launch { accountJob() }
            nuevo.launch { secondaryJob() }
            TradeBrokers.ALL.forEach { broker -> nuevo.launch { tickerJob(broker) } }
        }
        publishCards()
        // el archivo local se publica al instante, sin esperar la red
        publishArchive()
    }

    fun stop() {
        val actual = synchronized(lock) { scope.also { scope = null } }
        actual?.cancel()
    }

    // ----------------------------------------------------------------- tarjetas
    fun addCard(symbol: String): Boolean {
        val card = TradeCard(
            id = uniqueCardId(symbol),
            symbol = symbol,
            exchange = "",
            leverage = "10",
            marginMode = "Aislado",
            sizeMode = "Margen"
        )
        updateCards(cards.value + card)
        return true
    }

    fun removeCard(cardId: String) {
        synchronized(lock) { cardPrices.remove(cardId) }
        updateCards(cards.value.filter { it.id != cardId })
    }

    fun moveCard(cardId: String, index: Int) {
        val lista = cards.value.toMutableList()
        val actual = lista.indexOfFirst { it.id == cardId }
        if (actual < 0) return
        val card = lista.removeAt(actual)
        lista.add(index.coerceIn(0, lista.size), card)
        updateCards(lista)
    }

    // El broker de una tarjeta. No republica las tarjetas: el precio lo trae
    // el poller.
    fun setExchange(cardId: String, exchange: String) {
        synchronized(lock) { cardPrices.remove(cardId) }
        updateCards(cards.value.map { if (it.id == cardId) it.copy(exchange = exchange) else it })
    }

    // Precio del par si el poller lo trajo hace poco; si no, null.
    // Evita el ticker extra antes de una orden: el precio ya esta en pantalla.
    fun precioRef(exchange: String, symbol: String): Double? =
        prices.get(exchange, symbol)?.price

    // ---------------------------------------------------------------- historial
    // El historial se pide solo con la pestaña visible.
    fun setHistoryVisible(visible: Boolean) {
        historyVisible = visible
    }

    fun loadMoreHistory() {
        scope?.launch { refreshHistory(more = true) }
    }

    // ------------------------------------------------------------------ jobs
    // Precios de un broker: round-robin sobre sus tarjetas, 0,7 s entre requests.
    private suspend fun tickerJob(broker: String) {
        val backoff = TradeBackoff()
        var indice = 0
        while (currentCoroutineContext().isActive) {
            val lista = cardsOf(broker)
            if (lista.isNotEmpty() && gateway.connected(broker)) {
                val card = lista[indice % lista.size]
                indice++
                try {
                    val ticker = gateway.ticker(broker, card.symbol)
                    if (ticker.price > 0.0) {
                        prices.put(broker, card.symbol, ticker.price, ticker.changePct)
                        synchronized(lock) {
                            cardPrices[card.id] = TradePrice(
                                ticker.price,
                                ticker.changePct,
                                System.nanoTime() / 1_000_000L
                            )
                        }
                        state.tickers.update {
                            it + ("$broker|${TradeSymbols.canonical(card.symbol)}" to ticker)
                        }
                        publishCards()
                    }
                    backoff.succeeded()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    backoff.failed()
                    emitError("precio ${card.symbol}: ${e.message ?: "error"}")
                }
            }
            delay((backoff.waitSeconds * 1000).toLong())
        }
    }

    // Posiciones y ordenes de los tres brokers, cada uno por su lado.
    private suspend fun accountJob() {
        val backoff = TradeBackoff(POSICIONES_SEG, MAX_ESPERA_SEG)
        while (currentCoroutineContext().isActive) {
            val brokers = TradeBrokers.ALL.filter { gateway.connected(it) }
            if (brokers.isNotEmpty()) {
                var fallo = false
                val resultados = coroutineScope {
                    brokers.map { broker ->
                        async {
                            val posiciones = safe { gateway.positions(broker) }
                            val ordenes = safe { gateway.openOrders(broker) }
                            Triple(broker, posiciones, ordenes)
                        }
                    }.awaitAll()
                }
                val posiciones = mutableListOf<TradePosition>()
                val ordenes = mutableListOf<TradeOpenOrder>()
                synchronized(lock) {
                    for ((broker, resPosiciones, resOrdenes) in resultados) {
                        resPosiciones.onSuccess {
                            lastPositions[broker] = it
                            posiciones += it
                        }.onFailure {
                            fallo = true
                            emitError("posiciones $broker: ${it.message ?: "error"}")
                            posiciones += lastPositions[broker].orEmpty()
                        }
                        resOrdenes.onSuccess {
                            lastOrders[broker] = it
                            ordenes += it
                        }.onFailure {
                            fallo = true
                            emitError("ordenes $broker: ${it.message ?: "error"}")
                            ordenes += lastOrders[broker].orEmpty()
                        }
                    }
                }
                state.positions.value = posiciones
                state.orders.value = ordenes
                if (fallo) backoff.failed() else backoff.succeeded()
            }
            delay((backoff.waitSeconds * 1000).toLong())
        }
    }

    // Historial, saldos, funding e IP, cada uno con su cadencia.
    private suspend fun secondaryJob() {
        var nextHistory = 0L
        var nextBalances = nowMs() + (SALDOS_SEG * 1000).toLong()
        var nextFunding = nowMs() + (FONDOS_SEG * 1000).toLong()
        var nextIp = nowMs() + (IP_SEG * 1000).toLong()
        while (currentCoroutineContext().isActive) {
            val ahora = nowMs()
            if (historyVisible && ahora >= nextHistory) {
                nextHistory = ahora + (HISTORIAL_SEG * 1000).toLong()
                refreshHistory()
            }
            if (ahora >= nextBalances) {
                nextBalances = ahora + (SALDOS_SEG * 1000).toLong()
                refreshBalances()
            }
            if (ahora >= nextFunding) {
                nextFunding = ahora + (FONDOS_SEG * 1000).toLong()
                refreshFunding()
            }
            if (ahora >= nextIp) {
                // la IP cambia (o el ISP la rota): se revalida cada 15 min
                nextIp = ahora + (IP_SEG * 1000).toLong()
                refreshIp()
            }
            delay(500)
        }
    }

    // Catalogo de futuros: que pares admite cada broker.
    private suspend fun catalogJob() {
        // MEXC y BingX lo dan sin claves; Bitunix los pide firmados
        safe { gateway.contracts(TradeBrokers.MEXC) }
            .onSuccess { setCatalog(TradeBrokers.MEXC, it) }
            .onFailure { emitError("catalogo: ${it.message ?: "error"}") }
        if (gateway.connected(TradeBrokers.BITUNIX)) {
            safe { gateway.contracts(TradeBrokers.BITUNIX) }
                .onSuccess { setCatalog(TradeBrokers.BITUNIX, it) }
                .onFailure { emitError("catalogo bitunix: ${it.message ?: "error"}") }
        }
        safe { gateway.contracts(TradeBrokers.BINGX) }
            .onSuccess { setCatalog(TradeBrokers.BINGX, it) }
            .onFailure { emitError("catalogo bingx: ${it.message ?: "error"}") }
    }

    private suspend fun ipJob() {
        refreshIp()
    }

    // ---------------------------------------------------------------- refrescos
    private suspend fun refreshHistory(more: Boolean = false) {
        state.historyLoading.value = true
        try {
            val result = historyStore.load(more)
            if (result == null) return
            state.history.value = result.rows
            state.historyMore.value = result.more
            result.errors.forEach { emitError(it) }
        } finally {
            state.historyLoading.value = false
        }
    }

    // Saldo total de cada broker (libre + margen en uso).
    private suspend fun refreshBalances() {
        val brokers = TradeBrokers.ALL.filter { gateway.connected(it) }
        if (brokers.isEmpty()) return
        val resultados = coroutineScope {
            brokers.map { broker -> async { broker to safe { gateway.assets(broker) } } }.awaitAll()
        }
        val saldos = state.balances.value.toMutableMap()
        for ((broker, resultado) in resultados) {
            resultado.onSuccess { rows ->
                val usdt = rows.firstOrNull { it.asset.uppercase() == "USDT" }
                saldos[broker] = (usdt ?: rows.firstOrNull())?.equity ?: 0.0
            }.onFailure { emitError("saldo $broker: ${it.message ?: "error"}") }
        }
        state.balances.value = saldos
    }

    // Tasa y proximo cobro del funding de los pares en pantalla.
    private suspend fun refreshFunding() {
        val pares = linkedSetOf<Pair<String, String>>()
        cards.value.forEach { if (it.exchange.isNotEmpty()) pares += it.exchange to it.symbol }
        state.positions.value.forEach { pares += it.exchange to it.symbol }
        if (pares.isEmpty()) return
        val resultados = coroutineScope {
            pares.map { par ->
                async { par to safe { gateway.funding(par.first, par.second) } }
            }.awaitAll()
        }
        val fondos = state.fundings.value.toMutableMap()
        for ((par, resultado) in resultados) {
            resultado.onSuccess {
                fondos["${par.first}|${TradeSymbols.canonical(par.second)}"] = it
            }.onFailure { emitError("funding ${par.second}: ${it.message ?: "error"}") }
        }
        state.fundings.value = fondos
    }

    private suspend fun refreshIp() {
        val ip = ipClient.fetch()
        state.ip.value = ip
        if (ip.v4.isEmpty()) emitError("No se pudo consultar la IP IPv4.")
    }

    // ------------------------------------------------------------- publicacion
    private fun setCatalog(broker: String, catalogo: Map<String, MarketContract>) {
        synchronized(lock) {
            available[broker] = catalogo.keys.map { TradeSymbols.canonical(it) }.toSet()
            for ((symbol, contract) in catalogo) {
                contracts["$broker|${TradeSymbols.canonical(symbol)}"] = contract
            }
        }
        publishCatalog()
        publishCards()
    }

    // Catalogo merged del buscador: el de MEXC mas los pares que solo existen
    // en Bitunix o BingX. Todos en la forma de MEXC (BTC_USDT).
    // (V) session.py: _cargar_catalogo
    private fun publishCatalog() {
        val merged = LinkedHashMap<String, MarketContract>()
        synchronized(lock) {
            // primero MEXC: su catalogo manda
            for ((clave, contract) in contracts) {
                if (!clave.startsWith("${TradeBrokers.MEXC}|")) continue
                val simbolo = TradeSymbols.underscore(contract.symbol)
                merged[simbolo] = contract.copy(symbol = simbolo)
            }
            // despues los extras de Bitunix y BingX: solo si MEXC no los trae
            for ((clave, contract) in contracts) {
                if (clave.startsWith("${TradeBrokers.MEXC}|")) continue
                val simbolo = TradeSymbols.underscore(contract.symbol)
                if (simbolo in merged) continue
                merged[simbolo] = contract.copy(symbol = simbolo)
            }
            state.markets.value = merged
            state.availability.value = available.toMap()
        }
    }

    // El broker tiene claves guardadas.
    fun connected(exchange: String): Boolean = gateway.connected(exchange)

    private fun publishCards() {
        val lista = synchronized(lock) {
            cards.value.map { card ->
                val precio = cardPrices[card.id]
                TradeCardState(
                    card = card,
                    price = precio?.price ?: 0.0,
                    changePct = precio?.changePct ?: 0.0,
                    contract = contracts["${card.exchange}|${TradeSymbols.canonical(card.symbol)}"],
                    available = available[card.exchange]
                        ?.contains(TradeSymbols.canonical(card.symbol)) == true
                )
            }
        }
        state.cards.value = lista
    }

    private fun publishArchive() {
        state.history.value = archive.all()
        archive.notice?.let {
            state.events.trySend(TradeEvent.Notice(it.title, it.message, it.detail))
        }
        archive.status?.let { state.status.value = it }
    }

    private fun updateCards(lista: List<TradeCard>) {
        cards.value = lista
        configStore.write(TradeConfig(lista))
        publishCards()
    }

    private fun cardsOf(exchange: String): List<TradeCard> =
        cards.value.filter { it.exchange == exchange }

    // se permite el mismo par en los dos brokers: cada tarjeta lleva su id
    private fun uniqueCardId(symbol: String): String {
        val usados = cards.value.map { it.id }.toSet()
        if (symbol !in usados) return symbol
        var numero = 2
        while ("$symbol#$numero" in usados) numero++
        return "$symbol#$numero"
    }

    private fun emitError(message: String) {
        state.events.trySend(TradeEvent.Error(message))
    }

    // Un error de red no es cancelacion: se sigue, pero el aviso sale.
    private suspend fun <T> safe(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    private fun nowMs(): Long = System.nanoTime() / 1_000_000L

    companion object {
        // 0,7 s entre requests de ticker de un broker
        const val TICKER_SEG = 0.70
        // un precio mas viejo de 5 s no se usa para enviar
        const val PRECIO_MAX_EDAD_MS = 5_000L
        // refresco de posiciones y ordenes
        const val POSICIONES_SEG = 3.0
        // refresco del historial (solo con la pestana visible)
        const val HISTORIAL_SEG = 15.0
        // balances de los tres brokers
        const val SALDOS_SEG = 15.0
        // funding por par
        const val FONDOS_SEG = 60.0
        // revalidar la IP
        const val IP_SEG = 900.0
        // filas por pagina del historial
        const val HISTORIAL_PAGINA = 50
        // tope del backoff
        const val MAX_ESPERA_SEG = 5.0
    }
}
