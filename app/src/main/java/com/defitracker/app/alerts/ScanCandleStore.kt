package com.defitracker.app.alerts

import com.defitracker.app.presentation.crypto_detail.CandleData

// Velas del escaner de alertas.
//
// Antes cada vuelta (60 s) bajaba el historial completo de cada par y cada TF.
// Ahora se guarda la ultima tanda y solo se piden las velas nuevas, que se pegan
// por tiempo igual que `syncTail` en el chart. La primera vuelta de cada
// (source, symbol, interval) sigue bajando todo, y se vuelve a bajar todo si la
// ultima vela quedo vieja (hueco) o cada 6 h.
//
// El escaner pide con `useCache = false` para no tocar `klineCache`, que es del
// chart (24 entradas): antes las expulsaba.
//
// (V) session.py: cargar_historial del escritorio usa el mismo criterio de
// refrescar solo la cola.
class ScanCandleStore(
    private val maxVelas: Int = ScanCandles.MAX_CANDLES,
    private val ahora: () -> Long = { System.currentTimeMillis() }
) {

    private data class Clave(val source: String, val symbol: String, val interval: String)

    private class Entrada(val velas: List<CandleData>, val cargadaMs: Long)

    private val cache = HashMap<Clave, Entrada>()

    fun velas(source: String, symbol: String, interval: String): List<CandleData>? =
        synchronized(cache) { cache[Clave(source, symbol, interval)]?.velas }

    // Hay que bajar el historial completo otra vez.
    fun necesitaCargaCompleta(
        source: String,
        symbol: String,
        interval: String,
        pasoMs: Long
    ): Boolean {
        val entrada = synchronized(cache) { cache[Clave(source, symbol, interval)] } ?: return true
        return ScanCandles.needsFullLoad(
            actual = entrada.velas,
            ahoraMs = ahora(),
            pasoMs = pasoMs,
            cargadaMs = entrada.cargadaMs
        )
    }

    fun guardar(source: String, symbol: String, interval: String, velas: List<CandleData>) {
        if (velas.isEmpty()) return
        synchronized(cache) {
            cache[Clave(source, symbol, interval)] =
                Entrada(velas.takeLast(maxVelas), ahora())
        }
    }

    // Solo para las pruebas: el servicio crea su propia instancia.
    fun limpiar() {
        synchronized(cache) { cache.clear() }
    }
}

// Reglas puras del merge y de cuando recargar: sin Android, testeables en JVM.
object ScanCandles {

    const val MAX_CANDLES = 1_000
    // una recarga completa cada 6 h aunque no haya huecos
    const val FULL_RELOAD_MS = 6L * 60 * 60 * 1000
    // un hueco es que la ultima vela guardada este mas vieja que 3 duraciones
    const val GAP_FACTORES = 3L

    // Igual que `syncTail`: lo que llega reemplaza la vela del mismo tiempo y lo
    // que es mas nuevo se agrega al final. Se recorta a la ventana del escaner.
    fun merge(
        actual: List<CandleData>,
        frescas: List<CandleData>,
        max: Int = MAX_CANDLES
    ): List<CandleData> {
        if (actual.isEmpty()) return frescas.takeLast(max)
        if (frescas.isEmpty()) return actual
        val ultima = actual.last().time
        val porTiempo = frescas.associateBy { it.time }
        val salida = ArrayList<CandleData>(actual.size + frescas.size)
        for (c in actual) salida.add(porTiempo[c.time] ?: c)
        for (c in frescas) if (c.time > ultima) salida.add(c)
        return salida.takeLast(max)
    }

    // Sin datos, con hueco o pasada la ventana de 6 h: toca historial completo.
    fun needsFullLoad(
        actual: List<CandleData>?,
        ahoraMs: Long,
        pasoMs: Long,
        cargadaMs: Long?,
        maxEdadMs: Long = FULL_RELOAD_MS
    ): Boolean {
        if (actual.isNullOrEmpty()) return true
        if (pasoMs > 0L && ahoraMs - actual.last().time > pasoMs * GAP_FACTORES) return true
        if (cargadaMs != null && ahoraMs - cargadaMs >= maxEdadMs) return true
        return false
    }
}
