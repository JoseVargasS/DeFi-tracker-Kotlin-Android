package com.defitracker.app.tradedesk.controller

import com.defitracker.app.tradedesk.data.broker.TradeTransportException
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeFormat
import com.defitracker.app.tradedesk.domain.TradeForms
import com.defitracker.app.tradedesk.domain.TradeRateGate
import com.defitracker.app.tradedesk.domain.TradeSymbols
import com.defitracker.app.tradedesk.domain.model.CardForm
import com.defitracker.app.tradedesk.domain.model.TradeCloseIntent
import com.defitracker.app.tradedesk.domain.model.TradeOpenIntent
import com.defitracker.app.tradedesk.domain.model.TradePosition
import com.defitracker.app.tradedesk.session.TradeBrokerGateway
import com.defitracker.app.tradedesk.session.TradeBusy
import com.defitracker.app.tradedesk.session.TradeBusyKeys
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Casos de uso de escritura: abrir, cerrar una, cerrar las marcadas y cerrar
// todo. La UI solo confirma; aqui se decide que se envia.
//
// Regla dura: un fallo de transporte es de resultado **desconocido**: la orden
// puede haber llegado, asi que nunca se reenvia sola.
// (V) controller.py: abrir, cerrar, cerrar_seleccionadas, cerrar_todo
class TradeController(
    private val gateway: TradeBrokerGateway,
    // El scope vive y muere con la sesion: si no hay, no se envia nada.
    private val scope: () -> CoroutineScope?,
    // Relee posiciones y ordenes del broker (una orden en vivo no abre posicion).
    private val refresh: suspend (String) -> Unit,
    // Las posiciones que el poller ya tenia: sirven para saber que se esperaba
    // cerrar y comprobar despues que no quedo ninguna (V) ultimas_posiciones
    private val snapshots: (String) -> List<TradePosition> = { emptyList() },
    private val status: (String) -> Unit,
    private val error: (String) -> Unit,
    // Cuanto se espera a que el broker deje de listar lo cerrado. En las
    // pruebas va en 0: la espera es del broker, no de la logica.
    private val cierreEsperaMs: Long = CIERRE_ESPERA_MS,
    private val cierreSondeoMs: Long = CIERRE_SONDEO_MS,
    // Rastro en trades.log de lo que se manda. (V) controller.py: session.log
    private val log: (String) -> Unit = {},
    // candado de escrituras: un segundo toque no manda otra solicitud
    private val busy: TradeBusy = TradeBusy()
) {

    // Resultado desconocido: se consulta al broker sin reenviar nada.
    private val verificar = TradeVerification(gateway, scope, status, error, log)

    // Abrir a mercado o limite. Con DRY-RUN solo se calcula y se avisa.
    fun open(
        exchange: String,
        symbol: String,
        form: CardForm,
        side: String,
        dry: Boolean,
        refPrice: Double
    ) {
        busy.ejecutar(scope(), TradeBusyKeys.apertura(exchange, symbol)) {
            // lo que habia antes: sirve para verificar si la escritura llego
            val antes = snapshots(exchange)
            val intent = TradeOpenIntent(
                exchange = exchange,
                symbol = symbol,
                side = side,
                notional = form.notional,
                leverage = form.lev,
                openType = form.openType,
                tp = form.tp,
                sl = form.sl,
                price = form.price,
                refPrice = refPrice
            )
            try {
                if (dry) {
                    val px = precio(intent)
                    val preview = gateway.previewSize(exchange, symbol, form.notional, px)
                    val mensaje = "DRY-RUN $side ${TradeFormat.qty(preview)} ${unidad(exchange, symbol)} " +
                        "@ ${TradeFormat.price(px)} (no enviado)"
                    // el escritorio tambien deja rastro de la simulacion
                    log("OK  $mensaje")
                    status(mensaje)
                    return@ejecutar
                }
                val resultado = gateway.openOrder(intent)
                val mensaje = "$side enviado: ${TradeFormat.qty(resultado.qty)} ${unidad(exchange, symbol)} " +
                    "@ ${TradeFormat.price(resultado.price)} · id ${resultado.orderId}"
                log("OK  $mensaje")
                status(mensaje)
                refresh(exchange)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("ERR $side $symbol: ${e.message ?: "error"}")
                if (esIncierto(e)) {
                    error(DESCONOCIDO_ABRIR)
                    refresh(exchange)
                    verificar.verify("la apertura") { chequeoApertura(intent, antes) }
                } else {
                    error("Orden rechazada: ${e.message ?: "error"}")
                }
            }
        }
    }

    // Cerrar una posicion de la fila, con ese porcentaje.
    fun close(position: TradePosition, pct: Double, price: Double?, dry: Boolean) {
        busy.ejecutar(scope(), TradeBusyKeys.fila(position)) {
            if (dry) {
                status("DRY-RUN: no se cerro ${position.symbol}")
                return@ejecutar
            }
            // el paso del cierre parcial va en la posicion (1 contrato en MEXC,
            // el qtyStep del par en los otros dos)
            val vol = TradeForms.closeVolume(position.qty, pct, position.qtyStep)
            if (vol <= 0.0) {
                error(
                    "Cantidad invalida: ese ${pct.toInt()}% deja 0 ${unidad(position.exchange, position.symbol)}: " +
                        "la posicion tiene ${TradeFormat.qty(position.qty)}. Sube el porcentaje."
                )
                return@ejecutar
            }
            val intent = TradeCloseIntent(
                exchange = position.exchange,
                symbol = position.symbol,
                positionId = position.positionId,
                side = position.side,
                qty = vol,
                holdQty = position.qty,
                openType = if (position.marginMode == "Aislado") 1 else 2,
                price = price,
                refPrice = position.markPrice
            )
            // rastro de lo que se manda: asi un parcial que "no hace nada" se
            // puede seguir despues (V) controller.py: cerrar
            log("cierre ${position.symbol} ${pct.toInt()}% vol=$vol (${position.exchange})")
            val antes = snapshots(position.exchange)
            try {
                gateway.closeOrder(intent)
                log("OK  cerrada ${position.symbol} vol=$vol" + if (price != null) " limite $price" else "")
                status("Cerradas 1")
                refresh(position.exchange)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("ERR cerrar ${position.symbol}: ${e.message ?: "error"}")
                if (esIncierto(e)) {
                    error(DESCONOCIDO_CERRAR)
                    refresh(position.exchange)
                    verificar.verify("el cierre") { chequeoClose(position, vol, antes) }
                } else {
                    error("${position.symbol}: ${e.message ?: "error"}")
                }
            }
        }
    }

    // Cerrar las posiciones marcadas: cada una a mercado y por su volumen total.
    // Un job por broker: los brokers salen en paralelo y dentro de cada uno van en
    // fila con su propio ritmo. En fila entre brokers se pagaban los dos tiempos de
    // red uno detras del otro, y cerrar dos exchanges tiene que ser inmediato.
    fun closeSelected(positions: List<TradePosition>, dry: Boolean) {
        busy.ejecutar(scope(), TradeBusyKeys.CERRAR_MARCADAS) {
            if (positions.isEmpty()) {
                status("Marca al menos una posicion con el checkbox.")
                return@ejecutar
            }
            if (dry) {
                status("DRY-RUN: no se cerro ${positions.size} posicion(es)")
                return@ejecutar
            }
            val resultados = coroutineScope {
                positions.groupBy { it.exchange }.map { (broker, grupo) ->
                    async { cerrarBroker(broker, grupo) }
                }.awaitAll().flatten()
            }
            val cerradas = resultados.count { it.cerrada }
            val fallos = resultados.mapNotNull { it.fallo }
            status("Cerradas $cerradas" + if (fallos.isEmpty()) "" else " · fallaron ${fallos.size}")
            if (fallos.isNotEmpty()) error(fallos.joinToString(" | "))
            positions.map { it.exchange }.distinct().forEach { refresh(it) }
        }
    }

    private data class CierreRow(val cerrada: Boolean = false, val fallo: String? = null)

    private suspend fun cerrarBroker(broker: String, grupo: List<TradePosition>): List<CierreRow> {
        val ritmo = TradeRateGate.forBroker(broker)
        return grupo.map { posicion ->
            val intent = TradeCloseIntent(
                exchange = posicion.exchange,
                symbol = posicion.symbol,
                positionId = posicion.positionId,
                side = posicion.side,
                qty = 0.0,
                holdQty = posicion.qty,
                openType = if (posicion.marginMode == "Aislado") 1 else 2,
                price = null,
                refPrice = posicion.markPrice
            )
            try {
                ritmo.await()
                gateway.closeOrder(intent)
                log("OK  cerrada ${posicion.symbol} vol=${posicion.qty}")
                CierreRow(cerrada = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("ERR cerrar ${posicion.symbol}: ${e.message ?: "error"}")
                if (esIncierto(e)) {
                    // resultado desconocido: se consulta, nunca se reenvia
                    refresh(posicion.exchange)
                    CierreRow(fallo = "${posicion.symbol}: $DESCONOCIDO_CERRAR")
                } else {
                    CierreRow(fallo = "${posicion.symbol}: ${e.message ?: "error"}")
                }
            }
        }
    }

    // Revertir una posicion: cerrar y abrir la contraria. Pide confirmacion en
    // la UI y se bloquea con DRY-RUN. (V) controller.py: reverse
    fun reverse(position: TradePosition, dry: Boolean) {
        busy.ejecutar(scope(), TradeBusyKeys.fila(position)) {
            if (dry) {
                status("DRY-RUN: no se revirtio ${position.symbol}")
                return@ejecutar
            }
            val antesReverse = snapshots(position.exchange)
            try {
                gateway.reverse(position)
                log("OK  reverse ${position.symbol} vol=${position.qty}")
                status("Revertida ${position.symbol}")
                refresh(position.exchange)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log("ERR reverse ${position.symbol}: ${e.message ?: "error"}")
                if (esIncierto(e)) {
                    error(DESCONOCIDO_REVERSE)
                    refresh(position.exchange)
                    verificar.verify("el reverse") { chequeoReverse(position, antesReverse) }
                } else {
                    error("Error reverse: ${e.message ?: "error"}")
                }
            }
        }
    }

    // Cerrar todas las posiciones de los tres brokers. Al final se relee cada
    // broker un rato: el cierre es asincrono y "respondio OK" no es "cerro".
    // (V) controller.py: cerrar_todo + _quedan_abiertas
    fun closeAll(dry: Boolean) {
        busy.ejecutar(scope(), TradeBusyKeys.CERRAR_TODO) {
            if (dry) {
                status("DRY-RUN: no se cerro nada")
                return@ejecutar
            }
            val brokers = TradeBrokers.ALL.filter { gateway.connected(it) }
            if (brokers.isEmpty()) {
                status("No hay brokers con claves: no se cerro nada")
                return@ejecutar
            }
            val fallos = mutableListOf<String>()
            for (broker in brokers) {
                // lo que el poller tenia antes: lo que se esperaba cerrar
                val antes = snapshots(broker)
                try {
                    val fallosBroker = gateway.closeAll(broker)
                    if (fallosBroker.isNotEmpty()) {
                        // algun cierre fallo: como el escritorio, no se da por
                        // cerrado el broker y no se comprueba el resto
                        fallos += fallosBroker
                        log("ERR close_all $broker: ${fallosBroker.joinToString(" | ")}")
                    } else {
                        when (val sobran = quedanAbiertas(broker, antes)) {
                            null -> {
                                fallos += "$broker: no se pudo comprobar el cierre"
                                log("ERR close_all $broker: no se pudo comprobar")
                            }
                            else -> if (sobran.isNotEmpty()) {
                                fallos += "$broker: sigue abierto ${sobran.sorted().joinToString(", ")}"
                                log("ERR close_all $broker: quedan ${sobran.sorted().joinToString(", ")}")
                            } else {
                                log("OK  close_all $broker")
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    log("ERR close_all $broker: ${e.message ?: "error"}")
                    if (esIncierto(e)) {
                        fallos += "$broker: $DESCONOCIDO_CERRAR"
                        // resultado desconocido: se consulta sin reenviar
                        verificar.verify("el cierre total en $broker") {
                            chequeoCloseAll(broker, antes)
                        }
                    } else {
                        fallos += "$broker: ${e.message ?: "error"}"
                    }
                }
                refresh(broker)
            }
            if (fallos.isEmpty()) {
                status("Todas las posiciones cerradas")
            } else {
                error(fallos.joinToString(" | "))
            }
        }
    }

    // Símbolos del broker que siguen abiertos tras cerrar; `null` si no se pudo
    // consultar. Sondea cada 0,4 s durante CIERRE_ESPERA_MS.
    private suspend fun quedanAbiertas(
        exchange: String,
        antes: List<TradePosition>
    ): Set<String>? {
        val esperadas = antes.map { TradeSymbols.canonical(it.symbol) }.toSet()
        val fin = System.currentTimeMillis() + cierreEsperaMs
        while (true) {
            val abiertas = try {
                gateway.positions(exchange).associateBy { TradeSymbols.canonical(it.symbol) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return null
            }
            val sobran =
                if (esperadas.isEmpty()) abiertas.keys else abiertas.keys intersect esperadas
            if (sobran.isEmpty() || System.currentTimeMillis() >= fin) {
                return sobran.map { abiertas[it]?.symbol ?: it }.toSet()
            }
            delay(cierreSondeoMs)
        }
    }

    // El precio que se usa para calcular el tamaño: el limite si hay, si no
    // el que la app ya tenia y, si ese caduco, uno fresco del broker (como el
    // `mx.price(symbol)` del escritorio). Nunca se calcula con precio 0.
    private suspend fun precio(intent: TradeOpenIntent): Double {
        intent.price?.takeIf { it > 0.0 }?.let { return it }
        if (intent.refPrice > 0.0) return intent.refPrice
        return gateway.price(intent.exchange, intent.symbol)
    }

    // "contratos" en MEXC, la moneda base en los otros dos.
    private fun unidad(exchange: String, symbol: String): String {
        if (exchange == TradeBrokers.MEXC) return "contratos"
        val canonico = TradeSymbols.canonical(symbol)
        return if (canonico.endsWith("USDT")) canonico.dropLast(4) else canonico
    }

    // Un fallo de transporte deja el resultado desconocido: no se reenvia.
    private fun esIncierto(e: Exception): Boolean = e is TradeTransportException

    // ------------------------------------------------------- verificacion (M4)
    // Predicados de solo lectura: ¿la escritura llego al broker?
    // (V) controller_verificacion.py: predicados por accion

    // Abrir: subio el volumen de ese lado o hay una orden nueva de ese lado.
    private suspend fun chequeoApertura(
        intent: TradeOpenIntent,
        antes: List<TradePosition>
    ): Boolean? {
        val objetivo = TradeSymbols.canonical(intent.symbol)
        return try {
            val qtyAntes = antes
                .filter { TradeSymbols.canonical(it.symbol) == objetivo && it.side == intent.side }
                .sumOf { it.qty }
            val posiciones = gateway.positions(intent.exchange)
            val qtyAhora = posiciones
                .filter { TradeSymbols.canonical(it.symbol) == objetivo && it.side == intent.side }
                .sumOf { it.qty }
            val ordenNueva = gateway.openOrders(intent.exchange).any {
                TradeSymbols.canonical(it.symbol) == objetivo && it.side == intent.side
            }
            qtyAhora > qtyAntes + 1e-12 || ordenNueva
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    // Cierre total: no quedo ninguna de las posiciones que habia antes.
    private suspend fun chequeoCloseAll(
        exchange: String,
        antes: List<TradePosition>
    ): Boolean? {
        val esperadas = antes.map { TradeSymbols.canonical(it.symbol) }.toSet()
        return try {
            val actuales = gateway.positions(exchange)
                .map { TradeSymbols.canonical(it.symbol) }
                .toSet()
            val quedan = if (esperadas.isEmpty()) actuales else actuales intersect esperadas
            quedan.isEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    // Cerrar: el volumen de ese lado bajo lo pedido.
    private suspend fun chequeoClose(
        position: TradePosition,
        vol: Double,
        antes: List<TradePosition>
    ): Boolean? {
        val objetivo = TradeSymbols.canonical(position.symbol)
        return try {
            val qtyAntes = antes
                .filter { TradeSymbols.canonical(it.symbol) == objetivo && it.side == position.side }
                .sumOf { it.qty }
            val tolerancia = maxOf(1e-12, qtyAntes * 1e-8)
            val objetivoQty = maxOf(0.0, qtyAntes - vol)
            val ahora = gateway.positions(position.exchange)
                .filter { TradeSymbols.canonical(it.symbol) == objetivo && it.side == position.side }
                .sumOf { it.qty }
            ahora <= objetivoQty + tolerancia
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    // Reverse: el lado original quedo en cero y el contrario subio.
    private suspend fun chequeoReverse(
        position: TradePosition,
        antes: List<TradePosition>
    ): Boolean? {
        val objetivo = TradeSymbols.canonical(position.symbol)
        val contrario = if (position.side == "LONG") "SHORT" else "LONG"
        return try {
            val mismoAntes = antes
                .filter { TradeSymbols.canonical(it.symbol) == objetivo && it.side == position.side }
                .sumOf { it.qty }
            val contrarioAntes = antes
                .filter { TradeSymbols.canonical(it.symbol) == objetivo && it.side == contrario }
                .sumOf { it.qty }
            val tolerancia = maxOf(1e-12, mismoAntes * 1e-8)
            val posiciones = gateway.positions(position.exchange)
            val mismoAhora = posiciones
                .filter { TradeSymbols.canonical(it.symbol) == objetivo && it.side == position.side }
                .sumOf { it.qty }
            val contrarioAhora = posiciones
                .filter { TradeSymbols.canonical(it.symbol) == objetivo && it.side == contrario }
                .sumOf { it.qty }
            mismoAhora <= tolerancia && contrarioAhora > contrarioAntes + tolerancia
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        // Lo que se espera a que el broker deje de listar una posicion recien
        // cerrada. (V) controller.py: CIERRE_ESPERA
        const val CIERRE_ESPERA_MS = 4_000L
        const val CIERRE_SONDEO_MS = 400L

        const val DESCONOCIDO_ABRIR =
            "No pudimos confirmar si la solicitud llegó al broker. El resultado es " +
                "desconocido. Revisa Posiciones y Órdenes antes de volver a intentarlo. " +
                "No se volverá a enviar automáticamente."

        const val DESCONOCIDO_CERRAR =
            "No pudimos confirmar si el cierre llegó al broker. El resultado es " +
                "desconocido. Revisa Posiciones y Órdenes antes de reintentar. " +
                "No se volverá a enviar automáticamente."

        const val DESCONOCIDO_REVERSE =
            "No pudimos confirmar si el reverse llegó al broker. El resultado es " +
                "desconocido. Revisa Posiciones y Órdenes antes de reintentar. " +
                "No se volverá a enviar automáticamente."
    }
}
