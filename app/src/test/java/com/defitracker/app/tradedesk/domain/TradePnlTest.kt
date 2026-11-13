package com.defitracker.app.tradedesk.domain

import org.junit.Assert.assertEquals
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
}
