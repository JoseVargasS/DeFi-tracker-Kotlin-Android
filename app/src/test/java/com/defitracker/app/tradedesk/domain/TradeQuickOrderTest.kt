package com.defitracker.app.tradedesk.domain

import com.defitracker.app.tradedesk.domain.model.TradePosition
import com.defitracker.app.tradedesk.domain.model.MarketContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TradeQuickOrderTest {
    private fun position(side: String, contractSize: Double, mark: Double = 100.0, pnl: Double = 0.0) =
        TradePosition(
            exchange = "MEXC", symbol = "BTC_USDT", side = side, qty = 10.0,
            entryPrice = 100.0, markPrice = mark, pnl = pnl, leverage = 10,
            liqPrice = 0.0, marginMode = "Aislado", tp = 0.0, sl = 0.0,
            positionId = "1", fee = 0.0, funding = 0.0, margin = 50.0,
            openedAt = 0L, contractSize = contractSize
        )

    @Test fun `PnL vivo respeta lado y tamaño del contrato`() {
        assertEquals(0.01, TradePnl.unrealized(position("LONG", 0.0001), 110.0), 1e-9)
        assertEquals(-0.01, TradePnl.unrealized(position("SHORT", 0.0001), 110.0), 1e-9)
        assertEquals(100.0, TradePnl.unrealized(position("LONG", 1.0), 110.0), 1e-9)
        assertEquals(-100.0, TradePnl.unrealized(position("SHORT", 1.0), 110.0), 1e-9)
    }

    @Test fun `PnL vivo conserva ajuste del broker`() {
        assertEquals(102.0, TradePnl.live(position("LONG", 1.0, mark = 110.0, pnl = 2.0), 120.0), 1e-9)
    }

    @Test fun `formulario rapido calcula margen por apalancamiento`() {
        val form = TradeForms.cardForm("BTC_USDT", "10", "25", "", "", "Aislado", "Margen", null)!!
        assertEquals(250.0, form.notional, 0.0)
        val contract = MarketContract("BTC_USDT", "BTC", "USDT", contractSize = 0.0001, minVol = 1.0, volUnit = 1.0)
        assertEquals(50.0, TradeSizing.mexcVol(contract, form.notional, 50_000.0), 0.0)
    }

    @Test fun `conversión de símbolo para cada broker`() {
        assertEquals("BTC_USDT", TradeSymbols.mexc("BTCUSDT"))
        assertEquals("BTCUSDT", TradeSymbols.bitunix("BTC_USDT"))
        assertEquals("BTC-USDT", TradeSymbols.bingx("BTCUSDT"))
    }

    @Test fun `break even válido o no según los datos de la posición`() {
        assertNotNull(TradeTpsl.breakEvenPrice(position("LONG", 1.0), true))
        assertNull(TradeTpsl.breakEvenPrice(position("LONG", 0.0), true))
        assertNull(TradeTpsl.breakEvenPrice(position("LONG", 1.0).copy(fee = 1_000.0), true))
    }

    @Test fun `orden rapida arma un item por broker con el mismo margen`() {
        val items = QuickOrderForms.items(
            brokers = listOf(TradeBrokers.MEXC, TradeBrokers.BITUNIX, TradeBrokers.BINGX),
            symbol = "BTCUSDT",
            side = "LONG",
            leverage = "10",
            margin = "25",
            marginMode = "Aislado",
            limitPrice = null
        )
        assertEquals(3, items.size)
        assertEquals("BTC_USDT", items[0].symbol)
        assertEquals("BTCUSDT", items[1].symbol)
        assertEquals("BTC-USDT", items[2].symbol)
        assertEquals(0, items[0].index)
        assertEquals(1, items[1].index)
        assertEquals(2, items[2].index)
        assertEquals(250.0, items[0].form.notional, 0.0)
        assertEquals(250.0, items[1].form.notional, 0.0)
        assertEquals(250.0, items[2].form.notional, 0.0)
        assertEquals(10, items[0].form.lev)
        assertEquals(1, items[0].form.openType)
        assertNull(items[0].form.price)
    }

    @Test fun `orden rapida en limite lleva el precio y el modo cruzado`() {
        val items = QuickOrderForms.items(
            brokers = listOf(TradeBrokers.MEXC),
            symbol = "BTCUSDT",
            side = "SHORT",
            leverage = "5",
            margin = "10",
            marginMode = "Cruzado",
            limitPrice = 59_000.0
        )
        assertEquals(1, items.size)
        assertEquals("SHORT", items[0].side)
        assertEquals(59_000.0, items[0].form.price!!, 0.0)
        assertEquals(2, items[0].form.openType)
        assertEquals("Cruzado", items[0].form.marginMode)
    }

    @Test fun `override de modo por broker pisa al compartido`() {
        val items = QuickOrderForms.items(
            brokers = listOf(TradeBrokers.MEXC, TradeBrokers.BITUNIX, TradeBrokers.BINGX),
            symbol = "BTCUSDT",
            side = "LONG",
            leverage = "10",
            margin = "25",
            marginMode = "Cruzado",
            limitPrice = null,
            // MEXC aislado, los otros dos se quedan con el compartido
            marginModeByBroker = mapOf(TradeBrokers.MEXC to "Aislado")
        )

        assertEquals("Aislado", items[0].form.marginMode)
        assertEquals(1, items[0].form.openType)
        assertEquals("Cruzado", items[1].form.marginMode)
        assertEquals(2, items[1].form.openType)
        assertEquals("Cruzado", items[2].form.marginMode)
    }

    @Test fun `orden rapida ignora brokers con formulario invalido`() {
        val items = QuickOrderForms.items(
            brokers = listOf(TradeBrokers.MEXC, TradeBrokers.BITUNIX),
            symbol = "BTCUSDT",
            side = "LONG",
            leverage = "0",
            margin = "10",
            marginMode = "Aislado",
            limitPrice = null
        )
        assertTrue(items.isEmpty())
    }

    @Test fun `modo de margen se traduce al valor de cada broker`() {
        assertEquals(1, TradeMarginModes.openType("Aislado"))
        assertEquals(2, TradeMarginModes.openType("Cruzado"))
        assertEquals("ISOLATION", TradeMarginModes.bitunix("Aislado"))
        assertEquals("CROSS", TradeMarginModes.bitunix("Cruzado"))
        assertEquals("ISOLATED", TradeMarginModes.bingx("Aislado"))
        assertEquals("CROSSED", TradeMarginModes.bingx("Cruzado"))
    }

    @Test fun `modo de margen del broker vuelve al texto de la UI`() {
        assertEquals("Aislado", TradeMarginModes.fromBitunix("ISOLATION"))
        assertEquals("Cruzado", TradeMarginModes.fromBitunix("cross"))
        assertEquals("Aislado", TradeMarginModes.fromBingx("ISOLATED"))
        assertEquals("Cruzado", TradeMarginModes.fromBingx("crossed"))
        // un valor raro nunca deja la UI en un estado sin seleccion
        assertEquals("Aislado", TradeMarginModes.fromBitunix(""))
        assertEquals("Aislado", TradeMarginModes.fromBingx("SEPARATE_ISOLATED"))
    }
}
