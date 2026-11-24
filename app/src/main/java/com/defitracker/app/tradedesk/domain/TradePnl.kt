package com.defitracker.app.tradedesk.domain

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
}
