package com.defitracker.app.tradedesk.domain

import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10

// Formato `%g` como el de Python: el escritorio arma las claves del archivo con
// el, y la app tiene que generar la misma clave para la misma operacion.
object TradeNumbers {

    fun formatG(value: Double, precision: Int = 6): String {
        if (value == 0.0 || !value.isFinite()) return "0"
        val exponent = floor(log10(abs(value))).toInt()
        return if (exponent < -4 || exponent >= precision) {
            String.format(Locale.US, "%.${precision - 1}e", value)
                .replace(Regex("(\\.\\d*?)0+e"), "$1e")
                .replace(Regex("\\.e"), "e")
        } else {
            String.format(Locale.US, "%.${precision}g", value)
                .replace(Regex("(\\.\\d*?)0+$"), "$1")
                .replace(Regex("\\.$"), "")
        }
    }
}
