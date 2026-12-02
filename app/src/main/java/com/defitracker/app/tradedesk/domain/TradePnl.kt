package com.defitracker.app.tradedesk.domain

import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.model.TradePosition

// Cuentas del historial, fuera de la vista.
// Una operacion cerrada tiene PnL realizado y una fee ya cobrada (que puede ser un
// rebate, con signo negativo). El neto es la resta, con el mismo criterio para los
// tres brokers: lo que queda en la cuenta despues de la commission.
// (V) pnl.py: neto_operacion
object TradePnl {

    // PnL realizado menos la fee cobrada. Rebate (fee < 0) suma.
    fun netOperation(pnl: Double, fee: Double): Double = pnl - fee

    // PnL flotante bruto en USDT: las posiciones MEXC vienen en contratos.
    fun unrealized(position: TradePosition, price: Double): Double {
        if (!price.isFinite() || price <= 0.0 || position.entryPrice <= 0.0) return 0.0
        val direction = if (position.side.equals("LONG", ignoreCase = true)) 1.0 else -1.0
        return (price - position.entryPrice) * position.qty * position.contractSize * direction
    }

    // Conserva la diferencia que el broker reporta en su mark price (fees/funding
    // y reglas propias) y aplica solo el movimiento nuevo del precio del chart.
    // Recalibra con la diferencia del broker en su mark price (fees/funding y
    // reglas propias) y aplica solo el movimiento posterior del precio visible.
    fun live(position: TradePosition, price: Double): Double {
        val rawAtMark = unrealized(position, position.markPrice)
        val brokerAdjustment = if (position.markPrice > 0.0 && position.pnl.isFinite()) {
            position.pnl - rawAtMark
        } else 0.0
        return unrealized(position, price) + brokerAdjustment
    }

    // Margen inicial con el que el broker calcula el ROI: nocional de entrada entre el
    // apalancamiento. El margen que se agrega a mano para alejar la liquidacion NO entra
    // en esa cuenta (verificado contra Bitunix y BingX: 1.994,22 / 8 = 249,28 y su ROI).
    fun initialMargin(position: TradePosition): Double =
        if (position.leverage > 0) position.notional / position.leverage else 0.0

    // Lo que la app del broker muestra, con su signo. Cada broker firma a su modo:
    // BingX y Bitunix como el income (- = salio la plata, + = entro), verificado
    // en device; MEXC como costo positivo. Guardado todo en convenio de costo
    // para el neto (ver `net`), aca se vuelve al signo del broker para pintar:
    // verde = entro plata, rojo = salio.
    fun visto(exchange: String, costo: Double): Double =
        if (exchange == TradeBrokers.BINGX || exchange == TradeBrokers.BITUNIX) -costo else costo

    // Neto para la vista: PnL menos comision y funding, que es lo que queda en la cuenta.
    // BingX no los manda en la fila de la posicion: su cliente los suma de su endpoint
    // de income, asi los tres brokers entran con el mismo convenio (costo positivo).
    fun net(position: TradePosition, price: Double): Double =
        live(position, price) - position.fee - position.funding

    // ROI en % sobre el margen inicial. null = no hay base: se pinta "(—)", no un
    // numero inventado.
    fun roiPct(position: TradePosition, price: Double): Double? {
        val base = initialMargin(position)
        val pnl = net(position, price)
        return if (base > 0.0 && pnl.isFinite()) pnl / base * 100.0 else null
    }
}
