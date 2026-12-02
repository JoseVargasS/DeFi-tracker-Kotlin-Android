package com.defitracker.app.presentation.crypto_detail.chart

// Geometria del tag de posicion, sin Canvas ni Android: se testea en la JVM.
// Los tags viven pegados al borde derecho del contenido, asi que solo el eje Y decide
// si chocan con el tag del precio actual o entre ellos.

// Banda vertical ocupada por un tag ya colocado.
internal data class TagBand(val top: Float, val bottom: Float)

internal data class BrokerTagSlot(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val pointerY: Float,
    // el tag se corrio de su linea: hace falta la linea testigo en angulo
    val leader: Boolean
)

// Coloca el tag centrado en su linea de entrada; si choca con uno ocupado se va arriba o
// abajo (del lado donde esta el precio) y la punta se queda sobre la linea. Cuatro pasadas
// alcanzan para dos grupos; si igual no hay sitio, se queda en el borde del pane.
internal fun placeBrokerTag(
    anchorY: Float,
    tagW: Float,
    tagH: Float,
    right: Float,
    paneTop: Float,
    paneBottom: Float,
    blocked: List<TagBand>,
    gap: Float
): BrokerTagSlot {
    val maxTop = maxOf(paneTop, paneBottom - tagH)
    var top = (anchorY - tagH / 2f).coerceIn(paneTop, maxTop)
    for (pasada in 0 until 4) {
        val choque = blocked.firstOrNull { top < it.bottom + gap && top + tagH > it.top - gap }
            ?: break
        val centro = (choque.top + choque.bottom) / 2f
        val arriba = choque.top - gap - tagH
        val abajo = choque.bottom + gap
        val prefiereArriba = anchorY <= centro
        // si el lado natural no cabe en el pane (tag pegado al borde), se usa el otro
        var candidato = if (prefiereArriba) arriba else abajo
        if (candidato < paneTop || candidato > maxTop) {
            candidato = if (prefiereArriba) abajo else arriba
        }
        top = candidato.coerceIn(paneTop, maxTop)
    }
    // la punta nunca sale del tag: se queda a un 30 % de sus bordes
    val pointer = anchorY.coerceIn(top + tagH * 0.3f, top + tagH * 0.7f)
    return BrokerTagSlot(
        left = right - tagW,
        top = top,
        right = right,
        bottom = top + tagH,
        pointerY = pointer,
        leader = kotlin.math.abs(pointer - anchorY) >= 1f
    )
}
