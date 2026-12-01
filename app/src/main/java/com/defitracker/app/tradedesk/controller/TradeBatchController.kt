package com.defitracker.app.tradedesk.controller

import com.defitracker.app.tradedesk.data.broker.TradeBrokerError
import com.defitracker.app.tradedesk.data.broker.TradeTransportException
import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.TradeFormat
import com.defitracker.app.tradedesk.domain.TradeRateGate
import com.defitracker.app.tradedesk.domain.model.CardForm
import com.defitracker.app.tradedesk.domain.model.TradeOpenIntent
import com.defitracker.app.tradedesk.session.TradeBrokerGateway
import com.defitracker.app.tradedesk.session.TradeBusy
import com.defitracker.app.tradedesk.session.TradeBusyKeys
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

// ENVIAR TODAS: una tarjeta por par, brokers en paralelo y, dentro de un broker,
// las tarjetas en serie para respetar su ritmo. Un solo aviso al final, nunca un
// modal por orden. (V) controller_lote.py
class TradeBatchController(
    private val gateway: TradeBrokerGateway,
    private val scope: () -> CoroutineScope?,
    private val refresh: suspend (String) -> Unit,
    private val status: (String) -> Unit,
    private val error: (String) -> Unit,
    // Rastro en trades.log de lo que se manda. (V) controller_lote.py: session.log
    private val log: (String) -> Unit = {},
    // candado de escrituras: un segundo toque no manda el lote otra vez
    private val busy: TradeBusy = TradeBusy()
) {

    // Una tarjeta del lote: su indice fija el orden del resumen.
    data class Item(
        val index: Int,
        val exchange: String,
        val symbol: String,
        val side: String,
        val form: CardForm
    )

    private enum class Estado { ENVIADA, SIMULADA, DESCONOCIDA, FALLIDA }

    private data class Resultado(
        val item: Item,
        val estado: Estado,
        val motivo: String = "",
        val qty: Double = 0.0,
        val precio: Double = 0.0
    )

    fun send(items: List<Item>, dry: Boolean) {
        busy.ejecutar(scope(), TradeBusyKeys.LOTE) {
            if (items.isEmpty()) {
                status("No hay tarjetas con lado elegido.")
                return@ejecutar
            }
            // un broker, un job: dentro van en serie con su propio ritmo
            val resultados = coroutineScope {
                items.groupBy { it.exchange }.map { (broker, grupo) ->
                    async { enviarBroker(broker, grupo, dry) }
                }.awaitAll().flatten()
            }
            val ordenados = resultados.sortedBy { it.item.index }
            val titulo = when {
                dry -> "DRY-RUN: no se envio nada"
                ordenados.any { it.estado == Estado.DESCONOCIDA || it.estado == Estado.FALLIDA } ->
                    "Lote con problemas"
                else -> "Lote enviado"
            }
            val lineas = ordenados.map { linea(it) }
            val texto = (listOf(titulo) + lineas).joinToString("\n")
            if (titulo == "Lote enviado" || dry) status(texto) else error(texto)
            items.map { it.exchange }.distinct().forEach { refresh(it) }
        }
    }

    private suspend fun enviarBroker(
        broker: String,
        items: List<Item>,
        dry: Boolean
    ): List<Resultado> {
        val ritmo = TradeRateGate.forBroker(broker)
        val salida = mutableListOf<Resultado>()
        for (item in items.sortedBy { it.index }) {
            salida += enviarUno(item, dry, ritmo)
        }
        return salida
    }

    private suspend fun enviarUno(
        item: Item,
        dry: Boolean,
        ritmo: TradeRateGate
    ): Resultado {
        val intent = TradeOpenIntent(
            exchange = item.exchange,
            symbol = item.symbol,
            side = item.side,
            notional = item.form.notional,
            leverage = item.form.lev,
            openType = item.form.openType,
            tp = item.form.tp,
            sl = item.form.sl,
            price = item.form.price
        )
        return try {
            asegurarModo(item, dry, ritmo)
            if (dry) {
                val px = item.form.price ?: gateway.price(item.exchange, item.symbol)
                val qty = gateway.previewSize(item.exchange, item.symbol, item.form.notional, px)
                log("OK  DRY-RUN ${item.side} ${item.symbol} ${TradeFormat.qty(qty)} (no enviado)")
                Resultado(item, Estado.SIMULADA, qty = qty, precio = px)
            } else {
                ritmo.await()
                val res = gateway.openOrder(intent)
                log("OK  ${item.side} ${item.symbol} vol=${res.qty} @ ${res.price}")
                Resultado(item, Estado.ENVIADA, qty = res.qty, precio = res.price)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is TradeTransportException && !dry) {
                log("ERR lote ${item.side} ${item.symbol}: resultado desconocido")
                Resultado(item, Estado.DESCONOCIDA, e.message.orEmpty())
            } else {
                log("ERR lote ${item.side} ${item.symbol}: ${e.message ?: "error"}")
                Resultado(item, Estado.FALLIDA, e.message ?: "error")
            }
        }
    }

    // El modo elegido tiene que estar vigente ANTES de abrir: Bitunix y BingX lo
    // guardan en la cuenta y una orden nueva usa el que ya habia. MEXC lo lleva
    // en el openType. Si el cambio falla (posicion u orden abierta), el item se
    // aborta con el error del broker: nunca se abre en el modo equivocado.
    // En DRY-RUN solo se simula, no se toca la cuenta.
    private suspend fun asegurarModo(item: Item, dry: Boolean, ritmo: TradeRateGate) {
        if (item.exchange == TradeBrokers.MEXC) return
        val deseado = item.form.marginMode
        if (dry) {
            log("OK  DRY-RUN modo ${item.exchange} ${item.symbol}: $deseado (no enviado)")
            return
        }
        val vigente = gateway.marginMode(item.exchange, item.symbol)
            ?: throw TradeBrokerError(
                "no se pudo leer el modo de margen; no se abre para no usar el equivocado",
                broker = item.exchange
            )
        if (vigente == deseado) return
        ritmo.await()
        gateway.setMarginMode(item.exchange, item.symbol, deseado)
        log("OK  modo ${item.exchange} ${item.symbol}: $vigente -> $deseado")
    }

    // Una linea por tarjeta, como en el escritorio.
    // (V) controller_lote.py: aviso
    private fun linea(resultado: Resultado): String {
        val simbolo = resultado.item.symbol
        val lado = resultado.item.side
        return when (resultado.estado) {
            Estado.ENVIADA ->
                "✓ $simbolo $lado: enviada (${TradeFormat.qty(resultado.qty)} @ " +
                    "${TradeFormat.price(resultado.precio)})"
            Estado.SIMULADA -> "simulada (no enviada)"
            Estado.DESCONOCIDA ->
                "? $simbolo $lado: estado desconocido, revisa Posiciones y Órdenes antes de reintentar"
            Estado.FALLIDA -> "✗ $simbolo $lado: ${resultado.motivo}"
        }
    }

    companion object {
        // El aviso de la confirmacion: una fila por tarjeta.
        fun filas(items: List<Item>): List<Pair<String, String>> = items.map {
            "${it.symbol} · ${it.side}" to "${TradeFormat.usdt(it.form.size)} USDT"
        }
    }
}
