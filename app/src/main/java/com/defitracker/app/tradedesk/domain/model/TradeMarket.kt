package com.defitracker.app.tradedesk.domain.model

// Filas de solo lectura, ya normalizadas: los tres brokers exponen nombres
// distintos y la mesa pinta siempre la misma forma.
// (V) docs/TRADE_DESK.md §2: los clientes devuelven estos modelos, la vista no ve el JSON

// Precio y variacion 24 h de un par
data class TradeTicker(
    val symbol: String,
    val price: Double,
    val changePct: Double
)

// Posicion abierta
data class TradePosition(
    val exchange: String,
    val symbol: String,
    val side: String,            // LONG / SHORT
    val qty: Double,
    val entryPrice: Double,
    val markPrice: Double,
    val pnl: Double,
    val leverage: Int,
    val liqPrice: Double,
    val marginMode: String,      // Aislado / Cruzado
    val tp: Double,
    val sl: Double,
    val positionId: String,
    val fee: Double,
    val funding: Double,
    // Margen puesto en la posicion (USDT): el dialogo de margen muestra con
    // cuanto cuenta hoy.
    val margin: Double = 0.0,
    val openedAt: Long,
    // Paso del cierre parcial: 1 contrato en MEXC, el qtyStep del par en los
    // otros dos. Lo llena la sesion con el catalogo.
    val qtyStep: Double = 1.0,
    // Tamaño del contrato (MEXC BTC_USDT = 0,0001 BTC; los otros dos = 1). Lo
    // llena la sesion con el catalogo: sin el, el nocional de MEXC sale 10.000
    // veces mas grande (contratos x precio en vez de monedas x precio).
    val contractSize: Double = 1.0,
    // Decimales del precio del par: el break-even y el TP/SL se redondean con
    // esta escala. La llena la sesion con el catalogo.
    val priceScale: Int = 2
) {
    // Nocional en USDT: una posicion de MEXC viene en contratos.
    // (V) tabla_posiciones.py: notional = cantidad * contractSize * marca
    val notional: Double get() = qty * contractSize * entryPrice
}

// Orden viva
data class TradeOpenOrder(
    val exchange: String,
    val symbol: String,
    val side: String,            // LONG / SHORT
    val type: String,            // Mercado / Limite
    val qty: Double,
    val price: Double,
    val status: String,
    val timeMs: Long,
    val tp: Double,
    val sl: Double,
    val orderId: String,
    // El editor de ordenes necesita estos dos para prefijar el monto y para
    // reenviar la orden con el mismo tamaño.
    val leverage: Int = 1,
    val contractSize: Double = 1.0
) {
    // Nocional de la orden en USDT (MEXC cuenta contratos).
    val notional: Double get() = qty * contractSize * price
}

// Saldo de la cuenta de futuros
data class TradeBalance(
    val exchange: String,
    val asset: String,
    val equity: Double,
    val available: Double,
    val unrealizedPnl: Double
)

// Tasa y proximo cobro del funding
data class TradeFunding(
    val rate: Double,            // en fraccion: 0.0001 = 0,01 %
    val nextAtSeconds: Double,
    val cycleHours: Int
)

// IP publica de salida: la key esta atada a la IP, asi que se muestran las dos.
// (V) session.py: _cargar_ip
data class TradeIp(
    val v4: String = "",
    val v6: String = ""
)
