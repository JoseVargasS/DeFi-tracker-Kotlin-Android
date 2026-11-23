package com.defitracker.app.tradedesk.controller

import com.defitracker.app.tradedesk.data.broker.TradeTransportException
import com.defitracker.app.tradedesk.domain.model.TradeModifyIntent
import com.defitracker.app.tradedesk.domain.model.TradeOpenIntent
import com.defitracker.app.tradedesk.domain.model.TradeOpenOrder
import com.defitracker.app.tradedesk.session.TradeBrokerGateway
import com.defitracker.app.tradedesk.session.TradeBusy
import com.defitracker.app.tradedesk.session.TradeBusyKeys
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Cancelar y modificar ordenes vivas. Bitunix edita de forma nativa; MEXC y
// BingX no: se cancela, se espera a que desaparezca y se reenvia.
// (V) controller_ordenes.py
class TradeOrdersController(
    private val gateway: TradeBrokerGateway,
    private val scope: () -> CoroutineScope?,
    private val refresh: suspend (String) -> Unit,
    private val status: (String) -> Unit,
    private val error: (String) -> Unit,
    // Rastro en trades.log de lo que se manda. (V) controller_ordenes.py: session.log
    private val log: (String) -> Unit = {},
    // candado de escrituras: un segundo toque no manda otra solicitud
    private val busy: TradeBusy = TradeBusy()
) {

    // Cancelar una orden. La UI ya confirmo.
    fun cancel(order: TradeOpenOrder) {
        busy.ejecutar(scope(), TradeBusyKeys.orden(order)) {
            try {
                gateway.cancelOrders(order.exchange, listOf(order.orderId to order.symbol))
                log("OK  cancelada ${order.symbol} ${order.orderId}")
                status("Orden cancelada · ${order.symbol}")
                refresh(order.exchange)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("ERR cancelar ${order.exchange}: ${e.message ?: "error"}")
                if (e is TradeTransportException) {
                    error(DESCONOCIDO_CANCELAR)
                    refresh(order.exchange)
                } else {
                    error("${order.symbol}: ${e.message ?: "error"}")
                }
            }
        }
    }

    // Cancelar todas las ordenes vivas de los brokers con ordenes.
    fun cancelAll(orders: List<TradeOpenOrder>) {
        busy.ejecutar(scope(), TradeBusyKeys.CANCELAR_TODO) {
            if (orders.isEmpty()) {
                status("Sin ordenes pendientes")
                return@ejecutar
            }
            val fallos = mutableListOf<String>()
            for (broker in orders.map { it.exchange }.distinct()) {
                try {
                    gateway.cancelAllOrders(broker)
                    log("OK  canceladas $broker")
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("ERR cancelar $broker: ${e.message ?: "error"}")
                    if (e is TradeTransportException) {
                        fallos += "$broker: $DESCONOCIDO_CANCELAR"
                    } else {
                        fallos += "$broker: ${e.message ?: "error"}"
                    }
                }
                refresh(broker)
            }
            if (fallos.isEmpty()) {
                status("Canceladas ${orders.size}")
            } else {
                error(fallos.joinToString(" | "))
            }
        }
    }

    // Modificar una orden viva: monto (margen USDT), precio, TP y SL.
    // (V) controller_ordenes.py: modificar
    fun modify(
        order: TradeOpenOrder,
        monto: Double,
        price: Double?,
        tp: Double?,
        sl: Double?
    ) {
        busy.ejecutar(scope(), TradeBusyKeys.orden(order)) {
            if (monto <= 0.0 || price == null || price <= 0.0) {
                error("Datos invalidos: revisa el monto y el precio.")
                return@ejecutar
            }
            val lev = order.leverage.coerceAtLeast(1)
            val notional = monto * lev
            val intent = TradeModifyIntent(
                exchange = order.exchange,
                symbol = order.symbol,
                side = order.side,
                orderId = order.orderId,
                qty = 0.0,
                price = price,
                tp = tp,
                sl = sl,
                notional = notional,
                leverage = lev,
                limit = price
            )
            try {
                if (gateway.nativeModify(order.exchange)) {
                    val qty = gateway.previewSize(order.exchange, order.symbol, notional, price)
                    gateway.modifyNative(intent.copy(qty = qty))
                    log("OK  modificada ${order.symbol} vol=$qty (nativo)")
                    status("Orden modificada · ${order.symbol}")
                } else {
                    gateway.cancelOrders(
                        order.exchange,
                        listOf(order.orderId to order.symbol)
                    )
                    // el cancel es asincrono: se espera a que la orden desaparezca
                    // antes de reenviar, o el broker rechaza el duplicado
                    if (!esperarOrdenFuera(order)) {
                        error(
                            "El broker todavía no canceló la orden anterior. Reintenta en un segundo."
                        )
                        return@ejecutar
                    }
                    gateway.openOrder(
                        TradeOpenIntent(
                            exchange = order.exchange,
                            symbol = order.symbol,
                            side = order.side,
                            notional = notional,
                            leverage = lev,
                            // el editor no cambia el modo de margen de la cuenta
                            openType = 1,
                            tp = tp,
                            sl = sl,
                            price = price,
                            refPrice = price
                        )
                    )
                    status("Orden reenviada · ${order.symbol}")
                    log("OK  modificada ${order.symbol} vol=$notional (cancelar y reenviar)")
                }
                refresh(order.exchange)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("ERR modificar ${order.symbol}: ${e.message ?: "error"}")
                if (e is TradeTransportException) {
                    error(DESCONOCIDO_MODIFICAR)
                    refresh(order.exchange)
                } else {
                    error("${order.symbol}: ${e.message ?: "error"}")
                }
            }
        }
    }

    // Sondea la lista viva (2 s, cada 0,1 s) hasta que la orden desaparezca.
    // (V) controller_ordenes.py: _wait_order_gone
    private suspend fun esperarOrdenFuera(order: TradeOpenOrder): Boolean {
        val fin = System.currentTimeMillis() + 2_000L
        while (System.currentTimeMillis() < fin) {
            val vivas = runCatching { gateway.openOrders(order.exchange) }.getOrDefault(emptyList())
            if (vivas.none { it.orderId == order.orderId }) return true
            delay(100)
        }
        return false
    }

    companion object {
        const val DESCONOCIDO_CANCELAR =
            "No pudimos confirmar si la cancelación llegó al broker. El resultado es desconocido. " +
                "Revisa Órdenes antes de reintentar. No se volverá a enviar automáticamente."

        const val DESCONOCIDO_MODIFICAR =
            "No pudimos confirmar si la orden modificada llegó al broker. El resultado es " +
                "desconocido. Revisa Órdenes antes de reintentar. No se volverá a enviar automáticamente."
    }
}
