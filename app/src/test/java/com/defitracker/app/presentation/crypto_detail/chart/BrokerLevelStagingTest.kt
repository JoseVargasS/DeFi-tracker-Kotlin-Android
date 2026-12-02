package com.defitracker.app.presentation.crypto_detail.chart

import com.defitracker.app.tradedesk.domain.TradeBrokers
import com.defitracker.app.tradedesk.domain.model.TradePosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Nivel optimista del TP/SL: la linea no puede desaparecer entre el modal y el refresh
// del poller (3 s), pero tampoco puede quedarse mintiendo para siempre.
class BrokerLevelStagingTest {

    private var reloj = 1_000L

    private fun staging() = BrokerLevelStaging { reloj }

    private fun posicion(tp: Double = 0.0, sl: Double = 0.0, id: String = "1") = TradePosition(
        exchange = TradeBrokers.BITUNIX,
        symbol = "BTCUSDT",
        side = "SHORT",
        qty = 0.0336,
        entryPrice = 59_351.8,
        markPrice = 59_351.8,
        pnl = 0.0,
        leverage = 8,
        liqPrice = 0.0,
        marginMode = "Aislado",
        tp = tp,
        sl = sl,
        positionId = id,
        fee = 0.0,
        funding = 0.0,
        openedAt = 0L,
        priceScale = 1
    )

    @Test
    fun `el nivel confirmado gana al del broker`() {
        val staging = staging()
        val position = posicion()
        staging.stage(position, "TP", 58_000.0)
        assertEquals(58_000.0, staging.level(position, "TP")!!, 1e-9)
        assertNull(staging.level(position, "SL"))
    }

    @Test
    fun `se limpia cuando el poller ya lo refleja`() {
        val staging = staging()
        val position = posicion()
        staging.stage(position, "TP", 58_000.0)
        staging.sync(listOf(position.copy(tp = 58_000.0)))
        assertNull(staging.level(position, "TP"))
    }

    @Test
    fun `se limpia a los 20 segundos`() {
        val staging = staging()
        val position = posicion()
        staging.stage(position, "SL", 60_000.0)
        reloj += 20_001L
        staging.sync(listOf(position))
        assertNull(staging.level(position, "SL"))
    }

    @Test
    fun `se limpia si la posicion desaparecio`() {
        val staging = staging()
        val position = posicion()
        staging.stage(position, "TP", 58_000.0)
        staging.sync(emptyList())
        assertNull(staging.level(position, "TP"))
    }

    @Test
    fun `borrar deja el nivel en cero para apagar la linea`() {
        val staging = staging()
        val position = posicion(tp = 58_000.0)
        staging.stage(position, "TP", 0.0)
        assertEquals(0.0, staging.level(position, "TP")!!, 1e-9)
    }
}
