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
    fun `the tag stays at the top of its own rectangle`() {
        // 100 es el tope de la zona: el chip se pega ahi y no se mueve a buscar hueco
        assertEquals(102f, smcTagTop(100f, 140f, 18f, contentTop = 50f, contentBottom = 300f))
        // da igual el orden vertical de los puntos
        assertEquals(102f, smcTagTop(140f, 100f, 18f, contentTop = 50f, contentBottom = 300f))
    }

    @Test
    fun `a tag that does not fit in the panel is not drawn`() {
        // cruza el borde superior
        assertNull(smcTagTop(10f, 40f, 18f, contentTop = 50f, contentBottom = 300f))
        // se sale por abajo: no se reubica, simplemente no se dibuja
        assertNull(smcTagTop(290f, 320f, 18f, contentTop = 50f, contentBottom = 300f))
    }

    // ------------------------------------------------------ matriz de geometria
    @Test
    fun `tag top devuelve el tope de su rectangulo cuando entra completa`() {
        // entra holgada: 102 cabe entre 50 y 300
        assertEquals(102f, smcTagTop(100f, 140f, 18f, contentTop = 50f, contentBottom = 300f)!!, 0f)
        // tope justo en el borde del panel: entra (no es "por encima")
        assertEquals(50f, smcTagTop(48f, 140f, 18f, contentTop = 50f, contentBottom = 300f)!!, 0f)
        // base justo en el borde inferior del panel: tambien entra
        assertEquals(
            282f,
            smcTagTop(280f, 300f, 18f, contentTop = 50f, contentBottom = 300f)!!,
            0f
        )
    }

    @Test
    fun `tag top se niega a estirar el limite del panel`() {
        // el tope +2 px cae fuera por arriba: el tag no se recorta, no se dibuja
        assertNull(smcTagTop(47f, 140f, 18f, contentTop = 50f, contentBottom = 300f))
        // el pie del tag pasa el borde inferior
        assertNull(smcTagTop(290f, 320f, 18f, contentTop = 50f, contentBottom = 300f))
        assertNull(smcTagTop(283f, 300f, 18f, contentTop = 50f, contentBottom = 300f))
        // el tag es mas alto que todo el panel: nunca entra
        assertNull(smcTagTop(50f, 300f, 260f, contentTop = 50f, contentBottom = 300f))
    }

    @Test
    fun `tag top sin panel no dibuja nada`() {
        // altura cero: no hay nada que respetar, y recortar ahi mentiria
        assertNull(smcTagTop(100f, 140f, 18f, contentTop = 300f, contentBottom = 300f))
        assertNull(smcTagTop(100f, 140f, 18f, contentTop = 300f, contentBottom = 50f))
    }

    @Test
    fun `tag top no depende del orden de los puntos`() {
        val arriba = smcTagTop(100f, 140f, 18f, contentTop = 50f, contentBottom = 300f)!!
        val abajo = smcTagTop(140f, 100f, 18f, contentTop = 50f, contentBottom = 300f)!!
        assertEquals(arriba, abajo, 0f)
        // la zona invertida da el mismo "no entra" en los dos sentidos
        assertNull(smcTagTop(40f, 10f, 18f, contentTop = 50f, contentBottom = 300f))
        assertNull(smcTagTop(10f, 40f, 18f, contentTop = 50f, contentBottom = 300f))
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