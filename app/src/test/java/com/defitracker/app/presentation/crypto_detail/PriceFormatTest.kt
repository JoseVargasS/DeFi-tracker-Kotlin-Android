package com.defitracker.app.presentation.crypto_detail

import com.defitracker.app.core.fmtPulsePrice
import com.defitracker.app.core.formatAxisPrice
import com.defitracker.app.core.formatCompactVol
import com.defitracker.app.core.formatPriceForChart
import com.defitracker.app.core.formatRepositoryPrice
import com.defitracker.app.core.formatTokenAmount
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Test

class PriceFormatTest {
    @Test
    fun `price formatter handles zero small large and compact bands`() {
        assertEquals("0.00", formatPriceForChart(0.0))
        assertEquals("0.12345679", formatPriceForChart(0.123456789))
        assertEquals("0.123456", formatPriceForChart(0.123456, extended = true))
        assertEquals("1.20", formatPriceForChart(1.2))
        assertEquals("1,000.00", formatPriceForChart(1_000.0))
        assertEquals("1.00B", formatPriceForChart(1_000_000_000.0))
        assertEquals("1.00T", formatPriceForChart(1_000_000_000_000.0))
    }

    @Test
    fun `sub-dollar prices keep six decimals until they lose resolution`() {
        // 0.0001 y arriba: la banda de siempre no se mueve
        assertEquals("0.000500", formatPriceForChart(0.0005, extended = true))
        assertEquals("0.000500", formatRepositoryPrice(0.0005))
        // abajo de 0.0001 se abren a 8 pa' que PEPE no se vea congelao
        assertEquals("0.00000812", formatPriceForChart(0.00000812, extended = true))
        assertEquals("0.00000812", formatRepositoryPrice(0.00000812))
        // precio sin cargar conserva su banda
        assertEquals("0.000000", formatRepositoryPrice(0.0))
    }

    @Test
    fun `axis formatter follows reference precision and volume formatter uses suffixes`() {
        assertEquals("1.23", formatAxisPrice(1.234, 2.5))
        assertEquals("0.123457", formatAxisPrice(0.1234567, 0.123456))
        assertEquals("1.25K", formatCompactVol(1_250.0))
        assertEquals("2.00M", formatCompactVol(2_000_000.0))
        assertEquals("-2.00B", formatCompactVol(-2_000_000_000.0))
        assertEquals("999.00", formatCompactVol(999.0))
    }

    @Test
    fun `pulse and repository formatters preserve their existing policies`() {
        assertEquals("--", fmtPulsePrice(Double.NaN))
        assertEquals("1.2", fmtPulsePrice(1.2))
        assertEquals("1,000.1", fmtPulsePrice(1_000.1))
        assertEquals("0.100000", formatRepositoryPrice(0.1))
        assertEquals("1.2000", formatRepositoryPrice(1.2))
        assertEquals("10.00", formatRepositoryPrice(10.0))
    }

    @Test
    fun `token amount keeps dust visible and normalizes whole numbers`() {
        // polvo: antes la wallet lo aplastaba a 0,0000 con un %.4f fijo
        assertEquals("<0.000001", formatTokenAmount(BigDecimal("0.00000012")))
        assertEquals("9.00", formatTokenAmount(BigDecimal("9")))
        assertEquals("1,000.00", formatTokenAmount(BigDecimal("1000")))
        assertEquals("0", formatTokenAmount(BigDecimal("0")))
    }
}
