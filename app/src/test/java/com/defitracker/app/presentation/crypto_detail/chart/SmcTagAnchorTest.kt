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
}