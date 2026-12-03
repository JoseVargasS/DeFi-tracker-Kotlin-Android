package com.defitracker.app.presentation.crypto_detail.chart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// La geometria del tag SMC. pointValuesToPixel devuelve el CENTRO de la vela, no su
// borde: anclar ahi ponia el tag dentro de la ultima vela y la caja terminaba a
// medio camino, con la vela asomando fuera como una franja pintada aparte.
// El fix es una linea repetida en tres llamadas, asi que este test es el contrato.
class SmcTagAnchorTest {

    @Test
    fun `zone right edge reaches the candle border not its centre`() {
        // centro de la ultima vela en 500, barra de 6px: el borde real queda en 503
        assertEquals(503f, smcZoneRightEdge(500f, 3f), 0f)
        // el borde siempre cae a la derecha del centro
        assertTrue(smcZoneRightEdge(500f, 3f) > 500f)
    }

    @Test
    fun `tag anchor keeps a gap off the candle border`() {
        val rightEdge = smcZoneRightEdge(500f, 3f)
        val anchor = smcTagAnchor(rightEdge)

        // nunca dentro de la vela ni pegado a su borde
        assertTrue(anchor > rightEdge)
        assertEquals(SMC_TAG_GAP, anchor - rightEdge, 0f)
        assertTrue(SMC_TAG_GAP >= 8f)
    }

    @Test
    fun `anchor is always outside the whole candle`() {
        // caso extremo: barra muy ancha (zoom alejado)
        val rightEdge = smcZoneRightEdge(500f, 12f)
        assertTrue(smcTagAnchor(rightEdge) > 500f + 12f)
    }

    @Test
    fun `zero width bar degrades to the old behaviour plus the gap`() {
        // sin datos de barra el borde cae en el centro: el gap sigue salvando al tag
        assertEquals(500f + SMC_TAG_GAP, smcTagAnchor(smcZoneRightEdge(500f, 0f)), 0f)
    }

    @Test
    fun `the tag sits centred on the right side of its own rectangle`() {
        // zona de 100 a 140, tag de 18: el centro del lado derecho cae en 120-9
        assertEquals(111f, smcTagY(100f, 140f, 18f, contentTop = 50f, contentBottom = 300f))
        // da igual el orden vertical de los puntos
        assertEquals(111f, smcTagY(140f, 100f, 18f, contentTop = 50f, contentBottom = 300f))
    }

    // ------------------------------------------------------ matriz de geometria
    @Test
    fun `el tag se centra en su rectangulo cuando entra holgado`() {
        assertEquals(111f, smcTagY(100f, 140f, 18f, contentTop = 50f, contentBottom = 300f)!!, 0f)
        // zona de una linea: el centro cae igual
        assertEquals(111f, smcTagY(120f, 120f, 18f, contentTop = 50f, contentBottom = 300f)!!, 0f)
    }

    @Test
    fun `el tag se clampiza al panel en vez de desaparecer`() {
        // la zona se sale por arriba: el tag entra completo, pegado al borde
        assertEquals(50f, smcTagY(10f, 40f, 18f, contentTop = 50f, contentBottom = 300f)!!, 0f)
        // la zona se sale por abajo: mismo criterio
        assertEquals(282f, smcTagY(290f, 320f, 18f, contentTop = 50f, contentBottom = 300f)!!, 0f)
        // zonas invertidas, mismo resultado
        assertEquals(50f, smcTagY(40f, 10f, 18f, contentTop = 50f, contentBottom = 300f)!!, 0f)
        assertEquals(282f, smcTagY(320f, 290f, 18f, contentTop = 50f, contentBottom = 300f)!!, 0f)
    }

    @Test
    fun `el centro acompana a la zona en un pan vertical`() {
        // dentro del panel manda el centro de la zona, no un clamp fijo
        assertEquals(111f, smcTagY(100f, 140f, 18f, contentTop = 50f, contentBottom = 300f)!!, 0f)
        assertEquals(251f, smcTagY(240f, 280f, 18f, contentTop = 50f, contentBottom = 300f)!!, 0f)
    }

    @Test
    fun `un tag mas alto que el panel no se dibuja`() {
        // no hay donde ponerlo: null, la caja si sigue
        assertNull(smcTagY(50f, 300f, 260f, contentTop = 50f, contentBottom = 300f))
        // justo del alto del panel: entra (clampizado)
        assertEquals(50f, smcTagY(50f, 300f, 250f, contentTop = 50f, contentBottom = 300f)!!, 0f)
    }

    @Test
    fun `sin panel no dibuja nada`() {
        // altura cero: no hay nada que respetar, y recortar ahi mentiria
        assertNull(smcTagY(100f, 140f, 18f, contentTop = 300f, contentBottom = 300f))
        assertNull(smcTagY(100f, 140f, 18f, contentTop = 300f, contentBottom = 50f))
    }

    @Test
    fun `el eje vertical no depende del orden de los puntos`() {
        val arriba = smcTagY(100f, 140f, 18f, contentTop = 50f, contentBottom = 300f)!!
        val abajo = smcTagY(140f, 100f, 18f, contentTop = 50f, contentBottom = 300f)!!
        assertEquals(arriba, abajo, 0f)
    }

    @Test
    fun `zone right edge sums half the bar whatever the zoom`() {
        for (halfBar in listOf(0f, 0.5f, 3f, 12.5f, 40f)) {
            val edge = smcZoneRightEdge(500f, halfBar)
            assertEquals(500f + halfBar, edge, 0f)
            // con barra de verdad el borde queda a la derecha del centro
            if (halfBar > 0f) assertTrue(edge > 500f)
        }
    }

    @Test
    fun `anchor uses the default gap and honours a custom one`() {
        assertEquals(10f, SMC_TAG_GAP, 0f)
        val rightEdge = 503f
        assertEquals(513f, smcTagAnchor(rightEdge), 0f)
        assertEquals(507f, smcTagAnchor(rightEdge, gap = 4f), 0f)
        assertEquals(553f, smcTagAnchor(rightEdge, gap = 50f), 0f)
    }
}