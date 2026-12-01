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
    val historyExhausted: Boolean = false,
    // intervalo al que pertenecen estas `candles`. Viaja con ellas: al cambiar de TF
    // selectedInterval avanza al toque pero las velas siguen siendo las del TF anterior
    // hasta que contesta la red. Sin este campo esa ventana era indistinguible de un
    // estado valido, y mezclar la cola del TF nuevo sobre velas viejas dejaba velas
    // de otro intervalo dentro de la serie.
    val candlesInterval: String = ""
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

// El mismo volcado de computo en tick, full load y tail: un solo lugar pa' los 15
// campos y pa' la invariante. `interval` es el intervalo al que pertenecen estas
// velas: sin el, un estado podia quedar con las velas de un TF y el intervalo de otro.
internal fun CryptoDetailState.withComputation(
    c: ChartComputation,
    interval: String
) = copy(
    candles = c.candles,
    bbUpper = c.bbUpper,
    bbMiddle = c.bbMiddle,
    bbLower = c.bbLower,
    stochK = c.stochK,
    stochD = c.stochD,
    maLines = c.maLines,
    rsi = c.rsi,
    rsiMa = c.rsiMa,
    macdDif = c.macdDif,
    macdDea = c.macdDea,
    macdHist = c.macdHist,
    smc = c.smc,
    rsiDiv = c.rsiDiv,
    candlesInterval = interval
)
