package com.defitracker.app.tradedesk.domain

import com.defitracker.app.tradedesk.domain.TradeBrokers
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
        side: String = "LONG",
        exchange: String = TradeBrokers.MEXC
    ) = TradePosition(
        exchange = exchange,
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
        // ideal = (100 + 1/10) / (1 - 1/1000) = 100.2002, +5 pb = 100.2503 -> techo 100.26
        val be = TradeTpsl.breakEvenPrice(
            posicion(entry = 100.0, qty = 10.0, fee = 1.0, priceScale = 2),
            long = true
        )!!

        assertEquals(100.26, be.price, 1e-9)
        assertEquals(2.6, be.covers, 1e-9)
    }

    @Test
    fun `el break-even short redondea hacia abajo`() {
        // ideal = (100 - 0.1) / 1.001 = 99.8002, -5 pb = 99.7503 -> suelo 99.75
        val be = TradeTpsl.breakEvenPrice(
            posicion(entry = 100.0, qty = 10.0, fee = 1.0, priceScale = 2),
            long = false
        )!!

        assertEquals(99.75, be.price, 1e-9)
        assertEquals(2.5, be.covers, 1e-9)
    }

    @Test
    fun `el colchon del break-even se puede subir por broker`() {
        val pos = posicion(entry = 100.0, qty = 10.0, fee = 1.0, priceScale = 2, exchange = TradeBrokers.BITUNIX)
        val base = TradeTpsl.breakEvenPrice(pos, long = true, slippagePct = TradeTpsl.BE_SLIPPAGE_PCT)!!
        val ancho = TradeTpsl.breakEvenPrice(
            pos,
            long = true,
            slippagePct = TradeTpsl.beSlippageFor(TradeBrokers.BITUNIX)
        )!!

        assertEquals(TradeTpsl.BE_SLIPPAGE_PCT, TradeTpsl.beSlippageFor(TradeBrokers.MEXC), 1e-12)
        assertEquals(0.0008, TradeTpsl.beSlippageFor(TradeBrokers.BITUNIX), 1e-12)
        assertEquals(0.0008, TradeTpsl.beSlippageFor(TradeBrokers.BINGX), 1e-12)
        // un broker desconocido cae al piso
        assertEquals(TradeTpsl.BE_SLIPPAGE_PCT, TradeTpsl.beSlippageFor("TV"), 1e-12)
        // mas colchon en LONG aleja el BE de la entrada
        assertTrue(ancho.price > base.price)
        assertTrue(ancho.covers > base.covers)
    }

    @Test
    fun `mas colchon tambien aleja el break-even del short`() {
        val pos = posicion(entry = 100.0, qty = 10.0, fee = 1.0, priceScale = 2, side = "SHORT")
        val base = TradeTpsl.breakEvenPrice(pos, long = false)!!
        val ancho = TradeTpsl.breakEvenPrice(pos, long = false, slippagePct = 0.002)!!

        // en SHORT el BE baja: mas colchon lo baja mas
        assertTrue(ancho.price < base.price)
        assertTrue(ancho.covers > base.covers)
    }

    @Test
    fun `sin colchon el break-even vuelve al valor de antes`() {
        val pos = posicion(entry = 100.0, qty = 10.0, fee = 1.0, priceScale = 2)
        val be = TradeTpsl.breakEvenPrice(pos, long = true, slippagePct = 0.0)!!

        assertEquals(100.21, be.price, 0.01)
    }

    @Test
    fun `el colchon del break-even se suma al precio y no al reves`() {
        val long = TradeTpsl.breakEvenPrice(posicion(qty = 10.0, priceScale = 2), long = true)!!
        val short = TradeTpsl.breakEvenPrice(posicion(qty = 10.0, priceScale = 2), long = false)!!

        // sin comision el ideal es la entrada: el colchon va del lado de la salida
        assertEquals(100.05, long.price, 0.01)
        assertTrue(long.price >= 100.05)
        assertEquals(99.95, short.price, 0.01)
        assertTrue(short.price <= 99.95)
        assertTrue(TradeTpsl.BE_SLIPPAGE_PCT > 0.0)
    }

    @Test
    fun `el break-even con priceScale 0 y 4 sigue redondeando hacia afuera`() {
        val entero = TradeTpsl.breakEvenPrice(
            posicion(entry = 100.0, qty = 10.0, fee = 1.0, priceScale = 0),
            long = true
        )!!
        assertEquals(101.0, entero.price, 1e-9)

        val fino = TradeTpsl.breakEvenPrice(
            posicion(entry = 100.0, qty = 10.0, fee = 1.0, priceScale = 4),
            long = false
        )!!
        assertEquals(99.7502, fino.price, 1e-9)
        assertEquals(10.0 * (100.0 - fino.price), fino.covers, 1e-9)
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

    // --------------------------------------------------------------- be disponible
    // El boton BE del chart se apaga con la misma guarda que usa el controller.
    @Test
    fun `be no esta disponible si el precio todavia no lo paso`() {
        // marca = entrada: el BE queda del lado de la ganancia y el broker lo rechaza
        assertNull(TradeTpsl.beAvailable(posicion()))
    }

    @Test
    fun `be esta disponible cuando el precio ya lo paso en long`() {
        val be = TradeTpsl.beAvailable(posicion().copy(markPrice = 101.0))

        assertEquals(100.05, be!!.price, 0.02)
    }

    @Test
    fun `be esta disponible cuando el precio ya lo paso en short`() {
        val be = TradeTpsl.beAvailable(posicion(side = "SHORT").copy(markPrice = 99.0))

        assertEquals(99.95, be!!.price, 0.02)
    }

    @Test
    fun `sin cantidad no hay be`() {
        assertNull(TradeTpsl.beAvailable(posicion(qty = 0.0).copy(markPrice = 200.0)))
    }
}
