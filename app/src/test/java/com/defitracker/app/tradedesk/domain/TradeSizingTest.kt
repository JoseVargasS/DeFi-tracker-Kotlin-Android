package com.defitracker.app.tradedesk.domain

import com.defitracker.app.tradedesk.domain.model.MarketContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    // ---------------------------------------------------------- liquidacion
    @Test
    fun `mmrFor usa la del contrato y cae a 0,005 cuando no viene`() {
        val sin = MarketContract("BTCUSDT", "BTC", "USDT")
        val con = MarketContract("BTCUSDT", "BTC", "USDT", maintenanceMarginRate = 0.01)
        assertEquals(0.005, TradeSizing.mmrFor(null), 1e-12)
        assertEquals(0.005, TradeSizing.mmrFor(sin), 1e-12)
        assertEquals(0.01, TradeSizing.mmrFor(con), 1e-12)
        // una tasa negativa o cero no tiene sentido: se ignora
        val rota = MarketContract("BTCUSDT", "BTC", "USDT", maintenanceMarginRate = 0.0)
        assertEquals(0.005, TradeSizing.mmrFor(rota), 1e-12)
    }

    @Test
    fun `mas mantenimiento acerca la liquidacion a la entrada`() {
        val largo = TradeSizing.liquidation(100.0, long = true, leverage = 10, crossed = false, mmr = 0.005)!!
        val largoCaro = TradeSizing.liquidation(100.0, long = true, leverage = 10, crossed = false, mmr = 0.02)!!
        // en long la liquidacion sube hacia la entrada
        assertTrue(largoCaro > largo)
        val corto = TradeSizing.liquidation(100.0, long = false, leverage = 10, crossed = false, mmr = 0.005)!!
        val cortoCaro = TradeSizing.liquidation(100.0, long = false, leverage = 10, crossed = false, mmr = 0.02)!!
        // en short baja hacia la entrada
        assertTrue(cortoCaro < corto)
    }

    @Test
    fun `la liquidacion aislada baja en long y sube en short`() {
        // 100 a 10x: 100 * (1 - 1/10 + 0,005) = 90,5
        assertEquals(90.5, TradeSizing.liquidation(100.0, long = true, leverage = 10, crossed = false)!!, 1e-9)
        // 100 * (1 + 0,1 - 0,005) = 109,5
        assertEquals(109.5, TradeSizing.liquidation(100.0, long = false, leverage = 10, crossed = false)!!, 1e-9)
    }

    @Test
    fun `mas apalancamiento acerca la liquidacion a la entrada`() {
        val largo10 = TradeSizing.liquidation(100.0, true, 10, false)!!
        val largo100 = TradeSizing.liquidation(100.0, true, 100, false)!!
        assertTrue(largo100 > largo10)
    }

    @Test
    fun `en cruzado no se puede estimar la liquidacion`() {
        assertNull(TradeSizing.liquidation(100.0, true, 10, crossed = true))
        assertNull(TradeSizing.liquidation(0.0, true, 10, crossed = false))
        assertNull(TradeSizing.liquidation(100.0, true, 0, crossed = false))
    }
}
