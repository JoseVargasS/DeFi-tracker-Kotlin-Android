package com.defitracker.app.presentation.crypto_detail

/** Builds candle-indexed taker buy-minus-sell bars. */
internal fun calculateVolDelta(
    buy: List<Pair<Long, Double>>,
    sell: List<Pair<Long, Double>>
): List<Pair<Long, Double>> {
    val buys = buy.toMap()
    val sells = sell.toMap()
    val indices = (buys.keys + sells.keys).sorted()
    if (indices.isEmpty()) return emptyList()
    return indices.map { index -> index to (buys[index] ?: 0.0) - (sells[index] ?: 0.0) }
}
