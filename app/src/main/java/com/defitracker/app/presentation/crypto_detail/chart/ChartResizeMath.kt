package com.defitracker.app.presentation.crypto_detail.chart

// px del dedo -> delta de weight. El divisor reparte el alto REAL del contenedor que
// tiene los weight, no el alto de la pantalla: con el area completa el borde se movia
// menos que el dedo (se sentia trabado) y el panel con menos peso se comia el error.
internal fun weightDeltaForDrag(dyPx: Float, containerPx: Float, totalWeight: Float): Float =
    if (containerPx <= 0f || totalWeight <= 0f) 0f else dyPx / containerPx * totalWeight

// Reparte el delta entre dos paneles con UN solo clamp. Recortarlo contra el minimo de
// uno y despues contra el del otro dejaba violado el primer limite (el panel se pasaba
// del tope y el borde se despegaba del dedo).
internal fun splitWeightDelta(
    upperWeight: Float,
    lowerWeight: Float,
    delta: Float,
    upperMin: Float,
    upperMax: Float,
    lowerMin: Float,
    lowerMax: Float
): Pair<Float, Float> {
    // a + d dentro de [upperMin, upperMax] y b - d dentro de [lowerMin, lowerMax]
    val lo = maxOf(upperMin - upperWeight, lowerWeight - lowerMax)
    val hi = minOf(upperMax - upperWeight, lowerWeight - lowerMin)
    val d = if (lo > hi) 0f else delta.coerceIn(lo, hi)
    return (upperWeight + d) to (lowerWeight - d)
}

// Crecio exactamente una vela al final: mismo par/TF, mismo borde izquierdo y el
// dataset dibujado quedo una vela corto. Es el cierre de vela normal, y merece parche
// en sitio; reemplazar el LineData resetea offsets y el sub parpadea en cada cierre.
internal fun tailGrewByOne(
    drawnEntries: Int,
    seriesSize: Int,
    seriesKey: String,
    lastKey: String?
): Boolean = drawnEntries > 0 && lastKey == seriesKey && seriesSize == drawnEntries + 1
