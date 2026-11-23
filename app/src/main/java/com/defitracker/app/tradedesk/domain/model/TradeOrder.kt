package com.defitracker.app.tradedesk.domain.model

// Intenciones de escritura: la mesa las pide y cada broker las traduce a su
// payload. Los datos crudos del broker no salen de `data/broker`.
// (V) docs/TRADE_DESK.md §4

// Abrir una posicion (mercado o limite).
data class TradeOpenIntent(
    val exchange: String,
    val symbol: String,
    // LONG o SHORT
    val side: String,
    // nocional en USDT (margen * apalancamiento)
    val notional: Double,
    val leverage: Int,
    // 1 aislado / 2 cruzado
    val openType: Int,
    val tp: Double? = null,
    val sl: Double? = null,
    // precio limite; null = a mercado
    val price: Double? = null,
    // precio que la app ya tiene (el de la tarjeta): ahorra el ticker extra
    val refPrice: Double = 0.0
)

// Cerrar una posicion. `qty` = 0 significa toda la posicion.
data class TradeCloseIntent(
    val exchange: String,
    val symbol: String,
    val positionId: String,
    // lado de la posicion (LONG / SHORT)
    val side: String,
    val qty: Double,
    // volumen que tiene la posicion: el cierre no puede pasar de ahi
    val holdQty: Double,
    // 1 aislado / 2 cruzado
    val openType: Int,
    // precio limite; null = a mercado
    val price: Double? = null,
    val refPrice: Double = 0.0
)

// Resultado de una escritura: id de orden, cantidad enviada y precio usado.
data class TradeOrderResult(
    val orderId: String,
    val qty: Double,
    val price: Double
)

// Un TP/SL vigente del broker, ya normalizado. MEXC los manda uno por posicion;
// Bitunix los parte en dos registros que se juntan por simbolo.
data class TradeStop(
    val exchange: String,
    val id: String,
    val positionId: String,
    val symbol: String,
    val tp: Double,
    val sl: Double
)

// Poner el TP/SL de una posicion. `qty` es el volumen de la posicion: MEXC lo
// necesita, Bitunix lo ignora (es a nivel de posicion) y BingX lo manda en sus
// condicionales junto con el lado.
data class TradeTpslIntent(
    val exchange: String,
    val symbol: String,
    val positionId: String,
    val side: String,
    val qty: Double,
    val tp: Double? = null,
    val sl: Double? = null
)

// Anadir o quitar margen a una posicion.
data class TradeMarginIntent(
    val exchange: String,
    val symbol: String,
    val positionId: String,
    val side: String,
    val amount: Double,
    // true = anadir, false = quitar
    val add: Boolean
)

// Modificar una orden viva: cantidad, precio y TP/SL.
data class TradeModifyIntent(
    val exchange: String,
    val symbol: String,
    val side: String,
    val orderId: String,
    val qty: Double,
    val price: Double,
    val tp: Double? = null,
    val sl: Double? = null,
    // para los brokers que cancelan y reenvian (MEXC/BingX no editan)
    val notional: Double = 0.0,
    val leverage: Int = 1,
    val limit: Double? = null
)
