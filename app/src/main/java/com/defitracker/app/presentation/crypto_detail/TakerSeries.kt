package com.defitracker.app.presentation.crypto_detail

import com.defitracker.app.core.CandleData

// buy/sell del taker por INDICE de vela. El cache va por time, no por posicion: al
// prependear historia o al restaurar un snapshot con velas de mas, los indices se corren
// y copiar las listas viejas dejaba las barras pintadas sobre otras velas.
internal fun takerSeriesFor(
    candles: List<CandleData>,
    cache: Map<Long, Pair<Double, Double>>
): Pair<List<Pair<Long, Double>>, List<Pair<Long, Double>>>? {
    if (cache.isEmpty() || candles.isEmpty()) return null
    val buy = ArrayList<Pair<Long, Double>>(candles.size)
    val sell = ArrayList<Pair<Long, Double>>(candles.size)
    candles.forEachIndexed { i, c ->
        val q = cache[c.time] ?: return@forEachIndexed
        buy.add(i.toLong() to q.first)
        sell.add(i.toLong() to q.second)
    }
    return if (buy.isEmpty()) null else buy to sell
}
