package com.defitracker.app.tradedesk.domain

import com.defitracker.app.tradedesk.domain.model.CardForm

// Una orden de la hoja de orden rapida: un broker, su simbolo y su formulario.
data class QuickOrderItem(
    val index: Int,
    val exchange: String,
    val symbol: String,
    val side: String,
    val form: CardForm
)

// Arma un item por broker con el mismo margen y apalancamiento.
// La cantidad la calcula cada broker con su contrato (TradeSizing).
// (V) docs/TRADE_DESK.md: la orden rapida reusa el lote, no escribe por su cuenta
object QuickOrderForms {

    // Como lo escribe cada broker: BTC_USDT (MEXC), BTCUSDT (Bitunix), BTC-USDT (BingX)
    fun symbolFor(broker: String, symbol: String): String = when (broker) {
        TradeBrokers.MEXC -> TradeSymbols.mexc(symbol)
        TradeBrokers.BITUNIX -> TradeSymbols.bitunix(symbol)
        TradeBrokers.BINGX -> TradeSymbols.bingx(symbol)
        else -> TradeSymbols.canonical(symbol)
    }

    // Un item por broker, en el orden de la lista; el indice fija ese orden.
    // `marginModeByBroker` pisa el modo compartido para brokers concretos: cada
    // cuenta de broker puede estar en otro modo y el lote lo cambia antes de abrir.
    fun items(
        brokers: List<String>,
        symbol: String,
        side: String,
        leverage: String,
        margin: String,
        marginMode: String,
        limitPrice: Double?,
        marginModeByBroker: Map<String, String> = emptyMap()
    ): List<QuickOrderItem> {
        val out = mutableListOf<QuickOrderItem>()
        for (broker in brokers) {
            val brokerSymbol = symbolFor(broker, symbol)
            val form = TradeForms.cardForm(
                symbol = brokerSymbol,
                leverage = leverage,
                size = margin,
                tp = "",
                sl = "",
                marginMode = marginModeByBroker[broker] ?: marginMode,
                sizeMode = "Margen",
                limit = limitPrice
            ) ?: continue
            out += QuickOrderItem(out.size, broker, brokerSymbol, side, form)
        }
        return out
    }
}
