package com.defitracker.app.tradedesk.domain

import com.defitracker.app.tradedesk.domain.model.HistoryOrder
import com.defitracker.app.tradedesk.domain.model.OperationRow

// Empareja ordenes del historial en **operaciones**: una fila por posicion, no por orden.
//
// Las APIs devuelven una fila por orden, asi que un cierre parcial aparece como
// varias filas sueltas y el PnL y las fees quedan separados. Aca se juntan:
//
// - MEXC trae `positionId` en el historial: todo lo de una posicion se agrupa por ese id.
// - Bitunix y BingX no traen `positionId`: se empareja con una cola FIFO por
//   (broker, simbolo, lado): cada cierre consume las aperturas anteriores en orden.
//
// Modulo puro (sin red ni widgets).
// (V) operaciones.py
object TradeOperations {

    private const val TOL = 1e-9

    // (lado, es_cierre) con la convencion de cada broker.
    // En MEXC `side` 1/3 abren long/short y 2/4 cierran short/long. En Bitunix y
    // BingX el cliente normaliza al mismo criterio y `reduceOnly` dice si cerraba;
    // si no viene, se usa el PnL realizado.
    fun ladoYCierre(order: HistoryOrder): Pair<String, Boolean> {
        if (order.exchange == TradeBrokers.MEXC) {
            return when (order.side) {
                1 -> "LONG" to false
                2 -> "SHORT" to true
                3 -> "SHORT" to false
                4 -> "LONG" to true
                else -> "?" to false
            }
        }
        val cierra = order.reduceOnly ?: (order.pnl != 0.0)
        if (!cierra) {
            return when (order.side) {
                1 -> "LONG" to false
                3 -> "SHORT" to false
                else -> "?" to false
            }
        }
        return when (order.side) {
            1, 2 -> "SHORT" to true
            3, 4 -> "LONG" to true
            else -> "?" to true
        }
    }

    // Agrupa las ordenes del historial en operaciones, de la mas nueva a la mas vieja.
    fun group(orders: List<HistoryOrder>): List<OperationRow> {
        val groups = LinkedHashMap<Pair<String, String>, MutableList<HistoryOrder>>()
        val loose = mutableListOf<HistoryOrder>()
        for (order in orders) {
            val ident = order.positionId
            if (!ident.isNullOrEmpty()) {
                groups.getOrPut(order.exchange to ident) { mutableListOf() }.add(order)
            } else {
                loose.add(order)
            }
        }
        val rows = groups.map { (key, group) ->
            groupRow(group, "pos|${key.first}|${key.second}")
        }.toMutableList()
        rows.addAll(fifoRows(loose))
        return rows.sortedByDescending { it.orderRef }
    }

    // Una posicion de MEXC: aperturas y cierres comparten `positionId`.
    private fun groupRow(orders: List<HistoryOrder>, key: String): OperationRow {
        val sorted = orders.sortedBy { it.timeMs }
        val openings = sorted.filter { !ladoYCierre(it).second }
        val closings = sorted.filter { ladoYCierre(it).second }
        val first = openings.firstOrNull() ?: closings.firstOrNull() ?: sorted.first()
        val side = ladoYCierre(first).first
        val qty = openings.sumOf { it.qty }.takeIf { it != 0.0 } ?: closings.sumOf { it.qty }
        val opened = openings.sumOf { it.qty }
        val closed = closings.sumOf { it.qty }
        val openedAt = openings.firstOrNull()?.timeMs ?: closings.firstOrNull()?.timeMs ?: 0L
        val closedAt = closings.lastOrNull()?.timeMs ?: 0L
        return row(
            first,
            side,
            qty,
            weightedAverage(openings.map { it.price to it.qty }),
            weightedAverage(closings.map { it.price to it.qty }),
            closings.sumOf { it.pnl },
            sorted.sumOf { it.fee },
            openedAt,
            closedAt,
            opened,
            closed,
            key,
            orderIds(sorted)
        )
    }

