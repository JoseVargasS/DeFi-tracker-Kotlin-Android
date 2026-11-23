package com.defitracker.app.tradedesk.domain

// Geometria de la curva acumulada del mes: x por dia del mes, y por valor, con
// el 0 siempre dentro del rango (si el mes cruza cero se dibuja la linea).
// (V) qt/calendario_widgets.py: CurvaMes
data class MonthCurve(
    val points: List<Pair<Float, Float>>,
    // y del nivel 0 solo cuando el rango lo cruza; si no, la base es el borde.
    val zeroY: Float?
)

fun monthCurve(
    points: List<Pair<Int, Double>>,
    daysInMonth: Int,
    width: Float,
    height: Float
): MonthCurve {
    if (points.size < 2) return MonthCurve(emptyList(), null)
    val dias = maxOf(2, daysInMonth)
    val minimo = minOf(points.minOf { it.second }, 0.0)
    var maximo = maxOf(points.maxOf { it.second }, 0.0)
    if (maximo - minimo < 1e-9) maximo = minimo + 1.0

    fun y(valor: Double): Float =
        (height - (valor - minimo) / (maximo - minimo) * height).toFloat()

    val cero = if (minimo < 0.0 && maximo > 0.0) y(0.0) else null
    val trazado = points.map { (dia, valor) ->
        (dia - 1).toFloat() / (dias - 1) * width to y(valor)
    }
    return MonthCurve(trazado, cero)
}
