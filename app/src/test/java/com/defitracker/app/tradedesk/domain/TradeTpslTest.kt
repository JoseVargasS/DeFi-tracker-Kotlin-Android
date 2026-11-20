package com.defitracker.app.tradedesk.domain

import com.defitracker.app.tradedesk.domain.model.TradePosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Reglas del TP/SL y del break-even (V) mexc.py: plan_tp_sl, break_even_price
class TradeTpslTest {

    private fun posicion(
        entry: Double = 100.0,
        qty: Double = 10.0,
        contractSize: Double = 1.0,
        fee: Double = 0.0,
        funding: Double = 0.0,
        pnl: Double = 0.0,
        priceScale: Int = 2,
        side: String = "LONG"
    ) = TradePosition(
        exchange = TradeBrokers.MEXC,
        symbol = "BTC_USDT",
        side = side,
        qty = qty,
        entryPrice = entry,
        markPrice = entry,
        pnl = pnl,
        leverage = 10,
        liqPrice = 0.0,
        marginMode = "Aislado",
        tp = 0.0,
        sl = 0.0,
        positionId = "1",
        fee = fee,
        funding = funding,
        openedAt = 0L,
        contractSize = contractSize,
        priceScale = priceScale
    )

    // ------------------------------------------------------------- plan_tp_sl
    @Test
    fun `un tp en ganancia y un sl en perdida pasan tal cual`() {
        val plan = TradeTpsl.planTpSl(long = true, price = 100.0, tp = 110.0, sl = 90.0)

        assertEquals(110.0, plan.tp!!, 0.0)
        assertEquals(90.0, plan.sl!!, 0.0)
        assertTrue(plan.warnings.isEmpty())
    }

    @Test
    fun `un tp del lado equivocado se rechaza`() {
        val error = runCatching {
            TradeTpsl.planTpSl(long = true, price = 100.0, tp = 95.0, sl = null)
        }.exceptionOrNull()

        assertTrue(error is TradeRuleError)
        assertTrue(error!!.message!!.startsWith("El take profit (95.00) tiene que estar por encima"))
    }

    // bug 9: el SL del lado de la ganancia se guarda como TP y se avisa
    @Test
    fun `un sl del lado de la ganancia se mueve a tp con aviso`() {
        val plan = TradeTpsl.planTpSl(long = true, price = 100.0, tp = null, sl = 105.0)

        assertEquals(105.0, plan.tp!!, 0.0)
        assertNull(plan.sl)
        assertEquals(1, plan.warnings.size)
        assertTrue(plan.warnings.first().contains("se guardo como TP"))
    }

    @Test
    fun `si los dos caen en ganancia no hay plan`() {
        val error = runCatching {
            TradeTpsl.planTpSl(long = true, price = 100.0, tp = 110.0, sl = 105.0)
        }.exceptionOrNull()

        assertTrue(error is TradeRuleError)
        assertTrue(error!!.message!!.contains("quedan los dos del lado de la ganancia"))
    }

    @Test
    fun `en short el tp va por debajo`() {
        val plan = TradeTpsl.planTpSl(long = false, price = 100.0, tp = 90.0, sl = 110.0)

        assertEquals(90.0, plan.tp!!, 0.0)
        assertEquals(110.0, plan.sl!!, 0.0)

        val error = runCatching {
            TradeTpsl.planTpSl(long = false, price = 100.0, tp = 110.0, sl = null)
        }.exceptionOrNull()
        assertTrue(error!!.message!!.contains("por debajo del precio actual"))
    }

    // --------------------------------------------------------- break_even_price
    @Test
    fun `el break-even long redondea hacia afuera y cubre entrada mas fee`() {
        // ideal = (100 + 1/10) / (1 - 1/1000) = 100.2002002 -> techo 100.21
        val be = TradeTpsl.breakEvenPrice(
            posicion(entry = 100.0, qty = 10.0, fee = 1.0, priceScale = 2),
            long = true
        )!!

        assertEquals(100.21, be.price, 1e-9)
        assertEquals(2.1, be.covers, 1e-9)
    }

    @Test
    fun `el break-even short redondea hacia abajo`() {
        // ideal = (100 - 0.1) / 1.001 = 99.8001998 -> suelo 99.80
        val be = TradeTpsl.breakEvenPrice(
            posicion(entry = 100.0, qty = 10.0, fee = 1.0, priceScale = 2),
            long = false
        )!!

        assertEquals(99.80, be.price, 1e-9)
        assertEquals(2.0, be.covers, 1e-9)
    }

    @Test
    fun `el funding ya cobrado entra en el break-even`() {
        val sinFund = TradeTpsl.breakEvenPrice(posicion(fee = 1.0), long = true)!!
        val conFund = TradeTpsl.breakEvenPrice(posicion(fee = 1.0, funding = 2.0), long = true)!!

        assertTrue(conFund.price > sinFund.price)
    }

    @Test
    fun `sin posicion no hay break-even`() {
        assertNull(TradeTpsl.breakEvenPrice(posicion(qty = 0.0), long = true))
    }

    // -------------------------------------------------------------- mark price
    @Test
    fun `el precio de marca sale del pnl`() {
        val marca = TradeTpsl.markFromPnl(posicion(qty = 10.0, pnl = 5.0), long = true)

        assertEquals(100.5, marca, 1e-9)
    }

    @Test
    fun `en short el precio de marca baja cuando el pnl sube`() {
        val marca = TradeTpsl.markFromPnl(posicion(qty = 10.0, pnl = 5.0, side = "SHORT"), long = false)

        assertEquals(99.5, marca, 1e-9)
    }
}
