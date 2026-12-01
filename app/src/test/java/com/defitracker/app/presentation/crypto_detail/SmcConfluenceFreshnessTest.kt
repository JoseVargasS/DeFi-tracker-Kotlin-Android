package com.defitracker.app.presentation.crypto_detail

import com.defitracker.app.core.CandleData
import com.defitracker.app.core.SmcZone
import com.defitracker.app.core.SmcZoneKind
import com.defitracker.app.core.detectFvgConfluenceMultiTF
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Los extras de TF superior se congelaban al cargar: un FVG de 1h/4h mitigado despues
// seguia generando confluencia durante horas. Con extras frescos la zona mitigada no
// produce banda (detectFvg la descarta), y con la foto vieja si.
class SmcConfluenceFreshnessTest {

    private fun candle(index: Int, high: Double, low: Double, close: Double) =
        testCandle(index, open = close, high = high, low = low, close = close)

    // FVG alcista propio de 10 a 13, activo
    private val ownFvg = SmcZone(
        startIdx = 0,
        endIdx = 20,
        top = 13.0,
        bottom = 10.0,
        bullish = true,
        kind = SmcZoneKind.FVG,
        mitigated = false
    )

    // TF superior: imbalance 10..12 en las velas 0-2
    private fun higher(mitigated: Boolean): List<CandleData> {
        val out = MutableList(8) { i ->
            candle(i, high = 13.0, low = 12.0, close = 12.5)
        }
        out[0] = candle(0, high = 10.0, low = 9.0, close = 9.5)
        out[1] = candle(1, high = 11.0, low = 10.0, close = 10.5)
        out[2] = candle(2, high = 13.0, low = 12.0, close = 12.5)
        if (mitigated) {
            // el precio vuelve a cubrir todo el gap: la zona queda mitigada
            out[7] = candle(7, high = 13.0, low = 9.0, close = 9.5)
        }
        return out
    }

    @Test
    fun `a higher TF zone mitigated later stops producing confluence`() {
        val stale = detectFvgConfluenceMultiTF(listOf(ownFvg), mapOf("4h" to higher(false)))
        val fresh = detectFvgConfluenceMultiTF(listOf(ownFvg), mapOf("4h" to higher(true)))

        assertTrue(stale.isNotEmpty())
        assertTrue(fresh.isEmpty())
    }

    @Test
    fun `the own OB marks the confluence band only when it exists`() {
        val higher = mapOf("4h" to higher(false))
        val ownOb = SmcZone(
            startIdx = 0,
            endIdx = 20,
            top = 12.0,
            bottom = 10.5,
            bullish = true,
            kind = SmcZoneKind.ORDER_BLOCK,
            mitigated = false
        )

        val withoutOb = detectFvgConfluenceMultiTF(listOf(ownFvg), higher)
        val withOb = detectFvgConfluenceMultiTF(listOf(ownFvg, ownOb), higher)

        assertFalse(withoutOb.single().hasOb)
        assertTrue(withOb.single().hasOb)
    }
}
