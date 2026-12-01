package com.defitracker.app.presentation.crypto_detail.chart

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Contrato del divisor arrastrable: el borde sigue al dedo 1:1 en pixeles y un solo
// clamp respeta el minimo y el maximo de AMBOS paneles. Antes se dividia por el alto
// de toda la pantalla (con paneles ocultos incluidos) y el clamp se recortaba dos
// veces encadenado, asi que el panel se pasaba del tope.
class ChartResizeMathTest {

    @Test
    fun `drag of 40px moves the border 40px`() {
        // contenedor de 400px con 4.0 + 0.7 = 4.7 de weight
        val total = 4.7f
        val d = weightDeltaForDrag(40f, 400f, total)
        // px por unidad de weight: al reaplicarlo el panel crece exactamente 40px
        val pxPerWeight = 400f / total
        assertEquals(40f, d * pxPerWeight, 0.001f)
    }

    @Test
    fun `no container or no weight yields no movement`() {
        assertEquals(0f, weightDeltaForDrag(40f, 0f, 4f), 0f)
        assertEquals(0f, weightDeltaForDrag(40f, 400f, 0f), 0f)
    }

    @Test
    fun `split keeps the sum of both panes`() {
        val (a, b) = splitWeightDelta(4f, 0.7f, -0.2f, 1f, 6f, 0.35f, 3f)
        assertEquals(3.8f, a, 0.0001f)
        assertEquals(0.9f, b, 0.0001f)
        assertEquals(4.7f, a + b, 0.0001f)
    }

    @Test
    fun `upper pane stops at its minimum before the lower one overflows`() {
        // price ya en 1.0 y empujando hacia arriba mas de la cuenta
        val (a, b) = splitWeightDelta(1f, 0.7f, -2f, 1f, 6f, 0.35f, 3f)
        assertEquals(1f, a, 0.0001f)
        assertEquals(0.7f, b, 0.0001f)
    }

    @Test
    fun `lower pane stops at its minimum`() {
        val (a, b) = splitWeightDelta(4f, 0.4f, 1f, 1f, 6f, 0.35f, 3f)
        assertEquals(4.05f, a, 0.0001f)
        assertEquals(0.35f, b, 0.0001f)
    }

    @Test
    fun `lower pane stops at its maximum too`() {
        val (a, b) = splitWeightDelta(4f, 2.95f, -1f, 1f, 6f, 0.35f, 3f)
        assertEquals(3.95f, a, 0.0001f)
        assertEquals(3f, b, 0.0001f)
    }

    @Test
    fun `clamping never breaks the first limit`() {
        // el viejo doble clamp dejaba esto fuera de rango: price 1.0 subiendo
        val (a, _) = splitWeightDelta(1f, 0.35f, 5f, 1f, 6f, 0.35f, 3f)
        assertTrue(a >= 1f && a <= 6f)
    }

    @Test
    fun `bottom handle grows the last panel out of the price`() {
        // el handle de cierre jala hacia abajo (dy > 0) y el ultimo panel crece: el
        // peso sale del chart de precio, no de su vecino de arriba
        val d = weightDeltaForDrag(40f, 400f, 4.7f)
        val (price, last) = splitWeightDelta(4f, 0.7f, -d, 1f, 6f, 0.35f, 3f)
        assertTrue(last > 0.7f)
        assertEquals(4.7f, price + last, 0.0001f)
    }

    @Test
    fun `one candle tail growth is patched in place`() {
        val key = "BTCUSDT-1m-1000"
        // mismo contexto, dataset una vela corto
        assertTrue(tailGrewByOne(120, 121, key, key))
    }

    @Test
    fun `new symbol timeframe prepend or jump is not a tail growth`() {
        val key = "BTCUSDT-1m-1000"
        // primer montado: no hay dataset
        assertTrue(!tailGrewByOne(0, 121, key, key))
        // prepend: el dataset crecio pero el borde izquierdo cambio
        assertTrue(!tailGrewByOne(120, 200, key, key))
        // cambio de TF: la clave no coincide
        assertTrue(!tailGrewByOne(120, 121, key, "BTCUSDT-5m-1000"))
        // sin clave previa (primer key guardado)
        assertTrue(!tailGrewByOne(120, 121, key, null))
    }
}
