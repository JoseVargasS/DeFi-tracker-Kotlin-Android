package com.defitracker.app.tradedesk.session

import com.defitracker.app.tradedesk.controller.TradeBatchController
import com.defitracker.app.tradedesk.controller.TradeController
import com.defitracker.app.tradedesk.controller.TradeOrdersController
import com.defitracker.app.tradedesk.controller.TradeTpslController
import com.defitracker.app.tradedesk.data.broker.TradeIpClient
import com.defitracker.app.tradedesk.data.store.TradeConfigStore
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeSymbols
import com.defitracker.app.tradedesk.domain.archive.TradeArchive
import com.defitracker.app.tradedesk.domain.model.CardForm
import com.defitracker.app.tradedesk.domain.model.MarketContract
import com.defitracker.app.tradedesk.domain.model.OperationRow
import com.defitracker.app.tradedesk.domain.model.TradeCard
import com.defitracker.app.tradedesk.domain.model.TradeConfig
import com.defitracker.app.tradedesk.domain.model.TradeOpenOrder
import com.defitracker.app.tradedesk.domain.model.TradePosition
import com.defitracker.app.tradedesk.domain.model.TradeStop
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

    // Escrituras (abrir/cerrar): viven en el controller, no aqui.
    private val controller = TradeController(
        gateway = gateway,
        scope = { scope },
        refresh = { broker -> refreshAccount(broker) },
        snapshots = { broker -> positionsSnapshot(broker) },
        status = { texto -> state.status.value = texto },
        error = { texto -> emitError(texto) }
    )

    // TP/SL, break-even y margen: gestion de riesgo, pasa con DRY-RUN.
    private val tpsl = TradeTpslController(
        gateway = gateway,
        scope = { scope },
        refresh = { broker -> refreshAccount(broker) },
        refPrice = { broker, symbol -> precioRef(broker, symbol) },
        status = { texto -> state.status.value = texto },
        error = { texto -> emitError(texto) }
    )

    // Cancelar y modificar ordenes vivas.
    private val ordenes = TradeOrdersController(
        gateway = gateway,
        scope = { scope },
        refresh = { broker -> refreshAccount(broker) },
        status = { texto -> state.status.value = texto },
        error = { texto -> emitError(texto) }
    )

    // ENVIAR TODAS: brokers en paralelo, tarjetas en serie por broker.
    private val lote = TradeBatchController(
        gateway = gateway,
        scope = { scope },
        refresh = { broker -> refreshAccount(broker) },
        status = { texto -> state.status.value = texto },
        error = { texto -> emitError(texto) }
    )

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

    // Las posiciones que el poller tiene ahora de ese broker. El cierre total
    // las usa para saber que se esperaba cerrar y comprobarlo despues.
    fun positionsSnapshot(exchange: String): List<TradePosition> =
        synchronized(lock) { lastPositions[exchange].orEmpty() }

    // La barra de estado de la pantalla. El cierre lo usa para dejar rastro de
    // lo que se va a mandar antes de que el usuario confirme.
    fun setStatus(texto: String) {
        state.status.value = texto
    }

    // ------------------------------------------------------------------ escritura
    // DRY-RUN arranca siempre encendido en cada arranque en frio: no se persiste.
    fun setDryRun(dry: Boolean) {
        state.dryRun.value = dry
        state.status.value = if (dry) {
            "DRY-RUN activo · no abre ni cierra posiciones"
        } else {
            "REAL · las órdenes se envían"
        }
    }

    // Abre una posicion con lo que hay en la tarjeta.
    fun openMarket(exchange: String, symbol: String, form: CardForm, side: String) {
        controller.open(
            exchange = exchange,
            symbol = symbol,
            form = form,
            side = side,
            dry = state.dryRun.value,
            refPrice = precioRef(exchange, symbol) ?: 0.0
        )
    }

    fun closePosition(position: TradePosition, pct: Double, price: Double? = null) {
        controller.close(position, pct, price, state.dryRun.value)
    }

    fun closeSelected(positions: List<TradePosition>) {
        controller.closeSelected(positions, state.dryRun.value)
    }

    fun closeAll() {
        controller.closeAll(state.dryRun.value)
    }

    // ------------------------------------------------- M3: TP/SL, BE y margen
    fun applyTpsl(position: TradePosition, tp: Double?, sl: Double?) {
        tpsl.apply(position, tp, sl)
    }

    fun breakEven(position: TradePosition) {
        tpsl.breakEven(position)
    }

    fun breakEvenAll(positions: List<TradePosition>) {
        tpsl.breakEvenAll(positions)
    }

    fun changeMargin(position: TradePosition, amount: Double, add: Boolean) {
        tpsl.margin(position, amount, add)
    }

    // ------------------------------------------------- M3: ordenes vivas
    fun cancelOrder(order: TradeOpenOrder) {
        ordenes.cancel(order)
    }

    fun cancelAllOrders(orders: List<TradeOpenOrder>) {
        ordenes.cancelAll(orders)
    }

    fun modifyOrder(
        order: TradeOpenOrder,
        monto: Double,
        price: Double?,
        tp: Double?,
        sl: Double?
    ) {
        ordenes.modify(order, monto, price, tp, sl)
    }

    // ------------------------------------------------- M5: import del PC
    // El archivo del PC se pega tal cual: config.json (tarjetas) u
    // operaciones.json (historial). Se valida antes de tocar nada.
    // (V) plan §7.1 y §7.2
    fun importar(texto: String): String {
        val config = configStore.importText(texto)
        if (config != null) {
            cards.value = config.cards
            publishCards()
            return "Tarjetas importadas: ${config.cards.size}"
        }
        val filas = com.defitracker.app.tradedesk.domain.archive.TradeArchiveJson.read(texto)
        if (filas != null) {
            val todas = archive.merge(filas)
            publishArchive()
            return "Operaciones importadas: ${filas.size} (archivo: ${todas.size})"
        }
        return "El archivo no es un config.json ni un operaciones.json."
    }

    // Historial y saldos del catalogo tras un import.
    fun reloadCards() {
        cards.value = configStore.read().cards
        publishCards()
    }

    // ------------------------------------------------- M4: reverse y lote
    fun reverse(position: TradePosition) {
        controller.reverse(position, state.dryRun.value)
    }

    fun sendBatch(items: List<TradeBatchController.Item>) {
        lote.send(items, state.dryRun.value)
    }

    // Los cambios de la tarjeta se guardan (apalancamiento, margen, modo).
    fun updateCard(cardId: String, leverage: String, marginMode: String, sizeMode: String) {
        updateCards(
            cards.value.map {
                if (it.id == cardId) {
                    it.copy(leverage = leverage, marginMode = marginMode, sizeMode = sizeMode)
                } else {
                    it
                }
            }
        )
    }

    // ---------------------------------------------------------------- historial
    // El historial se pide solo con la pestaña visible.
    fun setHistoryVisible(visible: Boolean) {
        historyVisible = visible
    }
    fun loadMoreHistory() {
        scope?.launch { refreshHistory(more = true) }
    }

    // Jalar hacia abajo: pide ya lo que la cadencia deja para despues.
    fun refreshNow() {
        scope?.launch {
            refreshBalances()
            refreshHistory()
        }
    }

    // Claves nuevas: catalogo, saldos, funding e historial se piden al toque,
    // sin esperar el turno del job (y el catalogo de Bitunix solo se puede
    // pedir cuando ya hay key, porque va firmado).
    fun keysChanged() {
        scope?.launch {
            catalogJob()
            refreshBalances()
            refreshFunding()
            refreshHistory()
        }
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
                            // los TP/SL viven en otro endpoint: sin ellos la fila
                            // no puede mostrar los niveles vigentes
                            val stops = safe { gateway.stops(broker) }
                            CuentaBroker(broker, posiciones, ordenes, stops)
                        }
                    }.awaitAll()
                }
                val posiciones = mutableListOf<TradePosition>()
                val ordenes = mutableListOf<TradeOpenOrder>()
                synchronized(lock) {
                    for (res in resultados) {
                        val broker = res.broker
                        val resPosiciones = res.posiciones
                        val resOrdenes = res.ordenes
                        resPosiciones.onSuccess {
                            val conNiveles = conStops(broker, it, res.stops.getOrDefault(emptyList()))
                            val conPaso = conNiveles.map { posicion -> conPaso(broker, posicion) }
                            lastPositions[broker] = conPaso
                            posiciones += conPaso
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

    // Relee posiciones y ordenes de un broker y los publica: despues de una
    // orden, una limite sin llenar no abre posicion.
    private suspend fun refreshAccount(exchange: String) {
        val posiciones = safe { gateway.positions(exchange) }
        val ordenes = safe { gateway.openOrders(exchange) }
        val stops = safe { gateway.stops(exchange) }
        synchronized(lock) {
            posiciones.onSuccess {
                val conNiveles = conStops(exchange, it, stops.getOrDefault(emptyList()))
                lastPositions[exchange] = conNiveles.map { pos -> conPaso(exchange, pos) }
            }.onFailure { emitError("posiciones $exchange: ${it.message ?: "error"}") }
            ordenes.onSuccess { lastOrders[exchange] = it }
                .onFailure { emitError("ordenes $exchange: ${it.message ?: "error"}") }
            state.positions.value = lastPositions.values.flatten()
            state.orders.value = lastOrders.values.flatten()
        }
    }

    // Cruza los TP/SL vigentes con las posiciones: `open_positions` (MEXC) no
    // los trae, Bitunix los parte en dos registros y BingX los lee de las
    // condicionales. Se empareja por positionId cuando lo hay y por par si no.
    // (V) decorate_positions de cada broker
    private fun conStops(
        exchange: String,
        posiciones: List<TradePosition>,
        stops: List<TradeStop>
    ): List<TradePosition> {
        if (stops.isEmpty()) return posiciones
        return posiciones.map { posicion ->
            val objetivo = TradeSymbols.canonical(posicion.symbol)
            val stop = stops.firstOrNull { s ->
                (s.positionId.isNotEmpty() && s.positionId == posicion.positionId) ||
                    TradeSymbols.canonical(s.symbol) == objetivo
            }
            if (stop == null) posicion else posicion.copy(tp = stop.tp, sl = stop.sl)
        }
    }

    // El paso del cierre parcial sale del catalogo del broker: MEXC cierra en
    // contratos enteros, los otros dos en el qtyStep del par. El contractSize
    // va con el para que el nocional de la fila salga en USDT.
    private fun conPaso(exchange: String, posicion: TradePosition): TradePosition {
        val contrato = synchronized(lock) {
            contracts["$exchange|${TradeSymbols.canonical(posicion.symbol)}"]
        }
        val paso = when (exchange) {
            TradeBrokers.BITUNIX -> contrato?.qtyStep
            TradeBrokers.BINGX -> contrato?.minQty
            else -> 1.0
        } ?: 1.0
        return posicion.copy(
            qtyStep = paso,
            contractSize = contrato?.contractSize?.takeIf { it > 0.0 } ?: 1.0,
            priceScale = contrato?.priceScale ?: 2
        )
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

// Lo que devuelve una vuelta de la cuenta por broker: posiciones, ordenes y los
// TP/SL vigentes (que viven en otro endpoint).
private data class CuentaBroker(
    val broker: String,
    val posiciones: Result<List<TradePosition>>,
    val ordenes: Result<List<TradeOpenOrder>>,
    val stops: Result<List<com.defitracker.app.tradedesk.domain.model.TradeStop>>
)
