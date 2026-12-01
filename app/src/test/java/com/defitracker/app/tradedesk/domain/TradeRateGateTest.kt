package com.defitracker.app.tradedesk.domain

import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// docs/TRADE_DESK.md §6: MEXC 2/s, Bitunix 4/s, BingX 2/s. Pasarse de ahi hace que el
// broker rechace ordenes, y es el tipo de regla que nadie nota hasta que falla en real.
class TradeRateGateTest {

    private val BITUNIX_GAP_MS = 250L

    // delay() corre en el dispatcher del test: se mide en tiempo real, no en el reloj falso
    private suspend fun elapsedMsOf(body: suspend () -> Unit): Long {
        val t0 = System.currentTimeMillis()
        body()
        return System.currentTimeMillis() - t0
    }

    @Test
    fun `el ritmo de cada broker es el documentado`() {
        assertEquals(2, TradeRateGate.RITMO_ORDEN[TradeBrokers.MEXC])
        assertEquals(4, TradeRateGate.RITMO_ORDEN[TradeBrokers.BITUNIX])
        assertEquals(2, TradeRateGate.RITMO_ORDEN[TradeBrokers.BINGX])
    }

    @Test
    fun `un broker desconocido usa el ritmo por defecto`() = runBlocking {
        // no se conoce el ritmo: 2/s, el mas lento del mapa
        val gate = TradeRateGate.forBroker("BrokerQueNoExiste")

        val ms = elapsedMsOf {
            gate.await()
            gate.await()
        }

        assertTrue("dos envios a un broker desconocido debian esperar 500 ms, esperaron $ms", ms >= 500L)
    }

    @Test
    fun `el primer envio no espera`() = runBlocking {
        var fakeNow = 0L
        val gate = TradeRateGate(4.0) { fakeNow }

        val ms = elapsedMsOf { gate.await() }

        assertTrue("el primer envio espero $ms ms", ms < 100L)
    }

    @Test
    fun `el segundo envio espera el hueco del broker`() = runBlocking {
        var fakeNow = 0L
        val gate = TradeRateGate(4.0) { fakeNow }

        val ms = elapsedMsOf {
            gate.await()
            gate.await()
        }

        assertTrue("Bitunix 4/s: el segundo envio debia esperar $BITUNIX_GAP_MS ms, espero $ms", ms >= BITUNIX_GAP_MS)
    }

    @Test
    fun `pasado el hueco no espera`() = runBlocking {
        var fakeNow = 0L
        val gate = TradeRateGate(4.0) { fakeNow }
        gate.await()

        fakeNow += 1_000L

        val ms = elapsedMsOf { gate.await() }

        assertTrue("con el hueco cumplido no debia esperar, espero $ms", ms < 100L)
    }

    @Test
    fun `dos envios simultaneos salen separados por el hueco`() = runBlocking {
        // el contrato real: dos escrituras al mismo broker nunca arrancan juntas
        var fakeNow = 0L
        val gate = TradeRateGate(4.0) { fakeNow }

        val t0 = System.currentTimeMillis()
        val a = launch { gate.await() }
        val b = launch { gate.await() }
        a.join()
        b.join()
        val ms = System.currentTimeMillis() - t0

        assertTrue("los dos envios salieron a $ms ms, el hueco es $BITUNIX_GAP_MS ms", ms >= BITUNIX_GAP_MS)
    }

    @Test
    fun `sin ritmo configurado no espera nunca`() = runBlocking {
        val gate = TradeRateGate(0.0)

        val ms = elapsedMsOf {
            repeat(5) { gate.await() }
        }

        assertTrue("sin ritmo no debia esperar, espero $ms", ms < 100L)
    }
}