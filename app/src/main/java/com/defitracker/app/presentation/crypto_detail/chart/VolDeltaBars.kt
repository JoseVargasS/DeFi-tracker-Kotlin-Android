package com.defitracker.app.presentation.crypto_detail.chart

/**
 * Una barra de Vol Delta sobre su vela: `positive` solo decide el color.
 */
internal data class VolDeltaBar(val x: Float, val value: Float, val positive: Boolean)

/**
 * Una entrada por cada vela (vela sin dato taker = 0.0 sobre la linea cero: invisible pero
 * presente) para calzar 1:1 con velas/volumen en cualquier zoom, igual que el C/V del
 * tomador: el cache disperso nunca cambia el numero de barras dibujadas.
 */
internal fun buildVolDeltaBars(
    candleCount: Int,
    volDelta: List<Pair<Long, Double>>
): List<VolDeltaBar> {
    val deltaByX = volDelta.associate { it.first to it.second }
    return (0 until candleCount).map { i ->
        val v = (deltaByX[i.toLong()] ?: 0.0).toFloat()
        VolDeltaBar(i.toFloat(), v, v >= 0f)
    }
}