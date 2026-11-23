package com.defitracker.app.tradedesk.session

import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeSymbols
import com.defitracker.app.tradedesk.domain.model.TradeOpenOrder
import com.defitracker.app.tradedesk.domain.model.TradePosition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive

// Los jobs de la sesion: precios, cuenta, secundario y catalogo. Viven aparte
// para que TradeSession no pase de ~600 lineas; comparten su estado interno.
// (V) session.py: _hilo_precios / _hilo_cuenta / _hilo_secundario

// Precios de un broker: round-robin sobre sus tarjetas, 0,7 s entre requests.
// Sin claves o sin tarjetas no hay nada que pedir: se reevalua cada 3 s en vez
// de dar vueltas cada 0,7 s (las posiciones ya traen su markPrice del accountJob).
internal suspend fun TradeSession.tickerJob(broker: String) {
    val backoff = TradeBackoff()
    var indice = 0
    while (currentCoroutineContext().isActive) {
        val lista = cardsOf(broker)
        if (!gateway.connected(broker) || lista.isEmpty()) {
            delay(SIN_TRABAJO_MS)
            continue
        }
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
        delay((backoff.waitSeconds * 1000).toLong())
    }
}

// Precio por el socket compartido del chart (`observeLivePrices`), sin abrir uno
// propio. Solo cubre los pares que la app sigue: los demas siguen por REST en
// tickerJob. (V) docs/DATA_SOURCES.md §2.1
//
// NO se usa todavia, y es a proposito: `observeLivePrices` sigue a TODOS los
// pares seguidos (hoy 20), asi que abrir el socket para 2 tarjetas mete mas KB
// de los que ahorra en REST. Se podria activar el dia que exista una version
// filtrada por simbolos.

// cada cuanto se reevalua un broker que no tiene nada que pedir
private const val SIN_TRABAJO_MS = 3_000L
private const val BINGX_OPEN_ORDERS_POLL_MS = 15_000L
private const val BINGX_OPEN_ORDERS_RETRY_INITIAL_MS = 30_000L
private const val BINGX_OPEN_ORDERS_RETRY_MAX_MS = 300_000L

// Posiciones y stops mantienen su cadencia. BingX limita su endpoint de ordenes,
// asi que esas consultas van cada 15 s y los errores solo retrasan ese endpoint.
internal suspend fun TradeSession.accountJob() {
    val backoff = TradeBackoff(TradeSession.POSICIONES_SEG, TradeSession.MAX_ESPERA_SEG)
    val nextOrdersPollAtMs = mutableMapOf<String, Long>()
    val bingxOrdersRetryMs = mutableMapOf<String, Long>()
    while (currentCoroutineContext().isActive) {
        val brokers = TradeBrokers.ALL.filter { gateway.connected(it) }
        if (brokers.isNotEmpty()) {
            var fallo = false
            val resultados = coroutineScope {
                brokers.map { broker ->
                    async {
                        val posiciones = safe { gateway.positions(broker) }
                        val nowMs = System.nanoTime() / 1_000_000L
                        val ordenes = if (nowMs >= nextOrdersPollAtMs.getOrDefault(broker, 0L)) {
                            safe { gateway.openOrders(broker) }
                        } else {
                            null
                        }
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
                    if (resOrdenes == null) {
                        ordenes += lastOrders[broker].orEmpty()
                    } else {
                        resOrdenes.onSuccess {
                            lastOrders[broker] = it
                            ordenes += it
                            val intervalMs = if (broker == TradeBrokers.BINGX) {
                                BINGX_OPEN_ORDERS_POLL_MS
                            } else {
                                (TradeSession.POSICIONES_SEG * 1000).toLong()
                            }
                            nextOrdersPollAtMs[broker] = System.nanoTime() / 1_000_000L + intervalMs
                            bingxOrdersRetryMs.remove(broker)
                        }.onFailure {
                            emitError("ordenes $broker: ${it.message ?: "error"}")
                            ordenes += lastOrders[broker].orEmpty()
                            if (broker == TradeBrokers.BINGX) {
                                val retryMs = bingxOrdersRetryMs[broker]
                                    ?: BINGX_OPEN_ORDERS_RETRY_INITIAL_MS
                                nextOrdersPollAtMs[broker] = System.nanoTime() / 1_000_000L + retryMs
                                bingxOrdersRetryMs[broker] =
                                    (retryMs * 2).coerceAtMost(BINGX_OPEN_ORDERS_RETRY_MAX_MS)
                            } else {
                                fallo = true
                            }
                        }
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
internal suspend fun TradeSession.secondaryJob() {
    var nextHistory = 0L
    var nextBalances = nowMs() + (TradeSession.SALDOS_SEG * 1000).toLong()
    var nextFunding = nowMs() + (TradeSession.FONDOS_SEG * 1000).toLong()
    var nextIp = nowMs() + (TradeSession.IP_SEG * 1000).toLong()
    while (currentCoroutineContext().isActive) {
        val ahora = nowMs()
        if (historyVisible && ahora >= nextHistory) {
            nextHistory = ahora + (TradeSession.HISTORIAL_SEG * 1000).toLong()
            refreshHistory()
        }
        if (ahora >= nextBalances) {
            nextBalances = ahora + (TradeSession.SALDOS_SEG * 1000).toLong()
            refreshBalances()
        }
        if (ahora >= nextFunding) {
            nextFunding = ahora + (TradeSession.FONDOS_SEG * 1000).toLong()
            refreshFunding()
        }
        if (ahora >= nextIp) {
            // la IP cambia (o el ISP la rota): se revalida cada 15 min
            nextIp = ahora + (TradeSession.IP_SEG * 1000).toLong()
            refreshIp()
        }
        delay(500)
    }
}

// Catalogo de futuros: que pares admite cada broker.
internal suspend fun TradeSession.catalogJob() {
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

internal suspend fun TradeSession.ipJob() {
    refreshIp()
}
