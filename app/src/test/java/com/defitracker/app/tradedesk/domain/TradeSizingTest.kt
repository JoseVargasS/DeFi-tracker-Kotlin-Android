package com.defitracker.app.tradedesk.domain

import com.defitracker.app.tradedesk.domain.model.MarketContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

// Conversion del tamaño de la tarjeta a la unidad de cada broker.
// (V) mexc.py: size_to_vol · bitunix.py/bingx.py: size_to_qty
class TradeSizingTest {

    private val mexc = MarketContract(
        symbol = "BTC_USDT",
        baseCoin = "BTC",
        quoteCoin = "USDT",
        contractSize = 1.0,
        priceScale = 2,
        minVol = 1.0,
        volUnit = 1.0,
        volScale = 0
    )

    @Test
    fun `mexc cuenta contratos y baja al volUnit`() {
        // 100 USDT a 50 USDT son 2 contratos
        assertEquals(2.0, TradeSizing.mexcVol(mexc, 100.0, 50.0), 1e-12)
        // con el contractSize del par
        val pequeno = mexc.copy(contractSize = 0.001)
        assertEquals(2.0, TradeSizing.mexcVol(pequeno, 0.1, 50.0), 1e-12)
        // el floor deja la parte que no entra en un contrato
        assertEquals(1.0, TradeSizing.mexcVol(mexc, 60.0, 50.0), 1e-12)
        // el volUnit de 0.5 baja en pasos de medio
        assertEquals(1.5, TradeSizing.mexcVol(mexc.copy(volUnit = 0.5, volScale = 1), 80.0, 50.0), 1e-12)
    }

    @Test
    fun `mexc avisa cuando el tamaño no llega al minimo`() {
        try {
            TradeSizing.mexcVol(mexc, 10.0, 76000.0)
            fail("debia fallar")
        } catch (e: TradeSizing.TooSmall) {
            assertTrue(e.message!!.contains("Tamano muy chico"))
            assertTrue(e.message!!.contains("76000.00 USDT"))
        }
    }

    @Test
    fun `mexc avisa cuando el tamaño pasa el maximo`() {
        try {
            TradeSizing.mexcVol(mexc.copy(maxVol = 10.0), 1000.0, 50.0)
            fail("debia fallar")
        } catch (e: TradeSizing.TooSmall) {
            assertTrue(e.message!!.contains("Tamano muy grande"))
        }
    }

    @Test
    fun `bitunix y bingx bajan la cantidad al paso del par`() {
        // 100 USDT a 50000 son 0.002 BTC: con paso 0.001 son 2 pasos
        assertEquals(0.002, TradeSizing.qty(0.001, 8, 100.0, 50000.0), 1e-12)
        // el floor se lleva la parte que no entra en un paso
        assertEquals(0.001, TradeSizing.qty(0.001, 8, 75.0, 50000.0), 1e-12)
        // sin precio no hay cantidad
        assertEquals(0.0, TradeSizing.qty(0.001, 8, 100.0, 0.0), 0.0)
    }

    @Test
    fun `los decimales salen en texto plano, nunca en notacion cientifica`() {
        assertEquals("0.0001", TradeSizing.decimalText(0.0001, 8))
        assertEquals("1", TradeSizing.decimalText(1.0, 8))
        assertEquals("0.00001", TradeSizing.decimalText(0.00001, 8))
        assertEquals("68000.12", TradeSizing.priceText(68000.123, 2))
    }
}
