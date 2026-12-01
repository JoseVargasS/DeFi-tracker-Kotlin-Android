package com.defitracker.app.tradedesk.domain.model

// Modelos de la mesa: datos crudos de los brokers, ya tipados.
// (V) operaciones.py + pares.py + forms.py: mismos campos, mismos nombres.

// Un contrato del catalogo de futuros. Cada broker expone sus campos con
// nombres distintos: minVol/volUnit (MEXC), qtyStep (Bitunix), minQty/minNotional (BingX)
data class MarketContract(
    val symbol: String,
    val baseCoin: String,
    val quoteCoin: String,
    val baseCoinName: String = "",
    val quoteCoinName: String = "",
    val displayNameEn: String = "",
    val contractSize: Double = 1.0,
    val maxLeverage: Int = 0,
    val priceScale: Int = 2,
    // MEXC
    val minVol: Double = 1.0,
    val volUnit: Double = 1.0,
    val volScale: Int = 0,
    val maxVol: Double = 0.0,
    // Bitunix
    val qtyStep: Double = 0.0001,
    val qtyPrecision: Int = 8,
    // BingX
    val minQty: Double = 0.0001,
    val minNotional: Double = 0.0,
    // Tasa de mantenimiento que publica el broker para el par. Hoy NINGUNO de
    // los tres la manda en el catalogo que ya parseamos, asi que queda null y la
    // liquidacion estimada cae al 0,5 % generico (TradeSizing.mmrFor). Cuando se
    // confirme el nombre real del campo se rellena aca y en el parseo.
    val maintenanceMarginRate: Double? = null
) {
    // nombre como lo muestra MEXC: XAU_USDT -> GOLD(XAU)USDT
    val displayName: String
        get() {
            val base = baseCoinName.ifEmpty { baseCoin }
            val quote = quoteCoinName.ifEmpty { quoteCoin }
            if (base.isNotEmpty() && quote.isNotEmpty()) return base + quote
            var english = displayNameEn.uppercase()
            for (tail in listOf(" PERPETUAL", "_PERPETUAL", "永续")) english = english.replace(tail, "")
            return english.replace("_", "").ifEmpty { symbol }
        }

    val isUsdt: Boolean get() = quoteCoin.ifEmpty { "USDT" }.uppercase() == "USDT"
}

// Una orden del historial, ya normalizada por el cliente del broker.
// (V) operaciones.py: el emparejamiento trabaja con estos campos, no con el JSON
data class HistoryOrder(
    val exchange: String,
    val symbol: String,
    val side: Int,
    val qty: Double,
    val price: Double,
    val pnl: Double,
    val fee: Double,
    val timeMs: Long,
    val reduceOnly: Boolean? = null,
    val positionId: String? = null,
    val orderId: String? = null
)

// Una operacion: una fila por posicion, no por orden.
// (V) operaciones.py: _fila
data class OperationRow(
    val symbol: String,
    val exchange: String,
    val side: String,
    val qty: Double,
    val entry: Double,
    val exit: Double,
    val pnl: Double,
    val fee: Double,
    val openedAt: Long,
    val closedAt: Long,
    val openedQty: Double,
    val closedQty: Double,
    val state: String,
    val key: String,
    val orderRef: Long,
    val orderIds: List<String>
) {
    val isClosed: Boolean get() = closedAt > 0L
}

// Formulario de la tarjeta de par, ya parseado. (V) forms.py: form_tarjeta
data class CardForm(
    val symbol: String,
    val lev: Int,
    val size: Double,
    val notional: Double,
    val tp: Double?,
    val sl: Double?,
    val openType: Int,
    val marginMode: String,
    val sizeMode: String,
    val price: Double?
)

// Valores del editor de orden. (V) forms.py: valores_orden
data class OrderValues(
    val lev: Int,
    val margin: Double,
    val price: Double,
    val tp: Double,
    val sl: Double
)

// Unidad, minimo, paso y nocional minimo del broker. (V) forms.py: limites_orden
data class OrderLimits(
    val unit: String,
    val min: Double,
    val step: Double,
    val minNotional: Double
)
