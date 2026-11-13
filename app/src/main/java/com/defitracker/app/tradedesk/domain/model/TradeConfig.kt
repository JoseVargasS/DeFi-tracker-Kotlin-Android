package com.defitracker.app.tradedesk.domain.model

// Tarjeta de par guardada. Solo lo que el escritorio guarda: apalancamiento, margen y
// modo de tamano. El tamano, TP, SL y limite NO se guardan (decision de seguridad).
// (V) session.py: config.json
data class TradeCard(
    val id: String,
    val symbol: String,
    val exchange: String,
    val leverage: String,
    val marginMode: String,
    val sizeMode: String
)

// Configuracion completa de la mesa. (V) config.json
data class TradeConfig(
    val cards: List<TradeCard> = emptyList()
)
