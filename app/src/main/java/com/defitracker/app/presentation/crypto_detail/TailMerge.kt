package com.defitracker.app.presentation.crypto_detail

import com.defitracker.app.core.Timeframes

// Resultado de fusionar la cola del REST con las velas en memoria.
// `changed` = cualquier vela cambio (aunque no haya vela nueva); `closedChanged` = cambio
// el contenido de las velas cerradas (o entro una), que es lo unico que invalida los caches.
internal data class TailMergeResult(
    val candles: List<CandleData>,
    val changed: Boolean,
    val closedChanged: Boolean,
    val newCandle: Boolean
)

// La cola puede corregir OHLC de la vela en curso sin traer vela nueva. Descartar ese
// merge por "mismo tamaño y mismo time" dejaba la vela viva con solo los precios
// muestreados cada 2 s: las mechas entre ticks se perdian en cualquier TF.
internal fun mergeTail(
    current: List<CandleData>,
    fresh: List<CandleData>,
    interval: String,
    nowMs: Long
): TailMergeResult {
    // Durante el cambio de TF el estado todavía arrastra las velas del intervalo
    // anterior. Mergearlas dejaba velas de otro TF dentro de la lista y la viva mal
    // puesta (plana, sin mecha, hasta que algo realineara): se descarta la serie ajena.
    val base = if (current.isFromOtherInterval(interval)) emptyList() else current
    val merged = mergeByTime(base, fresh).withLiveCandle(interval, nowMs)
    val newCandle = merged.size > base.size
    // con vela nueva, la ultima cerrada cambio de estado aunque sus valores sean iguales
    val closedChanged = newCandle || merged.dropLast(1) != base.dropLast(1)
    return TailMergeResult(
        candles = merged,
        changed = merged != current,
        closedChanged = closedChanged,
        newCandle = newCandle
    )
}

// Serie de un intervalo mas fino que el pedido: el paso entre sus dos ultimas velas
// cabe exacto en la duracion del TF. Un hueco (paso mayor) no es evidencia de otro TF.
private fun List<CandleData>.isFromOtherInterval(interval: String): Boolean {
    val dur = candleDurationMs(interval)
    if (dur <= 0L) return false
    val last = lastOrNull() ?: return false
    val prev = getOrNull(size - 2) ?: return false
    val step = last.time - prev.time
    return step > 0L && step < dur && dur % step == 0L
}

// Merge por time: lo fresco gana en el solape, la historia vieja se conserva y el borde
// no se duplica. Misma regla que loadChartData, aislada para poder probarla.
private fun mergeByTime(current: List<CandleData>, fresh: List<CandleData>): List<CandleData> {
    if (current.isEmpty()) return fresh
    if (fresh.isEmpty()) return current
    val oldLast = current.last().time
    val freshByTime = fresh.associateBy { it.time }
    val merged = ArrayList<CandleData>(current.size + fresh.size)
    for (c in current) merged.add(freshByTime[c.time] ?: c)
    for (c in fresh) if (c.time > oldLast) merged.add(c)
    return merged
}

// Los extras (MAs de otro TF y confluencia SMC) se piden una vez por bucket del TF
// superior. Comparar contra el bucket guardado evita refetchear Bitunix, que solo
// publica velas cerradas y por eso su ultima vela siempre parece "vieja".
internal fun extraTfNeedsRefresh(fetchedBucketMs: Long?, tf: String, nowMs: Long): Boolean =
    fetchedBucketMs == null || Timeframes.bucketStartMs(tf, nowMs) > fetchedBucketMs
