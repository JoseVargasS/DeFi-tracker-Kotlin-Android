package com.defitracker.app.presentation.crypto_detail.chart

import com.defitracker.app.tradedesk.domain.model.TradePosition
import kotlin.math.abs
import kotlin.math.pow

// Nivel que el usuario acaba de confirmar, antes de que el poller (3 s) lo traiga.
// Sin esto la linea del TP/SL desaparece al cerrar el modal y vuelve a aparecer sola
// cuando llega el refresh. Se descarta cuando el broker ya lo refleja, cuando la
// posicion desaparece o a los 20 s (si el broker rechazo, la linea vuelve sola).
internal class BrokerLevelStaging(private val now: () -> Long = System::currentTimeMillis) {

    private data class Entry(val price: Double, val at: Long)

    private val pending = mutableMapOf<String, Entry>()

    // precio 0.0 = se borro: la linea se apaga al toque.
    fun stage(position: TradePosition, kind: String, price: Double) {
        pending[key(position, kind)] = Entry(price, now())
    }

    // null = no hay nada pendiente, se pinta el nivel del broker.
    fun level(position: TradePosition, kind: String): Double? = pending[key(position, kind)]?.price

    fun sync(positions: List<TradePosition>) {
        if (pending.isEmpty()) return
        val iter = pending.entries.iterator()
        while (iter.hasNext()) {
            val (clave, entry) = iter.next()
            val partes = clave.split('|')
            val position = positions.firstOrNull {
                it.exchange == partes[0] && it.positionId == partes[1]
            }
            if (position == null || now() - entry.at > TTL_MS) {
                iter.remove()
                continue
            }
            val real = if (partes[2] == "TP") position.tp else position.sl
            if (abs(real - entry.price) <= halfTick(position)) iter.remove()
        }
    }

    private fun key(position: TradePosition, kind: String): String =
        "${position.exchange}|${position.positionId}|$kind"

    private fun halfTick(position: TradePosition): Double =
        10.0.pow(-position.priceScale.coerceAtLeast(0)) / 2.0

    private companion object {
        const val TTL_MS = 20_000L
    }
}
