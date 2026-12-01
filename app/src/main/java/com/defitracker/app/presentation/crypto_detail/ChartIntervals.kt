package com.defitracker.app.presentation.crypto_detail

import com.defitracker.app.core.Brokers
import com.defitracker.app.core.Timeframes

// El intervalo que pide cada fuente: MEXC usa su plan propio, TV su resolucion y el resto los
// strings de Binance (Bitunix y BingX usan los mismos). Fuente unica: el chart y el escaner de
// alertas tienen que pedir exactamente las mismas velas para dar el mismo resultado.
internal fun intervalForSource(source: String, tf: String): String = when (source) {
    Brokers.MEXC -> tf
    Brokers.TV -> Timeframes.tradingViewResolution(tf)
    else -> Timeframes.binanceInterval(tf)
}

// MEXC ya devuelve las velas agregadas desde el repo; el resto las agrega aca (5d, 2w).
internal fun List<CandleData>.forSourceInterval(source: String, tf: String): List<CandleData> =
    if (source == Brokers.MEXC) this else aggregateForInterval(tf)

// Agregado de calendario (5d, 2w): los buckets van anclados al calendario, no al indice,
// asi los times no bailan en cada fetch.
internal fun List<CandleData>.aggregateForInterval(interval: String): List<CandleData> {
    val chunkDurMs = Timeframes.calendarAggregation(interval) ?: return this
    if (isEmpty()) return this
    val weekAnchored = Timeframes.find(interval)?.weekAnchored == true
    val buckets = LinkedHashMap<Long, MutableList<CandleData>>()
    for (c in this) {
        val key = if (weekAnchored) {
            c.time - ((c.time - Timeframes.WEEK_ANCHOR_MS) % chunkDurMs)
        } else {
            c.time - (c.time % chunkDurMs)
        }
        buckets.getOrPut(key) { mutableListOf() }.add(c)
    }
    return buckets.map { (key, bucket) ->
        val first = bucket.first()
        val last = bucket.last()
        CandleData(
            time = key,
            open = first.open,
            high = bucket.maxOf { it.high },
            low = bucket.minOf { it.low },
            close = last.close,
            volume = bucket.sumOf { it.volume },
            takerBuyVol = bucket.sumOf { it.takerBuyVol }
        )
    }
}

// Historia vieja bajo demanda: pega la pagina anterior delante de la actual sin
// duplicar el borde (los exchanges devuelven la vela del corte) ni desordenar.
internal fun mergeOlderCandles(
    older: List<CandleData>,
    current: List<CandleData>
): List<CandleData> {
    if (older.isEmpty() || current.isEmpty()) return current
    val known = current.mapTo(HashSet(current.size)) { it.time }
    val head = older.filter { it.time < current.first().time && known.add(it.time) }
    if (head.isEmpty()) return current
    return head.sortedBy { it.time } + current
}

// tope de velas en memoria: mas atras que esto no aporta y cuesta RAM/CPU
internal const val MAX_HISTORY_CANDLES = 10_000

internal fun capHistory(candles: List<CandleData>): List<CandleData> =
    if (candles.size > MAX_HISTORY_CANDLES) candles.takeLast(MAX_HISTORY_CANDLES) else candles

// Antes de la primera vela. En TFs agregados (5d, 2w, MEXC con factor > 1) se
// pide desde el borde del bucket para volver a bajar el bucket completo; el
// merge descarta la vela de borde repetida.
internal fun olderBeforeTimeMs(firstTime: Long, interval: String, source: String): Long {
    if (firstTime <= 0L) return 0L
    val mexcFactor = if (source == Brokers.MEXC) Timeframes.mexcKlinePlan(interval).second else 1
    val aggregated = Timeframes.calendarAggregation(interval) != null || mexcFactor > 1
    if (!aggregated) return firstTime
    val bucket = if (source == Brokers.MEXC) {
        val (base, factor) = Timeframes.mexcKlinePlan(interval)
        Timeframes.mexcBaseDurationMs(base) * factor
    } else {
        candleDurationMs(interval)
    }
    return firstTime + bucket.coerceAtLeast(0L)
}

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


// Bitunix no publica la vela en curso: el chart la sintetiza plana y la llena con el precio del
// socket. El escaner la sintetiza con el precio REST para que el resultado sea el mismo.
// Si la ultima vela de la serie YA es el bucket en curso (Binance, MEXC y BingX lo publican),
// el precio de todas formas le crece la mecha y fija el close: antes el guard de tamano la
// dejaba intacta y la vela viva avanzaba solo de close.
internal fun List<CandleData>.withLiveCandlePrice(
    interval: String,
    price: Double,
    nowMs: Long = System.currentTimeMillis()
): List<CandleData> {
    val withLive = withLiveCandle(interval, nowMs)
    if (price <= 0.0) return withLive
    val last = withLive.lastOrNull() ?: return withLive
    // solo la vela EN CURSO: si la ultima cerro (serie con huecos, el exchange aun no publico
    // el bucket), escribirle el precio corrompe el OHLC de una vela ya cerrada
    if (last.time != Timeframes.bucketStartMs(interval, nowMs)) return withLive
    val filled = last.copy(
        high = maxOf(last.high, price),
        low = minOf(last.low, price),
        close = price
    )
    return withLive.dropLast(1) + filled
}
