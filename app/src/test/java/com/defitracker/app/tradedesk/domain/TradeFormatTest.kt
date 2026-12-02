package com.defitracker.app.tradedesk.domain

import org.junit.Assert.assertEquals
import org.junit.Test

// Formatos numericos: una sola fuente de verdad para lo que se pinta.
// (V) tests/test_theme.py
class TradeFormatTest {

    @Test
    fun `formatos base`() {
        assertEquals("+12.4021", TradeFormat.pnl(12.40213))
        assertEquals("-3.1500", TradeFormat.pnl(-3.15))
        assertEquals("0.1995", TradeFormat.fee(0.199533256))
        assertEquals("-0.9971", TradeFormat.feeSigned(-0.99711024))
        assertEquals("+0.6354", TradeFormat.feeSigned(0.63539994))
        assertEquals("+0.0000", TradeFormat.feeSigned(0.0))
        assertEquals("502.81", TradeFormat.usdt(502.81124404))
        assertEquals("+502.81", TradeFormat.usdt(502.81, sign = true))
        assertEquals("127", TradeFormat.qty(127.0))
        assertEquals("-3.92%", TradeFormat.pct(-3.92))
        assertEquals("0.20%", TradeFormat.share(0.2))
        assertEquals("<0.01%", TradeFormat.share(0.002))
        assertEquals("0.00%", TradeFormat.share(0.0))
    }

    @Test
    fun `el precio tiene reglas por magnitud`() {
        assertEquals("78,632.6", TradeFormat.price(78632.6))
        assertEquals("2,239.1", TradeFormat.price(2239.1))
        assertEquals("999.50", TradeFormat.price(999.5))
        assertEquals("0.07745", TradeFormat.price(0.07745))
    }

    @Test
    fun `el precio exacto respeta la escala del contrato`() {
        // el precio de una orden limite se muestra tal como se envia
        assertEquals("2,246.39", TradeFormat.priceExact(2246.394, 2))
        assertEquals("2,246", TradeFormat.priceExact(2246.394, 0))
        assertEquals("0.000123", TradeFormat.priceExact(0.00012345, 6))
        assertEquals("5.00000000", TradeFormat.priceExact(5.0, 8))
        assertEquals("0.00", TradeFormat.priceExact(0.0, 2))
    }
}
