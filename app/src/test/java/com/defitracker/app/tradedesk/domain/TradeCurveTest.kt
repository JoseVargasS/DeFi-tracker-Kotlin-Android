package com.defitracker.app.tradedesk.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Geometria de la curva acumulada del mes (CurvaMes del escritorio).
class TradeCurveTest {

    private fun cerca(a: Float, b: Float, tolerancia: Float = 0.001f) = Math.abs(a - b) < tolerancia

    @Test
    fun `un solo punto no se dibuja`() {
        val curva = monthCurve(listOf(3 to 10.0), 30, 100f, 50f)
        assertTrue(curva.points.isEmpty())
        assertNull(curva.zeroY)
    }

    @Test
    fun `x por dia del mes e y por valor`() {
        val curva = monthCurve(
            listOf(1 to 0.0, 15 to 100.0, 30 to -50.0),
            daysInMonth = 30,
            width = 100f,
            height = 50f
        )
        val (primero, maximo, ultimo) = curva.points
        // primer dia en el borde izquierdo, el ultimo dia en el derecho
        assertTrue(cerca(primero.first, 0f))
        assertTrue(cerca(ultimo.first, 100f))
        // el valor mas alto va arriba, el mas bajo abajo
        assertTrue(cerca(maximo.first, (14f / 29f) * 100f))
        assertTrue(cerca(maximo.second, 0f))
        assertTrue(cerca(ultimo.second, 50f))
        // rango [-50, 100]: el 0 cae a un tercio del alto
        val ceroEsperado = 50f - (50f / 150f) * 50f
        assertTrue(cerca(primero.second, ceroEsperado))
        assertTrue(cerca(curva.zeroY!!, ceroEsperado))
    }

    @Test
    fun `sin cruzar el cero no hay linea del cero`() {
        val curva = monthCurve(
            listOf(1 to 0.0, 15 to 10.0, 30 to 20.0),
            daysInMonth = 30,
            width = 100f,
            height = 50f
        )
        assertNull(curva.zeroY)
        // el 0 es el minimo: va abajo; el ultimo dia (maximo) va arriba
        assertTrue(cerca(curva.points.first().second, 50f))
        assertTrue(cerca(curva.points.last().second, 0f))
    }

    @Test
    fun `rango plano se abre para no dividir por cero`() {
        val curva = monthCurve(
            listOf(1 to 0.0, 15 to 0.0),
            daysInMonth = 15,
            width = 100f,
            height = 50f
        )
        assertEquals(2, curva.points.size)
        assertTrue(cerca(curva.points.first().second, 50f))
        assertTrue(cerca(curva.points.last().second, 50f))
        assertTrue(cerca(curva.points.last().first, 100f))
    }
}