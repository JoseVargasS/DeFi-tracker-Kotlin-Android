package com.defitracker.app.presentation.crypto_detail

import com.defitracker.app.core.CandleData

// Matematica del viewport del chart: px por vela, compensacion al prependear y
// encuadre Y. Solo la usa el chart (MPAndroidChart), por eso se queda aca.
// Lo compartido con datos y alertas (intervalos, agregado, vela viva) se fue a
// core/CandleSeries.kt.
// Al prependear, todos los indices corren: la matriz se mueve lo mismo (px) para
// que el usuario siga mirando las mismas velas en vez de saltar N al pasado.
// Ojo: MSCALE_X de MPAndroidChart es un zoom sobre la base, no px por vela.
// La base es contentWidth / (n - 1) (el rango X va de 0 a n-1).
internal fun pixelsPerCandle(contentWidth: Float, candleCount: Int, scaleX: Float): Float =
    if (candleCount > 1 && contentWidth > 0f) {
        contentWidth / (candleCount - 1).toFloat() * scaleX
    } else {
        0f
    }

// Matrix.getValues(): 0 = MSCALE_X, 2 = MTRANS_X
private const val M_SCALE_X = 0
private const val M_TRANS_X = 2

// Al prependear, la lista crece y la base (contentWidth / (n - 1)) encoge: sin
// reescalar el zoom el chart se aleja solo. Se conserva el px por vela y la
// matriz se corre lo mismo que los indices, para seguir mirando las mismas velas.
internal fun prependMatrixValues(
    vals: FloatArray,
    prepended: Int,
    oldCount: Int,
    newCount: Int,
    contentWidth: Float
) {
    if (prepended <= 0 || oldCount < 2 || newCount <= oldCount || contentWidth <= 0f) return
    val pxPerCandle = pixelsPerCandle(contentWidth, oldCount, vals[M_SCALE_X])
    vals[M_SCALE_X] *= (newCount - 1).toFloat() / (oldCount - 1).toFloat()
    vals[M_TRANS_X] -= prepended * pxPerCandle
}

// Encuadre Y: ultimas `count` velas con 8% de aire. null si no hay rango real.
internal fun yFitRange(candles: List<CandleData>, count: Int): Pair<Float, Float>? {
    if (candles.isEmpty() || count < 1) return null
    val win = candles.takeLast(count)
    val lo = win.minOf { it.low }
    val hi = win.maxOf { it.high }
    if (!(hi > lo)) return null
    val pad = (hi - lo) * 0.08
    return (lo - pad).toFloat() to (hi + pad).toFloat()
}
