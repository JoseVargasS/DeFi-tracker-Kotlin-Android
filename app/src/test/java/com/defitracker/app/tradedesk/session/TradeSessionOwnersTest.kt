package com.defitracker.app.tradedesk.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import com.defitracker.app.tradedesk.domain.TradeBrokers

class TradeSessionOwnersTest {
    @Test fun `adquirir y soltar propietarios mantiene una sola sesión`() {
        val owners = TradeSessionOwners()
        val chart = Any()
        val desk = Any()

        assertTrue(owners.acquire(chart, TradeSessionMode.CHART))
        assertFalse(owners.acquire(chart, TradeSessionMode.CHART))
        assertEquals(1, owners.count())
        assertTrue(owners.acquire(desk, TradeSessionMode.FULL))
        assertTrue(owners.hasFullOwner())
        assertTrue(owners.release(desk))
        assertFalse(owners.hasFullOwner())
        assertTrue(owners.hasOwners())
        assertTrue(owners.release(chart))
        assertFalse(owners.hasOwners())
    }

    @Test fun `gate comparte el limite de BingX y su reintento separado`() {
        val gate = TradeOrdersPollGate()
        assertTrue(gate.claim(TradeBrokers.BINGX, 1_000L))
        gate.complete(TradeBrokers.BINGX, true, 1_000L)
        assertFalse(gate.claim(TradeBrokers.BINGX, 15_999L))
        assertTrue(gate.claim(TradeBrokers.BINGX, 16_000L))
        gate.complete(TradeBrokers.BINGX, false, 16_000L)
        assertFalse(gate.claim(TradeBrokers.BINGX, 45_999L))
        assertTrue(gate.claim(TradeBrokers.BINGX, 46_000L))
        gate.abandon(TradeBrokers.BINGX, 46_001L)
        assertTrue(gate.claim(TradeBrokers.BINGX, 46_001L))
    }
}
