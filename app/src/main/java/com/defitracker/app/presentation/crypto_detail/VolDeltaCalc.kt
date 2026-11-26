package com.defitracker.app.presentation.crypto_detail

data class VolDeltaSeries(
    val delta: List<Pair<Long, Double>>,
    val average: List<Pair<Long, Double>>
)

/** Builds candle-indexed taker buy-minus-sell bars and their SMA. */
internal fun calculateVolDelta(
    buy: List<Pair<Long, Double>>,
    sell: List<Pair<Long, Double>>,
    averagePeriod: Int = VOL_DELTA_MA_PERIOD
): VolDeltaSeries {
    if (averagePeriod <= 0) return VolDeltaSeries(emptyList(), emptyList())
    val buys = buy.toMap()
    val sells = sell.toMap()
    val indices = (buys.keys + sells.keys).sorted()
    if (indices.isEmpty()) return VolDeltaSeries(emptyList(), emptyList())

    val deltas = ArrayList<Pair<Long, Double>>(indices.size)
    val averages = ArrayList<Pair<Long, Double>>(indices.size)
    val window = ArrayDeque<Double>()
    var sum = 0.0
    var previousIndex: Long? = null

    for (index in indices) {
        val previous = previousIndex
        if (previous != null && index != previous + 1L) {
            window.clear()
            sum = 0.0
        }
        val delta = (buys[index] ?: 0.0) - (sells[index] ?: 0.0)
        deltas += index to delta
        window.addLast(delta)
        sum += delta
        if (window.size > averagePeriod) sum -= window.removeFirst()
        if (window.size == averagePeriod) averages += index to (sum / averagePeriod)
        previousIndex = index
    }
    return VolDeltaSeries(deltas, averages)
}

internal const val VOL_DELTA_MA_PERIOD = 20
