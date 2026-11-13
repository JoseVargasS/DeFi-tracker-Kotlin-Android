package com.defitracker.app.tradedesk.domain

import com.defitracker.app.tradedesk.domain.model.CardForm
import com.defitracker.app.tradedesk.domain.model.MarketContract
import com.defitracker.app.tradedesk.domain.model.OrderLimits
import com.defitracker.app.tradedesk.domain.model.OrderValues
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.floor

// Parseo puro de los formularios: tarjeta de par y editor de orden.
// (V) forms.py: sin widgets, para que la validacion se pruebe sin pantallas
object TradeForms {

    // texto a numero; acepta coma o punto como separador decimal
    fun parseNumber(text: String?): Double? =
        text?.trim()?.replace(",", "")?.toDoubleOrNull()

    // cantidad a cerrar con ese %.
    // El paso es 1 en MEXC (contratos enteros) y el qtyStep del par en Bitunix
    // (0.0001 BTC), asi el cierre parcial no se va a 0 con posiciones chicas.
    // 100 % devuelve la posicion exacta: un cierre total no puede fallar por redondeo.
    fun closeVolume(hold: Double, pct: Double, step: Double = 1.0): Double {
        val total = hold
        if (total <= 0.0) return 0.0
        if (pct >= 100.0) return total
        val paso = if (step <= 0.0) 1.0 else step
        val pasos = floor(total * pct / 100.0 / paso)
        return BigDecimal(pasos * paso).setScale(8, RoundingMode.HALF_EVEN).toDouble()
    }

    // valores ya parseados de una tarjeta, o null si algo no es numero
    fun cardForm(
        symbol: String,
        leverage: String,
        size: String,
        tp: String,
        sl: String,
        marginMode: String,
        sizeMode: String,
        limit: Double?
    ): CardForm? {
        val lev = parseNumber(leverage)?.toInt() ?: return null
        val sizeValue = parseNumber(size) ?: return null
        if (lev < 1 || sizeValue <= 0.0) return null
        val tpText = tp.trim()
        val slText = sl.trim()
        val tpValue = if (tpText.isEmpty()) null else parseNumber(tpText) ?: return null
        val slValue = if (slText.isEmpty()) null else parseNumber(slText) ?: return null
        val notional = if (sizeMode == "Margen") sizeValue * lev else sizeValue
        return CardForm(
            symbol = symbol,
            lev = lev,
            size = sizeValue,
            notional = notional,
            tp = tpValue,
            sl = slValue,
            openType = if (marginMode == "Aislado") 1 else 2,
            marginMode = marginMode,
            sizeMode = sizeMode,
            price = limit
        )
    }

    // (lev, margen, precio, tp, sl) del editor de orden, o null si no sirve
    fun orderValues(
        leverage: String,
        margin: String,
        price: String,
        tp: String,
        sl: String
    ): OrderValues? {
        val lev = parseNumber(leverage) ?: return null
        val marg = parseNumber(margin) ?: return null
        val prec = parseNumber(price) ?: return null
        val tpValue = parseNumber(tp.ifEmpty { "0" }) ?: return null
        val slValue = parseNumber(sl.ifEmpty { "0" }) ?: return null
        if (lev < 1 || marg <= 0.0 || prec <= 0.0 || tpValue < 0.0 || slValue < 0.0) return null
        return OrderValues(lev = lev.toInt(), margin = marg, price = prec, tp = tpValue, sl = slValue)
    }

    // (unidad, minimo, paso, nocional minimo) para el editor de ordenes
    fun orderLimits(exchange: String, contract: MarketContract): OrderLimits = when (exchange) {
        TradeBrokers.MEXC -> OrderLimits(
            unit = "contratos",
            min = contract.minVol,
            step = contract.volUnit,
            minNotional = 0.0
        )
        TradeBrokers.BITUNIX -> OrderLimits(
            unit = contract.baseCoin.ifEmpty { "monedas" },
            min = contract.qtyStep,
            step = contract.qtyStep,
            minNotional = 0.0
        )
        TradeBrokers.BINGX -> OrderLimits(
            unit = contract.baseCoin.ifEmpty { "monedas" },
            min = contract.minQty,
            step = contract.minQty,
            minNotional = contract.minNotional
        )
        else -> throw IllegalArgumentException("Broker desconocido: $exchange")
    }

    // valida volumen, paso y nocional minimo usando la unidad del broker
    fun orderMeetsMinimum(
        vol: Double,
        price: Double,
        exchange: String,
        contract: MarketContract
    ): Boolean {
        val limits = orderLimits(exchange, contract)
        val cantidad = vol
        if (cantidad < limits.min || limits.step <= 0.0) return false
        val cociente = cantidad / limits.step
        if (!isClose(cociente, floor(cociente + 0.5))) return false
        val nocional = cantidad * price * contract.contractSize
        return nocional >= limits.minNotional
    }

    // math.isclose con rel_tol 1e-09 y abs_tol 1e-07
    private fun isClose(a: Double, b: Double): Boolean {
        val diff = abs(a - b)
        return diff <= maxOf(1e-9 * maxOf(abs(a), abs(b)), 1e-7)
    }
}