    // Bitunix y BingX: empareja por (broker, simbolo, lado) con una cola FIFO.
    private fun fifoRows(orders: List<HistoryOrder>): List<OperationRow> {
        val batches = LinkedHashMap<String, MutableList<FifoBatch>>()
        val rows = mutableListOf<OperationRow>()
        for (order in orders.sortedBy { it.timeMs }) {
            val (side, closes) = ladoYCierre(order)
            val key = "${order.exchange}|${order.symbol}|$side"
            val qty = order.qty
            if (!closes) {
                batches.getOrPut(key) { mutableListOf() }.add(
                    FifoBatch(
                        symbol = order.symbol,
                        exchange = order.exchange,
                        side = side,
                        key = "fifo|${order.exchange}|${order.symbol}|$side|" +
                            "${order.timeMs}|${TradeNumbers.formatG(qty)}",
                        qty = qty,
                        entry = order.price,
                        openedAt = order.timeMs,
                        closedAt = 0L,
                        exitValue = 0.0,
                        closed = 0.0,
                        pnl = 0.0,
                        fee = order.fee,
                        orderIds = mutableListOf<String>().apply { order.orderId?.let { add(it) } }
                    )
                )
                continue
            }
            var remaining = qty
            val pnl = order.pnl
            val fee = order.fee
            for (batch in batches[key].orEmpty()) {
                if (remaining <= TOL) break
                val hole = batch.qty - batch.closed
                if (hole <= TOL) continue
                val take = minOf(hole, remaining)
                val part = if (qty > TOL) take / qty else 1.0
                if (order.orderId != null && order.orderId !in batch.orderIds) {
                    batch.orderIds.add(order.orderId)
                }
                batch.closed += take
                batch.exitValue += take * order.price
                batch.pnl += pnl * part
                batch.fee += fee * part
                batch.closedAt = maxOf(batch.closedAt, order.timeMs)
                remaining -= take
            }
            if (remaining > TOL) {
                // cierre de una posicion abierta antes de la ventana del historial
                rows.add(
                    row(
                        order,
                        side,
                        remaining,
                        0.0,
                        order.price,
                        pnl,
                        fee,
                        order.timeMs,
                        order.timeMs,
                        remaining,
                        remaining,
                        "cierre|${order.exchange}|${order.symbol}|${order.timeMs}|$side|" +
                            TradeNumbers.formatG(remaining),
                        listOfNotNull(order.orderId)
                    )
                )
            }
        }
        for (group in batches.values) {
            for (batch in group) {
                val exit = if (batch.closed > TOL) batch.exitValue / batch.closed else 0.0
                rows.add(
                    row(
                        orderStub(batch),
                        batch.side,
                        batch.qty,
                        batch.entry,
                        exit,
                        batch.pnl,
                        batch.fee,
                        batch.openedAt,
                        batch.closedAt,
                        batch.qty,
                        batch.closed,
                        batch.key,
                        batch.orderIds
                    )
                )
            }
        }
        return rows
    }

    private fun orderStub(batch: FifoBatch): HistoryOrder = HistoryOrder(
        exchange = batch.exchange,
        symbol = batch.symbol,
        side = 1,
        qty = batch.qty,
        price = batch.entry,
        pnl = 0.0,
        fee = 0.0,
        timeMs = batch.openedAt
    )

    private fun row(
        base: HistoryOrder,
        side: String,
        qty: Double,
        entry: Double,
        exit: Double,
        pnl: Double,
        fee: Double,
        openedAt: Long,
        closedAt: Long,
        opened: Double,
        closed: Double,
        key: String,
        orderIds: List<String>
    ): OperationRow {
        val state = when {
            closed <= TOL -> "Abierta"
            closed >= qty - maxOf(TOL, qty * 1e-9) -> "Cerrada"
            else -> "Parcial"
        }
        return OperationRow(
            symbol = base.symbol,
            exchange = base.exchange,
            side = side,
            qty = qty,
            entry = entry,
            exit = exit,
            pnl = pnl,
            fee = fee,
            openedAt = openedAt,
            closedAt = closedAt,
            openedQty = opened,
            closedQty = closed,
            state = state,
            key = key,
            orderRef = if (openedAt != 0L) openedAt else closedAt,
            orderIds = orderIds
        )
    }

    // Media ponderada de [(precio, cantidad)]; 0 si no hay cantidad.
    private fun weightedAverage(pairs: List<Pair<Double, Double>>): Double {
        val total = pairs.sumOf { it.second }
        if (total <= 0.0) return 0.0
        return pairs.sumOf { it.first * it.second } / total
    }

    private fun orderIds(orders: List<HistoryOrder>): List<String> {
        val seen = LinkedHashSet<String>()
        for (order in orders) {
            val id = order.orderId
            if (!id.isNullOrEmpty()) seen.add(id)
        }
        return seen.toList()
    }

    private class FifoBatch(
        val symbol: String,
        val exchange: String,
        val side: String,
        val key: String,
        val qty: Double,
        val entry: Double,
        val openedAt: Long,
        var closedAt: Long,
        var exitValue: Double,
        var closed: Double,
        var pnl: Double,
        var fee: Double,
        val orderIds: MutableList<String>
    )
}
