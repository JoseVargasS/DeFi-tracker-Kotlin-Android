package com.defitracker.app.tradedesk.domain

// Modo de margen: un solo texto en la UI y la forma exacta de cada broker.
// MEXC lo lleva en el `openType` de la orden; Bitunix y BingX lo guardan en la
// cuenta y se cambia antes de abrir. (V) docs/TRADE_DESK.md §4
object TradeMarginModes {
    const val AISLADO = "Aislado"
    const val CRUZADO = "Cruzado"

    fun openType(mode: String): Int = if (mode == AISLADO) 1 else 2

    fun bitunix(mode: String): String = if (mode == AISLADO) "ISOLATION" else "CROSS"
    fun bingx(mode: String): String = if (mode == AISLADO) "ISOLATED" else "CROSSED"

    // Lo que devuelve cada broker -> texto de la UI. Cualquier otro valor es aislado.
    fun fromBitunix(raw: String): String = if (raw.uppercase() == "CROSS") CRUZADO else AISLADO
    fun fromBingx(raw: String): String = if (raw.uppercase() == "CROSSED") CRUZADO else AISLADO
}
