package com.defitracker.app.tradedesk.domain

import com.defitracker.app.tradedesk.domain.model.MarketContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Parseo de los formularios: tarjeta y editor de orden. Sin pantallas.
// (V) tests/test_forms.py
class TradeFormsTest {

    private val mexc = MarketContract(
        symbol = "BTC_USDT", baseCoin = "BTC", quoteCoin = "USDT",
        contractSize = 0.001, minVol = 2.0, volUnit = 1.0
    )
    private val bitunix = MarketContract(
        symbol = "BTCUSDT", baseCoin = "BTC", quoteCoin = "USDT",
        contractSize = 1.0, qtyStep = 0.0001
    )
    private val bingx = MarketContract(
        symbol = "BTC-USDT", baseCoin = "BTC", quoteCoin = "USDT",
        contractSize = 1.0, minQty = 0.0001, minNotional = 2.0
    )

    @Test
    fun `la tarjeta arma el formulario`() {
        val form = TradeForms.cardForm(
            "BTC_USDT", "10", "5", "", "", "Aislado", "Margen", null
        )!!

        assertEquals("BTC_USDT", form.symbol)
        assertEquals(10, form.lev)
        assertEquals(5.0, form.size, 0.0)
        assertEquals(50.0, form.notional, 0.0)
        assertEquals(1, form.openType)
        assertNull(form.price)
    }

    @Test
    fun `la tarjeta usa el nocional en modo nocional`() {
        val form = TradeForms.cardForm(
            "BTC_USDT", "10", "120", "", "", "Aislado", "Nocional", null
        )!!

        assertEquals(120.0, form.notional, 0.0)
    }

    @Test
    fun `la tarjeta rechaza texto o tamano vacio`() {
        assertNull(TradeForms.cardForm("BTC_USDT", "10", "", "", "", "Aislado", "Margen", null))
        assertNull(TradeForms.cardForm("BTC_USDT", "10", "5", "abc", "", "Aislado", "Margen", null))
        assertNull(TradeForms.cardForm("BTC_USDT", "0", "5", "", "", "Aislado", "Margen", null))
    }

    @Test
    fun `la tarjeta pasa el precio limite`() {
        val form = TradeForms.cardForm(
            "BTC_USDT", "10", "5", "110,000", "90,000", "Cruzado", "Margen", 99.5
        )!!

        assertEquals(99.5, form.price!!, 0.0)
        assertEquals(2, form.openType)
        assertEquals(110000.0, form.tp!!, 0.0)
        assertEquals(90000.0, form.sl!!, 0.0)
    }

    @Test
    fun `el editor de orden parsea y valida`() {
        assertNotNull(TradeForms.orderValues("10", "500", "104,200.0", "", ""))
        assertNotNull(TradeForms.orderValues("10", "0.0001", "104200", "", ""))
        assertNull(TradeForms.orderValues("0", "500", "104200", "", ""))
        assertNull(TradeForms.orderValues("10", "0", "104200", "", ""))
        assertNull(TradeForms.orderValues("10", "500", "", "", ""))
        assertNull(TradeForms.orderValues("10", "500", "104200", "-1", ""))
    }

    @Test
    fun `los limites del editor respetan unidades y pasos por broker`() {
        val limitesMexc = TradeForms.orderLimits(TradeBrokers.MEXC, mexc)
        assertEquals("contratos", limitesMexc.unit)
        assertEquals(2.0, limitesMexc.min, 0.0)
        assertEquals(1.0, limitesMexc.step, 0.0)
        assertEquals(0.0, limitesMexc.minNotional, 0.0)

        val limitesBitunix = TradeForms.orderLimits(TradeBrokers.BITUNIX, bitunix)
        assertEquals("BTC", limitesBitunix.unit)
        assertEquals(0.0001, limitesBitunix.min, 1e-12)
        assertEquals(0.0001, limitesBitunix.step, 1e-12)
        assertEquals(0.0, limitesBitunix.minNotional, 0.0)

        val limitesBingx = TradeForms.orderLimits(TradeBrokers.BINGX, bingx)
        assertEquals("BTC", limitesBingx.unit)
        assertEquals(0.0001, limitesBingx.min, 1e-12)
        assertEquals(0.0001, limitesBingx.step, 1e-12)
        assertEquals(2.0, limitesBingx.minNotional, 0.0)
    }

    @Test
    fun `el editor rechaza tamano bajo minimo o fuera del paso`() {
        assertTrue(TradeForms.orderMeetsMinimum(2.0, 1000.0, TradeBrokers.MEXC, mexc))
        assertTrue(!TradeForms.orderMeetsMinimum(1.0, 1000.0, TradeBrokers.MEXC, mexc))
        assertTrue(TradeForms.orderMeetsMinimum(0.0002, 60000.0, TradeBrokers.BITUNIX, bitunix))
        assertTrue(!TradeForms.orderMeetsMinimum(0.00015, 60000.0, TradeBrokers.BITUNIX, bitunix))
        assertTrue(TradeForms.orderMeetsMinimum(0.0001, 60000.0, TradeBrokers.BINGX, bingx))
        assertTrue(!TradeForms.orderMeetsMinimum(0.0001, 10000.0, TradeBrokers.BINGX, bingx))
    }

    @Test
    fun `el volumen a cerrar respeta el paso y el cierre total`() {
        // 100 % devuelve la posicion exacta
        assertEquals(0.0003, TradeForms.closeVolume(0.0003, 100.0, 0.0001), 1e-12)
        // parcial con paso 1: 50 % de 7 contratos son 3
        assertEquals(3.0, TradeForms.closeVolume(7.0, 50.0, 1.0), 1e-12)
        // parcial con paso 0.0001: no se va a 0
        assertEquals(0.0001, TradeForms.closeVolume(0.0003, 50.0, 0.0001), 1e-12)
        // 0 % y posicion vacia
        assertEquals(0.0, TradeForms.closeVolume(7.0, 0.0, 1.0), 1e-12)
        assertEquals(0.0, TradeForms.closeVolume(0.0, 50.0, 1.0), 1e-12)
    }
}
