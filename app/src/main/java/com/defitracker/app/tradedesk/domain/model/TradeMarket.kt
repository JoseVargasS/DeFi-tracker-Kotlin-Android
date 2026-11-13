package com.defitracker.app.tradedesk.domain.model

// Filas de solo lectura, ya normalizadas: los tres brokers exponen nombres
// distintos y la mesa pinta siempre la misma forma.
// (V) plan §4: los clientes devuelven estos modelos, la vista no ve el JSON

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
    val openedAt: Long
)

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
    val orderId: String
)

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
