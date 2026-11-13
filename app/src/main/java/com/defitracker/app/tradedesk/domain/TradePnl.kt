package com.defitracker.app.tradedesk.domain

// Cuentas del historial, fuera de la vista.
// Una operacion cerrada tiene PnL realizado y una fee ya cobrada (que puede ser un
// rebate, con signo negativo). El neto es la resta, con el mismo criterio para los
// tres brokers: lo que queda en la cuenta despues de la commission.
// (V) pnl.py: neto_operacion
object TradePnl {

    // PnL realizado menos la fee cobrada. Rebate (fee < 0) suma.
    fun netOperation(pnl: Double, fee: Double): Double = pnl - fee
}
