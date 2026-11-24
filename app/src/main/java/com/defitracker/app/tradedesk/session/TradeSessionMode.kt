package com.defitracker.app.tradedesk.session

import com.defitracker.app.tradedesk.domain.TradeBrokers

enum class TradeSessionMode {
    CHART,
    FULL
}

internal class TradeSessionOwners {
    private val entries = mutableMapOf<Any, TradeSessionMode>()

    fun acquire(owner: Any, mode: TradeSessionMode): Boolean = entries.put(owner, mode) == null
    fun release(owner: Any): Boolean = entries.remove(owner) != null
    fun hasOwners(): Boolean = entries.isNotEmpty()
    fun hasFullOwner(): Boolean = entries.values.any { it == TradeSessionMode.FULL }
    fun count(): Int = entries.size
}

internal class TradeOrdersPollGate {
    private val lock = Any()
    private val nextPollAtMs = mutableMapOf<String, Long>()
    private val bingxRetryMs = mutableMapOf<String, Long>()

    fun claim(exchange: String, now: Long): Boolean = synchronized(lock) {
        if (now < nextPollAtMs.getOrDefault(exchange, 0L)) return@synchronized false
        nextPollAtMs[exchange] = Long.MAX_VALUE
        true
    }

    fun complete(exchange: String, success: Boolean, now: Long) = synchronized(lock) {
        val delayMs = if (success) {
            bingxRetryMs.remove(exchange)
            if (exchange == TradeBrokers.BINGX) TradeSession.BINGX_OPEN_ORDERS_POLL_MS
            else (TradeSession.POSICIONES_SEG * 1000).toLong()
        } else if (exchange == TradeBrokers.BINGX) {
            val retryMs = bingxRetryMs[exchange] ?: TradeSession.BINGX_OPEN_ORDERS_RETRY_INITIAL_MS
            bingxRetryMs[exchange] = (retryMs * 2).coerceAtMost(TradeSession.BINGX_OPEN_ORDERS_RETRY_MAX_MS)
            retryMs
        } else (TradeSession.POSICIONES_SEG * 1000).toLong()
        nextPollAtMs[exchange] = now + delayMs
    }

    fun abandon(exchange: String, now: Long) = synchronized(lock) {
        nextPollAtMs[exchange] = now
    }
}
