package com.defitracker.app.tradedesk.domain

import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.model.TradePosition
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow

// Reglas del TP/SL y del break-even, puras y sin red: las usan el dialogo de
// TP/SL, el "poner a BE" masivo y el controller.
// (V) mexc.py: plan_tp_sl, break_even_price, mark_price

// El broker/la regla rechaza el plan: es un rechazo de negocio, no de red.
class TradeRuleError(message: String) : Exception(message)

object TradeTpsl {

    // Resultado de ordenar el TP/SL contra el precio actual.
    data class Plan(val tp: Double?, val sl: Double?, val warnings: List<String>)

    // Lo que deja el break-even: el precio y lo que cubre en USDT (PnL bruto).
    data class BreakEven(val price: Double, val covers: Double)

    // MEXC (y los otros dos, que heredan la misma guarda) solo admiten el TP del
    // lado de la ganancia y el SL del lado de la perdida, medido contra el precio
    // actual. Si el SL cae del lado de la ganancia y no hay TP, se guarda como TP
    // y se avisa (bug 9). Si los dos caen de ese lado, no hay forma de ponerlo.
    // (V) mexc.py: plan_tp_sl
    fun planTpSl(
        long: Boolean,
        price: Double,
        tp: Double?,
        sl: Double?,
        broker: String = "MEXC"
    ): Plan {
        if (price <= 0.0) throw TradeRuleError("Sin precio para validar el TP/SL.")
        val ladoGanancia = if (long) "por encima" else "por debajo"
        val ladoPerdida = if (long) "por debajo" else "por encima"
        val avisos = mutableListOf<String>()
        var take = tp?.takeIf { it > 0.0 }
        var stop = sl?.takeIf { it > 0.0 }

        fun enGanancia(valor: Double): Boolean = if (long) valor > price else valor < price

        if (take != null && !enGanancia(take)) {
            throw TradeRuleError(
                "El take profit (${plain(take)}) tiene que estar $ladoGanancia del " +
                    "precio actual (${plain(price)}): si ya esta alcanzado, $broker lo rechaza."
            )
        }

        if (stop != null && enGanancia(stop)) {
            if (take == null) {
                avisos += "El SL ${plain(stop)} estaba del lado de la ganancia: $broker solo acepta " +
                    "ese nivel como take profit, asi que se guardo como TP " +
                    "(cierra en ${plain(stop)}). La posicion queda SIN stop loss."
                take = stop
                stop = null
            } else {
                throw TradeRuleError(
                    "El TP (${plain(take)}) y el SL (${plain(stop)}) quedan los dos del " +
                        "lado de la ganancia del precio actual (${plain(price)}). $broker solo " +
                        "admite un nivel ahi: deja el SL $ladoPerdida de ${plain(price)}."
                )
            }
        }

        return Plan(take, stop, avisos)
    }

    // Plan contra un precio, o null si hay que confirmarlo con el del broker:
    // (a) la regla lo rechazaria, o (b) el SL pasaria a ser TP, que es una
    // decision que solo se puede tomar con el precio de ahora.
    // (V) controller_tpsl.py: _planar
    fun planar(
        long: Boolean,
        price: Double,
        tp: Double?,
        sl: Double?,
        esBe: Boolean,
        broker: String = "MEXC"
    ): Plan? {
        if (esBe && sl != null) {
            val enGanancia = if (long) sl > price else sl < price
            if (enGanancia) return null
        }
        val plan = try {
            planTpSl(long, price, tp, sl, broker)
        } catch (_: TradeRuleError) {
            return null
        }
        // el SL pasaria a ser TP: eso solo se decide con el precio de ahora
        return plan.takeIf { it.warnings.isEmpty() }
    }

    // Colchon extra sobre el break-even teorico: el SL de BE se ejecuta a
    // mercado, asi que el precio real de salida se corre un poco. 5 pb cubren
    // el deslizamiento tipico sin dejar una ganancia visible. (V) mexc.py
    const val BE_SLIPPAGE_PCT = 0.0005

    // SL que deja la operacion en cero: entrada + comision pagada + funding.
    // La comision de salida se estima con la tasa efectiva que ya se cobro al
    // abrir, aplicada al nocional del break-even (mismo tamaño, casi mismo
    // precio). Al ideal se le suma `slippagePct` del lado de la salida y se
    // redondea HACIA AFUERA del precio: el tick y el deslizamiento nunca dejan
    // perdida. (V) mexc.py: break_even_price
    fun breakEvenPrice(
        position: TradePosition,
        long: Boolean,
        slippagePct: Double = BE_SLIPPAGE_PCT
    ): BreakEven? {
        val entry = position.entryPrice
        val coins = position.qty * position.contractSize
        if (entry <= 0.0 || coins <= 0.0) return null
        val comision = abs(position.fee)
        val funding = abs(position.funding)
        val coste = comision + funding
        val tasa = comision / (coins * entry)
        val paso = 10.0.pow(position.priceScale.coerceAtLeast(0))
        val result = if (long) {
            val ideal = (entry + coste / coins) / (1 - tasa) * (1 + slippagePct)
            val be = ceil(ideal * paso) / paso
            BreakEven(be, coins * (be - entry))
        } else {
            val ideal = (entry - coste / coins) / (1 + tasa) * (1 - slippagePct)
            val be = floor(ideal * paso) / paso
            BreakEven(be, coins * (entry - be))
        }
        return result.takeIf { it.price.isFinite() && it.price > 0.0 }
    }

    // Colchon anti-deslizamiento del break-even por broker. MEXC tiene el
    // deslizamiento mas contenido; Bitunix y BingX son mas anchos en alts, por
    // eso se les sube. `BE_SLIPPAGE_PCT` es el piso para cualquier broker nuevo.
    fun beSlippageFor(broker: String): Double = when (broker) {
        TradeBrokers.MEXC -> 0.0005
        TradeBrokers.BITUNIX -> 0.0008
        TradeBrokers.BINGX -> 0.0008
        else -> BE_SLIPPAGE_PCT
    }

    // Precio de BE que el broker aceptaria ahora, o null si el precio de marca todavia no
    // lo paso (el SL quedaria del lado de la ganancia y el broker lo rechaza). Es la misma
    // guarda que usa el controller, pero sin red ni mensajes: la consulta la UI.
    fun beAvailable(position: TradePosition): BreakEven? {
        val long = position.side == "LONG"
        val be = breakEvenPrice(position, long, beSlippageFor(position.exchange)) ?: return null
        val marca = position.markPrice.takeIf { it > 0.0 } ?: markFromPnl(position, long)
        if (marca <= 0.0) return be
        val pasado = if (long) marca > be.price else marca < be.price
        return be.takeIf { pasado }
    }

    // Precio de marca derivado del PnL: MEXC no lo manda en `open_positions`.
    // (V) mexc.py: mark_price
    fun markFromPnl(position: TradePosition, long: Boolean): Double {
        val coins = position.qty * position.contractSize
        if (coins <= 0.0) return 0.0
        val signo = if (long) 1.0 else -1.0
        return position.entryPrice + (position.pnl / coins) * signo
    }

    // Precio con 2 decimales y separador de miles, para los mensajes de la regla.
    // (V) mexc.py: fmt_plain
    private fun plain(value: Double): String = String.format(Locale.US, "%,.2f", value)
}
