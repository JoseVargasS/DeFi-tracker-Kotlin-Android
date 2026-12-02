package com.defitracker.app.presentation.crypto_detail.chart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// El tag de la posicion no puede quedar encima del tag del precio actual: si choca se
// aparta y la punta se queda sobre la linea, unida por el codo.
class BrokerTagLayoutTest {

    private fun place(
        anchorY: Float,
        blocked: List<TagBand> = emptyList(),
        paneTop: Float = 0f,
        paneBottom: Float = 500f,
        tagH: Float = 20f
    ) = placeBrokerTag(
        anchorY = anchorY,
        tagW = 120f,
        tagH = tagH,
        right = 900f,
        paneTop = paneTop,
        paneBottom = paneBottom,
        blocked = blocked,
        gap = 3f
    )

    @Test
    fun `sin choque queda centrado sobre la linea y sin codo`() {
        val slot = place(100f)
        assertEquals(90f, slot.top, 1e-6f)
        assertEquals(100f, slot.pointerY, 1e-6f)
        assertFalse(slot.leader)
        assertEquals(780f, slot.left, 1e-6f)
    }

    @Test
    fun `si choca y el precio esta por debajo se va arriba con codo`() {
        // el tag de precio ocupa la misma banda: el de posicion sube y la punta se queda abajo
        val slot = place(90f, blocked = listOf(TagBand(85f, 105f)))
        assertEquals(62f, slot.top, 1e-6f)
        assertEquals(76f, slot.pointerY, 1e-6f)
        assertTrue(slot.leader)
        assertTrue(slot.pointerY > slot.top && slot.pointerY < slot.bottom)
    }

    @Test
    fun `si choca y el precio esta por encima se va abajo con codo`() {
        val slot = place(100f, blocked = listOf(TagBand(85f, 105f)))
        assertEquals(108f, slot.top, 1e-6f)
        assertEquals(114f, slot.pointerY, 1e-6f)
        assertTrue(slot.leader)
    }

    @Test
    fun `se clampa al borde de arriba`() {
        val slot = place(5f)
        assertEquals(0f, slot.top, 1e-6f)
        assertTrue(slot.pointerY >= slot.top)
        assertTrue(slot.pointerY <= slot.bottom)
    }

    @Test
    fun `se clampa al borde de abajo`() {
        val slot = place(495f)
        assertEquals(480f, slot.top, 1e-6f)
        assertEquals(494f, slot.pointerY, 1e-6f)
    }

    @Test
    fun `dos tags de grupo no se pisan`() {
        val primero = place(100f)
        val segundo = place(105f, blocked = listOf(TagBand(primero.top, primero.bottom)))
        assertTrue(segundo.top >= primero.bottom || segundo.bottom <= primero.top)
    }

    @Test
    fun `pegado al borde de abajo se aparta hacia arriba`() {
        // el tag del precio vive en la misma esquina: no queda sitio debajo
        val slot = place(495f, blocked = listOf(TagBand(470f, 492f)))
        assertEquals(447f, slot.top, 1e-6f)
        assertTrue(slot.bottom <= 470f)
    }

    @Test
    fun `la punta nunca sale del tag`() {
        for (anchor in listOf(-50f, 0f, 3f, 250f, 497f, 600f)) {
            val slot = place(anchor)
            assertTrue(slot.pointerY >= slot.top)
            assertTrue(slot.pointerY <= slot.bottom)
        }
    }
}
