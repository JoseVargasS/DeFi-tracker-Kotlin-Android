package com.defitracker.app.tradedesk.controller

import com.defitracker.app.tradedesk.data.broker.TradeBrokerError
import com.defitracker.app.tradedesk.data.broker.TradeTransportException
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeFormat
import com.defitracker.app.tradedesk.domain.TradeSymbols
import com.defitracker.app.tradedesk.domain.TradeTpsl
import com.defitracker.app.tradedesk.domain.model.TradeMarginIntent
import com.defitracker.app.tradedesk.domain.model.TradePosition
import com.defitracker.app.tradedesk.domain.model.TradeStop
import com.defitracker.app.tradedesk.domain.model.TradeTpslIntent
import com.defitracker.app.tradedesk.session.TradeBrokerGateway
import com.defitracker.app.tradedesk.session.TradeBusy
import com.defitracker.app.tradedesk.session.TradeBusyKeys
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.pow

// TP/SL, break-even y margen. Es gestion de riesgo: pasa con DRY-RUN activo.
// (V) controller_tpsl.py
class TradeTpslController(
    private val gateway: TradeBrokerGateway,
    private val scope: () -> CoroutineScope?,
    private val refresh: suspend (String) -> Unit,
    // precio que la app ya tiene (el de la tarjeta): ahorra el ticker extra
    private val refPrice: (String, String) -> Double?,
    private val status: (String) -> Unit,
    private val error: (String) -> Unit,
    // Rastro en trades.log de lo que se manda. (V) controller_tpsl.py: session.log
    private val log: (String) -> Unit = {},
    // candado de escrituras: un segundo toque no manda otra solicitud
    private val busy: TradeBusy = TradeBusy()
) {

    // Resultado desconocido: se consulta al broker sin reenviar nada.
    private val verificar = TradeVerification(gateway, scope, status, error, log)

    // Poner (o borrar) el TP/SL de una posicion.
    // `esBe` = el SL salio del boton Break-even: ahi el precio no puede haberlo
    // dejado del lado de la ganancia.
    fun apply(position: TradePosition, tp: Double?, sl: Double?, esBe: Boolean = false) {
        busy.ejecutar(scope(), TradeBusyKeys.fila(position)) {
            try {
                // el boton queda apagado mientras viaja: la barra dice que esta pasando
                status(
                    if (esBe) "Poniendo a BE · ${position.symbol}…"
                    else "Actualizando TP/SL · ${position.symbol}…"
                )
                val avisos = aplicar(position, tp, sl, esBe)
                log("OK  tpsl ${position.symbol} tp=$tp sl=$sl (${position.exchange})")
                status("TP/SL actualizado · ${position.symbol}")
                avisos.forEach { status(it) }
                refresh(position.exchange)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("ERR tpsl ${position.symbol}: ${e.message ?: "error"}")
                if (e is TradeTransportException) {
                    error(DESCONOCIDO_TPSL)
                    refresh(position.exchange)
                    verificar.verify("el TP/SL") { chequeoTpsl(position, tp, sl) }
                } else {
                    error("TP/SL ${position.symbol}: ${e.message ?: "error"}")
                }
            }
        }
    }

    // Poner el SL donde la operacion queda en cero (cubre entrada, salida y funding).
    fun breakEven(position: TradePosition) {
        val long = position.side == "LONG"
        val be = TradeTpsl.breakEvenPrice(position, long, TradeTpsl.beSlippageFor(position.exchange))
        if (be == null) {
            error("No se pudo calcular el break-even de ${position.symbol}.")
            return
        }
        // el precio de marca tiene que haber pasado el BE: si no, el SL quedaria
        // del lado de la ganancia y el broker lo rechaza
        val marca = position.markPrice.takeIf { it > 0.0 } ?: TradeTpsl.markFromPnl(position, long)
        val pasado = if (long) marca > be.price else marca < be.price
        if (marca > 0.0 && !pasado) {
            error(
                "El precio (${TradeFormat.price(marca)}) todavia no paso el break-even " +
                    "(${TradeFormat.priceExact(be.price, position.priceScale)})."
            )
            return
        }
        apply(position, null, be.price, esBe = true)
    }

    // Poner a BE todas las marcadas: un solo resumen al final, como el lote.
    fun breakEvenAll(positions: List<TradePosition>) {
        busy.ejecutar(scope(), TradeBusyKeys.BE_TODAS) {
            if (positions.isEmpty()) {
                status("Marca al menos una posicion con el checkbox.")
                return@ejecutar
            }
            var aplicados = 0
            val fallos = mutableListOf<String>()
            for (posicion in positions) {
                val long = posicion.side == "LONG"
                val be = TradeTpsl.breakEvenPrice(posicion, long, TradeTpsl.beSlippageFor(posicion.exchange))
                if (be == null) {
                    fallos += "${posicion.symbol}: no se pudo calcular el BE"
                    continue
                }
                val marca = posicion.markPrice.takeIf { it > 0.0 }
                    ?: TradeTpsl.markFromPnl(posicion, long)
                val pasado = if (long) marca > be.price else marca < be.price
                if (marca > 0.0 && !pasado) {
                    fallos += "${posicion.symbol}: el precio no paso el BE"
                    continue
                }
                try {
                    aplicar(posicion, null, be.price, esBe = true)
                    aplicados++
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (e is TradeTransportException) {
                        fallos += "${posicion.symbol}: $DESCONOCIDO_TPSL"
                    } else {
                        fallos += "${posicion.symbol}: ${e.message ?: "error"}"
                    }
                }
            }
            status(
                "BE aplicado en $aplicados" +
                    if (fallos.isEmpty()) "" else " · ${fallos.size} con problemas"
            )
            log(
                "${if (fallos.isEmpty()) "OK  " else "ERR "}be $aplicados/${positions.size} " +
                    "(${fallos.size} fallos)"
            )
            if (fallos.isNotEmpty()) error(fallos.joinToString(" | "))
            positions.map { it.exchange }.distinct().forEach { refresh(it) }
        }
    }

    // Anadir o quitar margen. Pasa con DRY-RUN (gestion de riesgo).
    fun margin(position: TradePosition, amount: Double, add: Boolean) {
        busy.ejecutar(scope(), TradeBusyKeys.fila(position)) {
            if (amount <= 0.0) {
                error("Escribe un monto en USDT mayor que cero.")
                return@ejecutar
            }
            status("Cambiando margen · ${position.symbol}…")
            try {
                gateway.changeMargin(
                    TradeMarginIntent(
                        exchange = position.exchange,
                        symbol = position.symbol,
                        positionId = position.positionId,
                        side = position.side,
                        amount = amount,
                        add = add
                    )
                )
                status("Margen ${if (add) "añadido" else "quitado"} · ${position.symbol}")
                log("OK  margen ${if (add) "+" else "-"}$amount ${position.symbol}")
                refresh(position.exchange)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("ERR margen ${position.symbol}: ${e.message ?: "error"}")
                if (e is TradeTransportException) {
                    error(DESCONOCIDO_MARGEN)
                    refresh(position.exchange)
                } else {
                    error("Margen ${position.symbol}: ${e.message ?: "error"}")
                }
            }
        }
    }

    // ---------------------------------------------------------------- interno
    // Arma el plan contra el precio de la app y, si con ese precio algo no
    // cuadra, contra el del broker: un precio viejo no puede decidir donde va
    // el stop loss. (V) controller_tpsl.py: _plan_tpsl
    private suspend fun aplicar(
        position: TradePosition,
        tp: Double?,
        sl: Double?,
        esBe: Boolean
    ): List<String> {
        val long = position.side == "LONG"
        val exchange = position.exchange
        val broker = TradeBrokers.title(exchange)
        val escala = position.priceScale
        val ref = refPrice(exchange, position.symbol)?.takeIf { it > 0.0 }
        val plan: TradeTpsl.Plan = when {
            ref != null -> TradeTpsl.planar(long, ref, tp, sl, esBe, broker)
                ?: correrContraBroker(position, tp, sl, esBe, broker)
            else -> correrContraBroker(position, tp, sl, esBe, broker)
        }

        // cancelar los stops viejos: en MEXC/Bitunix viven aparte y un id viejo
        // deja duplicados; BingX los cancela dentro de `placeTpsl`
        if (exchange != TradeBrokers.BINGX) {
            val previos = stopsDe(position)
            for (stop in previos) {
                if (stop.id.isEmpty()) continue
                try {
                    gateway.cancelStop(exchange, stop.id, position.symbol)
                } catch (e: TradeBrokerError) {
                    // MEXC 5002: el stop ya no existe (se ejecuto o se esta cancelando)
                    if (e.code != 5002) throw e
                }
            }
            // el cancel de Bitunix no avisa como el 5004 de MEXC: se espera
            if (previos.isNotEmpty() && exchange != TradeBrokers.MEXC &&
                !esperarStopsFuera(position)
            ) {
                throw IllegalStateException(
                    "El broker todavía está cancelando la orden anterior. Reintenta en un segundo."
                )
            }
        }

        when {
            plan.tp != null || plan.sl != null -> colocar(position, plan, escala)
            // borrar el TP/SL: en BingX las condicionales las quita `tpsl_place`
            exchange == TradeBrokers.BINGX -> gateway.placeTpsl(
                TradeTpslIntent(
                    exchange = exchange,
                    symbol = position.symbol,
                    positionId = position.positionId,
                    side = position.side,
                    qty = position.qty
                )
            )
        }
        return plan.warnings
    }

    private suspend fun correrContraBroker(
        position: TradePosition,
        tp: Double?,
        sl: Double?,
        esBe: Boolean,
        broker: String
    ): TradeTpsl.Plan {
        val precio = gateway.price(position.exchange, position.symbol)
        val plan = TradeTpsl.planar(position.side == "LONG", precio, tp, sl, esBe, broker)
        if (plan != null) return plan
        if (esBe && sl != null) {
            val long = position.side == "LONG"
            if (if (long) sl > precio else sl < precio) {
                // sin esta guarda planTpSl lo guardaria como TP
                throw IllegalStateException(
                    "El precio se movio y el break-even ya no cubre las comisiones. Reintenta."
                )
            }
        }
        // el broker tampoco lo acepta: se explica con su precio
        return TradeTpsl.planTpSl(position.side == "LONG", precio, tp, sl, broker)
    }

    // Coloca el TP/SL. Si MEXC todavia cuenta el stop cancelado (5004) se
    // reintenta: el cancel es asincrono y sondear gastaba mas.
    // (V) controller_tpsl.py: _colocar_tpsl
    private suspend fun colocar(position: TradePosition, plan: TradeTpsl.Plan, escala: Int) {
        val intent = TradeTpslIntent(
            exchange = position.exchange,
            symbol = position.symbol,
            positionId = position.positionId,
            side = position.side,
            qty = position.qty,
            tp = plan.tp?.let { redondear(it, escala) },
            sl = plan.sl?.let { redondear(it, escala) }
        )
        var ultimo: Exception? = null
        repeat(4) { intento ->
            try {
                gateway.placeTpsl(intent)
                return
            } catch (e: TradeBrokerError) {
                ultimo = e
                if (e.code != 5004 || intento == 3) throw e
                delay(400)
            }
        }
        ultimo?.let { throw it }
    }

    // Verificacion de solo lectura: los stops que se leen del broker coinciden
    // con lo pedido, con la tolerancia de un tick del par.
    // (V) controller_verificacion.py: predicado de tpsl
    private suspend fun chequeoTpsl(
        position: TradePosition,
        tp: Double?,
        sl: Double?
    ): Boolean? {
        return try {
            val stops = stopsDe(position)
            val tolerancia = 10.0.pow(-position.priceScale.coerceAtLeast(0))
            val actualTp = stops.map { it.tp }.firstOrNull { it > 0.0 } ?: 0.0
            val actualSl = stops.map { it.sl }.firstOrNull { it > 0.0 } ?: 0.0
            abs(actualTp - (tp ?: 0.0)) <= tolerancia && abs(actualSl - (sl ?: 0.0)) <= tolerancia
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    private suspend fun stopsDe(position: TradePosition): List<TradeStop> {        val objetivo = TradeSymbols.canonical(position.symbol)
        // el cruce es por positionId cuando el broker lo manda (MEXC) y por par
        // cuando no (Bitunix junta por simbolo, BingX ni lo trae)
        return runCatching { gateway.stops(position.exchange) }.getOrDefault(emptyList())
            .filter { stop ->
                stop.positionId.isNotEmpty() && stop.positionId == position.positionId ||
                    TradeSymbols.canonical(stop.symbol) == objetivo
            }
    }

    private suspend fun esperarStopsFuera(position: TradePosition): Boolean {
        val fin = System.currentTimeMillis() + 4_000L
        while (System.currentTimeMillis() < fin) {
            if (stopsDe(position).isEmpty()) return true
            delay(250)
        }
        return false
    }

    private fun redondear(valor: Double, escala: Int): Double {
        val paso = 10.0.pow(escala)
        return kotlin.math.round(valor * paso) / paso
    }

    companion object {
        const val DESCONOCIDO_TPSL =
            "No pudimos confirmar si el TP/SL llegó al broker. El resultado es desconocido. " +
                "Revisa Posiciones y Órdenes antes de reintentar. No se volverá a enviar automáticamente."

        const val DESCONOCIDO_MARGEN =
            "No pudimos confirmar si el cambio de margen llegó al broker. El resultado es " +
                "desconocido. Revisa Posiciones antes de reintentar. No se volverá a enviar automáticamente."
    }
}
