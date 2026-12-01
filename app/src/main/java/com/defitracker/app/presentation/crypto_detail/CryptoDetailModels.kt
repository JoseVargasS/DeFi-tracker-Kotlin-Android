package com.defitracker.app.presentation.crypto_detail

import com.defitracker.app.domain.model.PairDetail

// semilla de la lista (precio/%/vol ya en mano): pinta el header al instante,
// el detalle fresco la reemplaza al llegar. H/L arranca en el precio.
data class DetailSeed(
    val price: String = "",
    val pct: String = "",
    val pos: Boolean = true,
    val vol: String = ""
)

data class CryptoDetailState(
    val symbol: String = "",
    val source: String = "Binance",
    val detail: PairDetail? = null,
    val candles: List<CandleData> = emptyList(),
    val bbUpper: List<Pair<Long, Double>> = emptyList(),
    val bbMiddle: List<Pair<Long, Double>> = emptyList(),
    val bbLower: List<Pair<Long, Double>> = emptyList(),
    val stochK: List<Pair<Long, Double>> = emptyList(),
    val stochD: List<Pair<Long, Double>> = emptyList(),
    val maLines: Map<String, List<Pair<Long, Double>>> = emptyMap(),
    val rsi: List<Pair<Long, Double>> = emptyList(),
    val rsiMa: List<Pair<Long, Double>> = emptyList(),
    val macdDif: List<Pair<Long, Double>> = emptyList(),
    val macdDea: List<Pair<Long, Double>> = emptyList(),
    val macdHist: List<Pair<Long, Double>> = emptyList(),
    val takerBuy: List<Pair<Long, Double>> = emptyList(),
    val takerSell: List<Pair<Long, Double>> = emptyList(),
    val volDelta: List<Pair<Long, Double>> = emptyList(),
    val takerRevision: Int = 0,
    val smc: SmcData = SmcData(),
    val rsiDiv: List<RsiDiv> = emptyList(),
    val selectedInterval: String = "15m",
    val daySubDollar: Boolean = false,
    val isLoading: Boolean = false,
    val error: String = "",
    // historia vieja pegada a la izquierda: cuantas velas y cuantas veces (seq)
    val prependedCount: Int = 0,
    val prependSeq: Int = 0,
    // ya no hay velas mas atras: el chart marca la primera
    val historyExhausted: Boolean = false
)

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