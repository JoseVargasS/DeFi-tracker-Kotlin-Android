package com.defitracker.app.tradedesk.domain

import java.util.Locale
import kotlin.math.abs

// Formatos numericos de la mesa: una sola fuente de verdad para lo que se pinta.
// (V) theme.py: fmt_price, fmt_price_exact, fmt_pnl, fmt_usdt, fmt_fee,
// fmt_share, fmt_qty, fmt_pct
object TradeFormat {

    private fun safe(value: Double): Double = if (value.isFinite()) value else 0.0

    // precio por magnitud: 78,632.6 · 999.50 · 0.07745
    fun price(value: Double): String {
        val v = safe(value)
        val a = abs(v)
        return when {
            a >= 1000 -> String.format(Locale.US, "%,.1f", v)
            a >= 1 -> String.format(Locale.US, "%,.2f", v)
            a >= 0.01 -> String.format(Locale.US, "%.5f", v)
            a >= 0.0001 -> String.format(Locale.US, "%.6f", v)
            else -> String.format(Locale.US, "%.8f", v)
        }
    }

    // precio con los decimales del contrato: lo que se ve es lo que se envia
    fun priceExact(value: Double, scale: Int): String =
        String.format(Locale.US, "%,.${maxOf(0, scale)}f", safe(value))

    // pnl con signo y 4 decimales: +12.4021
    fun pnl(value: Double): String = String.format(Locale.US, "%+,.4f", safe(value))

    fun fee(value: Double): String = String.format(Locale.US, "%.4f", safe(value))

    // fee/funding con el signo del broker: + entro plata, - salio. Se pinta con
    // color por signo, igual que el PnL.
    fun feeSigned(value: Double): String = String.format(Locale.US, "%+,.4f", safe(value))

    fun usdt(value: Double, sign: Boolean = false): String =
        if (sign) String.format(Locale.US, "%+,.2f", safe(value))
        else String.format(Locale.US, "%,.2f", safe(value))

    // parte de un total, sin signo y a 2 decimales: 0.20%
    fun share(value: Double): String {
        val v = abs(safe(value))
        return if (v > 0.0 && v < 0.01) "<0.01%" else String.format(Locale.US, "%.2f%%", v)
    }

    // cantidad: enteros con separador, decimales sin ceros de cola
    fun qty(value: Double): String {
        val v = safe(value)
        if (v == Math.floor(v) && abs(v) <= 9.007199254740992E15) {
            return String.format(Locale.US, "%,d", v.toLong())
        }
        return String.format(Locale.US, "%,.4f", v).trimEnd('0').trimEnd('.')
    }

    fun pct(value: Double): String = String.format(Locale.US, "%+.2f%%", safe(value))
}
