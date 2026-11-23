package com.defitracker.app.tradedesk.session

import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.model.TradeOpenOrder
import com.defitracker.app.tradedesk.domain.model.TradePosition
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Un boton que ya esta trabajando no puede mandar otra solicitud: el segundo
// toque se ignora y la clave se suelta al terminar (o al fallar).
class TradeBusyTest {

    private fun posicion(id: String = "77", symbol: String = "BTC_USDT") = TradePosition(
        exchange = TradeBrokers.BINGX,
        symbol = symbol,
        side = "LONG",
        qty = 5.0,
        entryPrice = 100.0,
        markPrice = 100.0,
        pnl = 0.0,
        leverage = 10,
        liqPrice = 0.0,
        marginMode = "Aislado",
        tp = 0.0,
        sl = 0.0,
        positionId = id,
        fee = 0.0,
        funding = 0.0,
        openedAt = 0L,
        contractSize = 1.0,
        priceScale = 2,
        margin = 50.0
    )

    private fun orden(id: String = "9001") = TradeOpenOrder(
        exchange = TradeBrokers.BINGX,
        symbol = "BTC_USDT",
        side = "LONG",
        type = "Mercado",
        qty = 1.0,
        price = 100.0,
        status = "Pendiente",
        timeMs = 0L,
        tp = 0.0,
        sl = 0.0,
        orderId = id,
        leverage = 10
    )

    @Test
    fun `el segundo toque de la misma fila se ignora`() {
        val busy = TradeBusy()
        val clave = TradeBusyKeys.fila(posicion())

        assertTrue(busy.entrar(clave))
        assertTrue(busy.estaOcupada(clave))
        assertFalse(busy.entrar(clave))

        busy.salir(clave)
        assertFalse(busy.estaOcupada(clave))
        assertTrue(busy.entrar(clave))
    }

    @Test
    fun `dos filas distintas no se bloquean entre si`() {
        val busy = TradeBusy()

        assertTrue(busy.entrar(TradeBusyKeys.fila(posicion("1"))))
        assertTrue(busy.entrar(TradeBusyKeys.fila(posicion("2"))))

        assertEquals(2, busy.claves.value.size)
    }

    @Test
    fun `la clave distingue broker, par, lado y orden`() {
        assertTrue(
            TradeBusyKeys.fila(posicion("77", "BTC_USDT")) !=
                TradeBusyKeys.fila(posicion("77", "ETH_USDT"))
        )
        assertTrue(TradeBusyKeys.orden(orden("9001")) != TradeBusyKeys.orden(orden("9002")))
    }

    @Test
    fun `ejecutar corre una sola vez la misma clave y la suelta al terminar`() = runBlocking {
        val busy = TradeBusy()
        val scope = CoroutineScope(coroutineContext)
        var corridas = 0
        val clave = TradeBusyKeys.BE_TODAS

        busy.ejecutar(scope, clave) { corridas++ }
        // el launch todavia no corrio, pero la clave ya esta tomada: el segundo se ignora
        busy.ejecutar(scope, clave) { corridas++ }
        assertEquals(1, busy.claves.value.size)

        yield()
        yield()

        assertEquals(1, corridas)
        assertFalse(busy.estaOcupada(clave))
    }

    @Test
    fun `si el bloque falla la clave igual se suelta`() = runBlocking {
        val busy = TradeBusy()
        val scope = CoroutineScope(
            SupervisorJob() + Dispatchers.Unconfined + CoroutineExceptionHandler { _, _ -> }
        )
        val clave = TradeBusyKeys.fila(posicion())

        busy.ejecutar(scope, clave) { error("sin red") }

        assertFalse(busy.estaOcupada(clave))
    }

    @Test
    fun `sin scope no se marca nada`() {
        val busy = TradeBusy()
        var corridas = 0

        busy.ejecutar(null, TradeBusyKeys.LOTE) { corridas++ }

        assertEquals(0, corridas)
        assertTrue(busy.claves.value.isEmpty())
    }
}
