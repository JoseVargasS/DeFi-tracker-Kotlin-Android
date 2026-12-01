package com.defitracker.app.alerts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

// La notificacion y la lista comparten este mapa. Antes la notificacion tenia el suyo
// con 4 entradas y el resto de tipos salia como el codigo crudo en el texto del push.
class AlertKindLabelsTest {

    @Test
    fun `todo tipo que emite el scanner tiene etiqueta`() {
        // los que escribe DivScanService: divergencias, doble confirmacion y Signals.kt
        val kinds = listOf(
            "REG_BULL", "HID_BULL", "REG_BEAR", "HID_BEAR",
            "CONF_BULL", "CONF_BEAR",
            "MA_REJECT_BULL", "MA_REJECT_BEAR",
            "FVG_TAP_BULL", "FVG_TAP_BEAR",
            "SWEEP_BULL", "SWEEP_BEAR"
        )

        kinds.forEach { kind ->
            val label = alertKindLabel(kind)
            assertNotEquals("$kind salia como codigo crudo en la notificacion", kind, label)
            assertNotEquals("$kind no tiene etiqueta", "", label)
        }
    }

    @Test
    fun `un tipo desconocido muestra el codigo`() {
        // mejor el crudo que una etiqueta vacia: un kind nuevo se ve y se puede mapear
        assertEquals("ALGO_NUEVO", alertKindLabel("ALGO_NUEVO"))
    }

    @Test
    fun `las etiquetas no cambian de texto entre consumidores`() {
        // el contrato: un solo mapa, asi que no hay segunda fuente que divergir
        assertEquals("Alcista regular", alertKindLabel("REG_BULL"))
        assertEquals("Mechazo en media bajista", alertKindLabel("MA_REJECT_BEAR"))
    }
}