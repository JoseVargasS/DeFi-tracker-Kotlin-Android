package com.defitracker.app.tradedesk.domain

import com.defitracker.app.tradedesk.domain.model.TradePosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// Neto de una operacion del historial: PnL realizado menos la fee cobrada.
// (V) tests/test_pnl.py
class TradePnlTest {

    @Test
    fun `descuenta la fee`() {
        assertEquals(8.5, TradePnl.netOperation(10.0, 1.5), 1e-12)
    }

    @Test
    fun `sin fee el neto es el pnl`() {
        assertEquals(3.25, TradePnl.netOperation(3.25, 0.0), 1e-12)
    }

    @Test
    fun `un rebate suma`() {
        // fee negativa = rebate: el neto queda por encima del PnL
        assertEquals(2.5, TradePnl.netOperation(2.0, -0.5), 1e-12)
    }

    @Test
    fun `perdida con fee`() {
        assertEquals(-4.25, TradePnl.netOperation(-4.0, 0.25), 1e-12)
    }

    @Test
    fun `conserva los decimales del pnl`() {
        // la resta no redondea: el formato a 4 decimales lo hace la vista
        assertEquals(0.123455, TradePnl.netOperation(0.123456, 0.000001), 1e-12)
    }

    // ------------------------------------------- ROI sobre el margen inicial
    // Números de una posición real de Bitunix: 0,0336 BTC a 59.351,8 con 8x, aunque se le
    // haya agregado margen a mano para alejar la liquidación. El broker da -5,76 %.
    private fun bitunix(
        pnl: Double = -14.3606,
        fee: Double = 0.0,
        funding: Double = 0.0,
        leverage: Int = 8
    ) = TradePosition(
        exchange = TradeBrokers.BITUNIX,
        symbol = "BTCUSDT",
        side = "SHORT",
        qty = 0.0336,
        entryPrice = 59_351.8,
        markPrice = 59_351.8,
        pnl = pnl,
        leverage = leverage,
        liqPrice = 0.0,
        marginMode = "Aislado",
        tp = 0.0,
        sl = 0.0,
        positionId = "1",
        fee = fee,
        funding = funding,
        openedAt = 0L
    )

    @Test
    fun `el margen inicial es el nocional entre el apalancamiento`() {
        assertEquals(249.2775, TradePnl.initialMargin(bitunix()), 0.001)
    }

    @Test
    fun `sin apalancamiento no hay margen inicial`() {
        assertEquals(0.0, TradePnl.initialMargin(bitunix(leverage = 0)), 1e-12)
        assertNull(TradePnl.roiPct(bitunix(leverage = 0), 59_351.8))
    }

    @Test
    fun `el neto descuenta comision y funding`() {
        val position = bitunix(fee = 1.0, funding = 0.5)
        assertEquals(-15.8606, TradePnl.net(position, 59_351.8), 1e-9)
    }

    @Test
    fun `el roi coincide con el del broker`() {
        assertEquals(-5.7609, TradePnl.roiPct(bitunix(), 59_351.8)!!, 0.001)
    }

    @Test
    fun `lo que se pinta lleva el signo de la app del broker`() {
        // BingX y Bitunix firman como el income: comision pagada en rojo y
        // financiamiento recibido en verde, igual que en sus apps
        assertEquals(-0.997, TradePnl.visto(TradeBrokers.BINGX, 0.997), 1e-9)
        assertEquals(0.635, TradePnl.visto(TradeBrokers.BINGX, -0.635), 1e-9)
        assertEquals(-0.635, TradePnl.visto(TradeBrokers.BITUNIX, 0.635), 1e-9)
        // MEXC lo manda como costo positivo: se pide tal cual
        assertEquals(0.12, TradePnl.visto(TradeBrokers.MEXC, 0.12), 1e-9)
    }

    @Test
    fun `un financiamiento recibido suma al neto`() {
        // Bitunix lo manda firmado (+0,6354 = te pagaron): guardado como costo
        // negativo, el neto lo suma en vez de restarlo
        val position = bitunix(fee = 0.0, funding = -0.6354)
        val conCero = bitunix(fee = 0.0, funding = 0.0)

        assertEquals(
            TradePnl.net(conCero, 59_351.8) + 0.6354,
            TradePnl.net(position, 59_351.8),
            1e-9
        )
        // y se pinta positivo, como la app de Bitunix
        assertEquals(0.6354, TradePnl.visto(TradeBrokers.BITUNIX, position.funding), 1e-9)
    }
}
