package com.defitracker.app.tradedesk.domain

import com.defitracker.app.tradedesk.domain.model.MarketContract
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.floor

// Conversion del tamaño de la tarjeta a la unidad que manda cada broker.
//
// - MEXC cuenta contratos: nocional / (precio * contractSize) y floor al
//   `volUnit` del contrato.
// - Bitunix y BingX cuentan monedas: nocional / precio y floor al `qtyStep`.
//
// Todo se manda con `BigDecimal`: un `Double` puede salir como "1.0E-4" y los
// brokers lo rechazan.
// (V) mexc.py: size_to_vol · bitunix.py/bingx.py: size_to_qty
object TradeSizing {

    // El calculo no llego a una cantidad valida: es un rechazo del broker,
    // no un fallo de red.
    class TooSmall(message: String) : Exception(message)

    // MEXC: nocional USDT -> contratos.
    fun mexcVol(contract: MarketContract, notional: Double, price: Double): Double {
        if (price <= 0.0) throw TooSmall("Sin precio para calcular la cantidad.")
        val size = if (contract.contractSize > 0.0) contract.contractSize else 1.0
        val step = if (contract.volUnit > 0.0) contract.volUnit else 1.0
        val raw = notional / (price * size)
        var vol = floor(raw / step) * step
        vol = BigDecimal.valueOf(vol)
            .setScale(maxOf(0, contract.volScale), RoundingMode.HALF_EVEN)
            .toDouble()
        if (vol < contract.minVol) {
            val minimo = contract.minVol * size * price
            throw TooSmall(
                "Tamano muy chico: $vol contratos. " +
                    "Minimo ${contract.minVol} = ${String.format(Locale.US, "%.2f", minimo)} USDT"
            )
        }
        if (contract.maxVol > 0.0 && vol > contract.maxVol) {
            throw TooSmall("Tamano muy grande: $vol > maximo ${contract.maxVol}")
        }
        return vol
    }

    // Bitunix/BingX: nocional USDT -> monedas, con floor al step del par.
    fun qty(step: Double, decimals: Int, notional: Double, price: Double): Double {
        if (price <= 0.0) return 0.0
        val paso = if (step > 0.0) step else 0.0001
        val bruto = notional / price
        val pasos = floor(bruto / paso)
        return BigDecimal.valueOf(pasos * paso)
            .setScale(maxOf(0, decimals), RoundingMode.HALF_EVEN)
            .toDouble()
    }

    // Texto decimal plano (nunca notacion cientifica): "0.0001", "5".
    fun decimalText(value: Double, decimals: Int): String =
        BigDecimal.valueOf(value)
            .setScale(maxOf(0, decimals), RoundingMode.HALF_EVEN)
            .stripTrailingZeros()
            .toPlainString()

    // Texto decimal con los decimales del contrato (precio): "68000.00".
    fun priceText(value: Double, scale: Int): String =
        BigDecimal.valueOf(value)
            .setScale(maxOf(0, scale), RoundingMode.HALF_EVEN)
            .toPlainString()
}
