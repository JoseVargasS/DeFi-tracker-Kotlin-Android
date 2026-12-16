package com.defitracker.app.core

import com.defitracker.app.core.Timeframes
import com.defitracker.app.domain.model.LiveBucket

// Bitunix no publica la vela en curso (solo las cerradas). Sin el bucket vivo el tick
// la toma por cerrada: syncTail cada 2s y full reload cada 3 cierres, o sea el chart
// recargandose solo. Se sintetiza plana y el tick la forma con el precio del socket.
// Binance/MEXC/BingX ya la traen, asi que ahi es no-op.
internal fun List<CandleData>.withLiveCandle(
    interval: String,
    nowMs: Long = System.currentTimeMillis()
): List<CandleData> {
    val last = lastOrNull() ?: return this
    val dur = Timeframes.durationMs(interval)
    if (dur <= 0L) return this
    val bucket = when {
        // el mes no tiene duracion fija: primer dia del mes UTC, igual que el exchange
        interval == "1mo" -> monthStartUtc(nowMs)
        // solo series alineadas a la duracion: se avanza en pasos del mismo bucket
        // (asi la vela sintetica conserva la fase de la serie, 1w incluido)
        getOrNull(size - 2)?.let { last.time - it.time == dur } == true ->
            last.time + (nowMs - last.time) / dur * dur
        else -> return this
    }
    if (bucket <= last.time) return this
    return this + CandleData(bucket, last.close, last.close, last.close, last.close)
}

// La vela EN CURSO es la unica que se puede reescribir con un precio. Si la ultima
// de la serie ya cerro (hueco, el exchange todavia no publico el bucket), escribirle
// el precio le corrompe el close/high/low de una vela cerrada.
internal fun List<CandleData>.endsAtLiveBucket(
    interval: String,
    nowMs: Long = System.currentTimeMillis()
): Boolean {
    val last = lastOrNull() ?: return false
    return last.time == Timeframes.bucketStartMs(interval, nowMs)
}

// vela en curso ya formada para el primer pintado: con el bucket real del socket
// (Bitunix) o, si no hay, con el precio que ya tenemos. Antes solo la armaba el tick
// de 2s, asi que al entrar a un TF se veia nacer un palito plano.
internal fun List<CandleData>.withFormedLiveCandle(
    interval: String,
    price: Double,
    bucket: LiveBucket?,
    nowMs: Long = System.currentTimeMillis()
): List<CandleData> {
    val live = withLiveCandle(interval, nowMs)
    val last = live.lastOrNull() ?: return live
    // Solo se forma la vela EN CURSO (ver endsAtLiveBucket).
    if (!live.endsAtLiveBucket(interval, nowMs)) return live
    if (bucket != null && bucket.startMs == last.time) {
        // el open real solo se conoce si el socket alcanzo el inicio del bucket
        val open = if (bucket.firstTradeMs - bucket.startMs <= 3_000L) {
            bucket.open
        } else {
            live.getOrNull(live.size - 2)?.close ?: last.open
        }
        val close = if (price > 0.0) price else bucket.close
        // el open entra en la mecha: sin esto (open = cierre previo fuera del rango de
        // trades del bucket) el cuerpo se dibuja despegado de su propia vela, y el
        // encuadre Y, que solo mira high/low, lo deja fuera o cortado
        return live.dropLast(1) + last.copy(
            open = open,
            close = close,
            high = maxOf(bucket.high, close, open),
            low = minOf(bucket.low, close, open),
            volume = bucket.volume
        )
    }
    if (price <= 0.0) return live
    return live.dropLast(1) + last.copy(
        close = price,
        high = maxOf(last.high, price),
        low = minOf(last.low, price)
    )
}

private fun monthStartUtc(ms: Long): Long {
    val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
    cal.timeInMillis = ms
    cal.set(java.util.Calendar.DAY_OF_MONTH, 1)
    cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
    cal.set(java.util.Calendar.MINUTE, 0)
    cal.set(java.util.Calendar.SECOND, 0)
    cal.set(java.util.Calendar.MILLISECOND, 0)
    return cal.timeInMillis
}