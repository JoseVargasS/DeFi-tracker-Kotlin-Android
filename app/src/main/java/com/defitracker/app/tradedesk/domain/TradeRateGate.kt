package com.defitracker.app.tradedesk.domain

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// Deja arrancar como maximo `perSecond` peticiones por segundo.
// Serializa solo el arranque de cada envio, no la espera de la respuesta: los
// cierres siguen solapados, pero el broker nunca ve mas de los que aguanta.
// (V) ritmo.py: la version de escritorio es un hilo con candado
class TradeRateGate(
    perSecond: Double,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    private val huecoMs: Long = if (perSecond <= 0.0) 0L else (1000.0 / perSecond).toLong()
    private val mutex = Mutex()
    private var ultimo = Long.MIN_VALUE

    suspend fun await() {
        if (huecoMs <= 0L) return
        mutex.withLock {
            val ahora = nowMs()
            val faltan = if (ultimo == Long.MIN_VALUE) 0L else ultimo + huecoMs - ahora
            if (faltan > 0L) delay(faltan)
            ultimo = nowMs()
        }
    }

    companion object {
        // Ordenes por segundo que soporta cada broker (ver docs/TRADE_DESK.md §6):
        // MEXC order/create 4 cada 2 s, Bitunix flash_close 5/s, sin datos de BingX.
        val RITMO_ORDEN: Map<String, Int> = mapOf(
            TradeBrokers.MEXC to 2,
            TradeBrokers.BITUNIX to 4,
            TradeBrokers.BINGX to 2
        )

        fun forBroker(exchange: String): TradeRateGate =
            TradeRateGate((RITMO_ORDEN[exchange] ?: 2).toDouble())
    }
}
