package com.defitracker.app.core

// Una vela del chart. Vive en core y no en presentation: la usan el chart, el
// repositorio de datos y el escaner de alertas. Cuando estaba en presentation,
// data/ tenia que importar de la capa de arriba solo para hablar de velas.
data class CandleData(
    val time: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Double = 0.0,
    // taker buy base volume (indice 9 de klines Binance), sell = volume - buy
    val takerBuyVol: Double = 0.0
)
