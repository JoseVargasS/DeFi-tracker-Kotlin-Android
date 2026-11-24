package com.defitracker.app.tradedesk.session

import com.defitracker.app.tradedesk.controller.TradeBatchController
import com.defitracker.app.tradedesk.controller.TradeController
import com.defitracker.app.tradedesk.controller.TradeOrdersController
import com.defitracker.app.tradedesk.controller.TradeTpslController
import com.defitracker.app.tradedesk.data.broker.TradeIpClient
import com.defitracker.app.tradedesk.data.store.TradeConfigStore
import com.defitracker.app.tradedesk.data.store.TradeLog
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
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
    internal val gateway: TradeBrokerGateway,
    private val configStore: TradeConfigStore,
    private val archive: TradeArchive,
    private val ipClient: TradeIpClient,
    internal val tradeLog: TradeLog
) {

    val state = TradeState()

    internal val historyStore = TradeHistoryStore(gateway, archive)

    // Escrituras en curso: la UI apaga los botones y un segundo toque no manda nada.
    internal val busy = TradeBusy()

    // `log`, `emitAlert` y `emitError` viven en TradeEvents.kt.

    // Escrituras (abrir/cerrar): viven en el controller, no aqui.
    private val controller = TradeController(
        gateway = gateway,
        scope = { scope },
        refresh = { broker -> refreshAccount(broker) },
        snapshots = { broker -> positionsSnapshot(broker) },
        status = { texto -> state.status.value = texto },
        error = { texto -> emitAlert(texto) },
        log = { texto -> log(texto) },
        busy = busy
    )

    // TP/SL, break-even y margen: gestion de riesgo, pasa con DRY-RUN.
    private val tpsl = TradeTpslController(
        gateway = gateway,
        scope = { scope },
        refresh = { broker -> refreshAccount(broker) },
        refPrice = { broker, symbol -> precioRef(broker, symbol) },
        status = { texto -> state.status.value = texto },
        error = { texto -> emitAlert(texto) },
        log = { texto -> log(texto) },
        busy = busy
    )

    // Cancelar y modificar ordenes vivas.
    private val ordenes = TradeOrdersController(
        gateway = gateway,
        scope = { scope },
        refresh = { broker -> refreshAccount(broker) },
        status = { texto -> state.status.value = texto },
        error = { texto -> emitAlert(texto) },
        log = { texto -> log(texto) },
        busy = busy
    )

    // ENVIAR TODAS: brokers en paralelo, tarjetas en serie por broker.
    private val lote = TradeBatchController(
        gateway = gateway,
        scope = { scope },
        refresh = { broker -> refreshAccount(broker) },
        status = { texto -> state.status.value = texto },
        error = { texto -> emitAlert(texto) },
        log = { texto -> log(texto) },
        busy = busy
    )

    internal val lock = Any()
    private val cards = MutableStateFlow<List<TradeCard>>(emptyList())
    internal val cardPrices = mutableMapOf<String, TradePrice>()
    private val contracts = mutableMapOf<String, MarketContract>()
    private val available = mutableMapOf<String, Set<String>>()
    internal val lastPositions = mutableMapOf<String, List<TradePosition>>()
    internal val lastOrders = mutableMapOf<String, List<TradeOpenOrder>>()
    private val ordersPollGate = TradeOrdersPollGate()

    internal val prices = TradePriceCache()
    private var scope: CoroutineScope? = null
    internal val owners = TradeSessionOwners()
    private val fullOwner = Any()
    private var accountHandle: Job? = null
    private var catalogHandle: Job? = null
    private var ipHandle: Job? = null
    private var secondaryHandle: Job? = null
    private val tickerHandles = mutableMapOf<String, Job>()

    @Volatile
    internal var historyVisible = false

    // ------------------------------------------------------------------ ciclo
    fun start() {
        acquire(fullOwner, TradeSessionMode.FULL)
    }

    fun stop() {
        release(fullOwner)
    }

    /** Mantiene la sesión activa mientras alguna pantalla propietaria la necesita. */
    fun acquire(owner: Any, mode: TradeSessionMode = TradeSessionMode.FULL) {
        synchronized(lock) {
            if (owners.acquire(owner, mode) && scope == null) {
                gateway.reloadKeys()
                cards.value = configStore.read().cards
                configStore.status?.let { state.status.value = it }
                scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            }
            reconcileJobsLocked()
        }
        publishCards()
        publishArchive()
    }

    fun release(owner: Any) {
        synchronized(lock) {
            owners.release(owner)
            if (!owners.hasOwners()) {
                scope?.cancel()
                scope = null
                accountHandle = null
                catalogHandle = null
                ipHandle = null
                secondaryHandle = null
                tickerHandles.clear()
            } else {
                reconcileJobsLocked()
            }
        }
    }

    private fun reconcileJobsLocked() {
        val alcance = scope ?: return
        val full = owners.hasFullOwner()
        val hasKeys = TradeBrokers.ALL.any(gateway::connected)
        val dataNeeded = full || hasKeys
        accountHandle = syncJob(accountHandle, dataNeeded, alcance) { accountJob() }
        catalogHandle = syncJob(catalogHandle, dataNeeded, alcance) { catalogJob() }
        ipHandle = syncJob(ipHandle, full, alcance) { ipJob() }
        secondaryHandle = syncJob(secondaryHandle, full, alcance) { secondaryJob() }
        TradeBrokers.ALL.forEach { broker ->
            val old = tickerHandles[broker]
            val next = syncJob(old, full, alcance) { tickerJob(broker) }
            if (next == null) tickerHandles.remove(broker) else tickerHandles[broker] = next
        }
    }

    private fun syncJob(job: Job?, needed: Boolean, alcance: CoroutineScope, block: suspend () -> Unit): Job? {
        if (!needed) {
            job?.cancel()
            return null
        }
        if (job?.isActive == true) return job
        return alcance.launch { block() }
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
    // (V) docs/TRADE_DESK.md §7
    fun importar(texto: String): String {
        val config = configStore.importText(texto)
        if (config != null) {
            cards.value = config.cards
            publishCards()
            // si el archivo no se pudo guardar, se avisa en vez de decir que si
            return configStore.status ?: "Tarjetas importadas: ${config.cards.size}"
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

    // Los jobs (precios, cuenta, secundario y catalogo) viven en
    // TradeSessionJobs.kt.

    // ---------------------------------------------------------------- refrescos
    internal suspend fun refreshHistory(more: Boolean = false) {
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
    internal suspend fun refreshBalances() {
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
    internal suspend fun refreshFunding() {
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

    internal suspend fun refreshIp() {
        val ip = ipClient.fetch()
        state.ip.value = ip
        if (ip.v4.isEmpty()) emitError("No se pudo consultar la IP IPv4.")
    }

    // Relee posiciones y ordenes de un broker y los publica: despues de una
    // orden, una limite sin llenar no abre posicion.
    private suspend fun refreshAccount(exchange: String) {
        val posiciones = safe { gateway.positions(exchange) }
        val ordenes = if (claimOrdersPoll(exchange)) {
            try { safe { gateway.openOrders(exchange) } }
            catch (e: CancellationException) { ordersPollGate.abandon(exchange, nowMs()); throw e }
        } else null
        val stops = safe { gateway.stops(exchange) }
        if (ordenes != null) recordOrdersPoll(exchange, ordenes.isSuccess)
        synchronized(lock) {
            posiciones.onSuccess {
                val conNiveles = if (stops.isSuccess) {
                    conStops(exchange, it, stops.getOrThrow())
                } else {
                    conservarStops(it, lastPositions[exchange].orEmpty())
                }
                lastPositions[exchange] = conNiveles.map { pos -> conPaso(exchange, pos) }
            }.onFailure { emitError("posiciones $exchange: ${it.message ?: "error"}") }
            ordenes?.onSuccess { lastOrders[exchange] = it }
                ?.onFailure { emitError("ordenes $exchange: ${it.message ?: "error"}") }
            state.positions.value = lastPositions.values.flatten()
            state.orders.value = lastOrders.values.flatten()
        }
    }

    // Cruza los TP/SL vigentes con las posiciones: `open_positions` (MEXC) no
    // los trae, Bitunix los parte en dos registros y BingX los lee de las
    // condicionales. Se empareja por positionId cuando lo hay y por par si no.
    // (V) decorate_positions de cada broker
    @Suppress("UNUSED_PARAMETER")
    internal fun conStops(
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

    internal fun conservarStops(
        posiciones: List<TradePosition>,
        anteriores: List<TradePosition>
    ): List<TradePosition> = posiciones.map { posicion ->
        val anterior = anteriores.firstOrNull {
            (it.positionId.isNotEmpty() && it.positionId == posicion.positionId) ||
                (it.exchange == posicion.exchange && TradeSymbols.canonical(it.symbol) == TradeSymbols.canonical(posicion.symbol))
        }
        if (anterior == null) posicion else posicion.copy(
            tp = posicion.tp.takeIf { it > 0.0 } ?: anterior.tp,
            sl = posicion.sl.takeIf { it > 0.0 } ?: anterior.sl
        )
    }

    // El paso del cierre parcial sale del catalogo del broker: MEXC cierra en
    // contratos enteros, los otros dos en el qtyStep del par. El contractSize
    // va con el para que el nocional de la fila salga en USDT.
    internal fun conPaso(exchange: String, posicion: TradePosition): TradePosition {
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
    internal fun setCatalog(broker: String, catalogo: Map<String, MarketContract>) {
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

    fun market(exchange: String, symbol: String): MarketContract? = synchronized(lock) {
        contracts["$exchange|${TradeSymbols.canonical(symbol)}"]
    }

    fun isAvailable(exchange: String, symbol: String): Boolean = synchronized(lock) {
        available[exchange]?.contains(TradeSymbols.canonical(symbol)) == true
    }

    internal fun publishCards() {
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
        configStore.status?.let { state.status.value = it }
        publishCards()
    }

    internal fun cardsOf(exchange: String): List<TradeCard> =
        cards.value.filter { it.exchange == exchange }

    // se permite el mismo par en los dos brokers: cada tarjeta lleva su id
    private fun uniqueCardId(symbol: String): String {
        val usados = cards.value.map { it.id }.toSet()
        if (symbol !in usados) return symbol
        var numero = 2
        while ("$symbol#$numero" in usados) numero++
        return "$symbol#$numero"
    }

    // Un error de red no es cancelacion: se sigue, pero el aviso sale.
    internal suspend fun <T> safe(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    internal fun nowMs(): Long = System.nanoTime() / 1_000_000L

    internal fun claimOrdersPoll(exchange: String, now: Long = nowMs()): Boolean = ordersPollGate.claim(exchange, now)

    internal fun recordOrdersPoll(exchange: String, success: Boolean, now: Long = nowMs()) =
        ordersPollGate.complete(exchange, success, now)

    internal fun abandonOrdersPoll(exchange: String) = ordersPollGate.abandon(exchange, nowMs())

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
        const val BINGX_OPEN_ORDERS_POLL_MS = 15_000L
        const val BINGX_OPEN_ORDERS_RETRY_INITIAL_MS = 30_000L
        const val BINGX_OPEN_ORDERS_RETRY_MAX_MS = 300_000L
    }
}

// Lo que devuelve una vuelta de la cuenta por broker: posiciones, ordenes y los
// TP/SL vigentes (que viven en otro endpoint).
internal data class CuentaBroker(
    val broker: String,
    val posiciones: Result<List<TradePosition>>,
    val ordenes: Result<List<TradeOpenOrder>>?,
    val stops: Result<List<com.defitracker.app.tradedesk.domain.model.TradeStop>>
)
