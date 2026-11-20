package com.defitracker.app.tradedesk.ui

import com.defitracker.app.tradedesk.domain.model.CardForm
import com.defitracker.app.tradedesk.domain.model.TradePosition

// La confirmacion que esta esperando el usuario: la UI solo pregunta y el
// controller decide que se envia.
// (V) plan §6.1, §6.3, §6.4, §6.5
sealed interface TradePending {

    // Abrir desde la tarjeta.
    data class Open(
        val exchange: String,
        val symbol: String,
        val side: String,
        val form: CardForm,
        // precio que se vio al pedir la orden (el de la tarjeta)
        val price: Double,
        val priceScale: Int
    ) : TradePending

    // Cerrar una posicion de la fila, con ese porcentaje.
    data class Close(
        val position: TradePosition,
        val pct: Double,
        val qty: Double,
        // precio limite; null = a mercado
        val price: Double? = null
    ) : TradePending

    // Cerrar las posiciones marcadas.
    data class CloseSelected(val positions: List<TradePosition>) : TradePending

    // Cerrar todo.
    object CloseAll : TradePending

    // Cancelar una orden viva.
    data class CancelOrder(val order: com.defitracker.app.tradedesk.domain.model.TradeOpenOrder) :
        TradePending

    // Cancelar todas las ordenes vivas.
    data class CancelAllOrders(
        val orders: List<com.defitracker.app.tradedesk.domain.model.TradeOpenOrder>
    ) : TradePending

    // Revertir una posicion (cerrar y abrir la contraria).
    data class Reverse(val position: TradePosition) : TradePending

    // ENVIAR TODAS: una sola confirmacion para todo el lote.
    data class Batch(
        val items: List<com.defitracker.app.tradedesk.controller.TradeBatchController.Item>
    ) : TradePending
}
