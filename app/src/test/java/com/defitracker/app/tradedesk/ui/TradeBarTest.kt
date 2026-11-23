package com.defitracker.app.tradedesk.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// La barra de estado: 8 s por error del poller y sin repetir el mismo texto.
// (V) qt/ventana.py: _drenar / _mostrar_estado(..., 8000)
class TradeBarTest {

    @Test
    fun `el primer error se muestra y dura ocho segundos`() {
        val nuevo = siguienteErrorDeBarra(null, "precio BTC_USDT: error", ahora = 1_000L)

        assertEquals(TradeBarError("precio BTC_USDT: error", 9_000L), nuevo)
    }

    @Test
    fun `el mismo error repetido mientras esta vigente se ignora`() {
        val actual = TradeBarError("posiciones mexc: error", hasta = 9_000L)

        assertNull(siguienteErrorDeBarra(actual, "posiciones mexc: error", ahora = 5_000L))
    }

    @Test
    fun `el mismo error despues de vencer se vuelve a mostrar`() {
        val actual = TradeBarError("posiciones mexc: error", hasta = 9_000L)

        val nuevo = siguienteErrorDeBarra(actual, "posiciones mexc: error", ahora = 9_000L)

        assertEquals(9_000L, nuevo?.hasta?.minus(8_000L))
    }

    @Test
    fun `otro texto reinicia el reloj aunque el anterior este vigente`() {
        val actual = TradeBarError("posiciones mexc: error", hasta = 9_000L)

        val nuevo = siguienteErrorDeBarra(actual, "catalogo: error", ahora = 5_000L)

        assertEquals(TradeBarError("catalogo: error", 13_000L), nuevo)
    }
}
