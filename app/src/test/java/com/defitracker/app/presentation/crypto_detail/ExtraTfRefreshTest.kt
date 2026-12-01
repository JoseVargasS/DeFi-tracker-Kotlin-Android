package com.defitracker.app.presentation.crypto_detail

import com.defitracker.app.core.Timeframes
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val HOUR_MS = 3_600_000L
private const val DAY_MS = 86_400_000L
// martes 2023-11-14T00:00:00Z
private const val BASE = 1_699_920_000_000L

// Los extras (confluencia SMC y MAs de otro TF) se piden una vez por bucket del TF
// superior. Sin esta regla un FVG/OB mitigado seguia activo durante horas.
class ExtraTfRefreshTest {

    @Test
    fun `sin registro previo se pide`() {
        assertTrue(extraTfNeedsRefresh(null, "1h", BASE))
    }

    @Test
    fun `dentro del mismo bucket no se pide`() {
        val bucket = Timeframes.bucketStartMs("1h", BASE)
        assertFalse(extraTfNeedsRefresh(bucket, "1h", BASE + 59 * 60_000L))
    }

    @Test
    fun `al cerrar el bucket se vuelve a pedir`() {
        val bucket = Timeframes.bucketStartMs("1h", BASE)
        assertTrue(extraTfNeedsRefresh(bucket, "1h", BASE + HOUR_MS))
    }

    @Test
    fun `la semana se refresca al pasar al lunes`() {
        // el ancla de 1w es lunes 00:00 UTC
        val monday = Timeframes.WEEK_MONDAY_ANCHOR_MS
        val bucket = Timeframes.bucketStartMs("1w", monday)
        // domingo: misma semana
        assertFalse(extraTfNeedsRefresh(bucket, "1w", monday + 6 * DAY_MS))
        // lunes siguiente
        assertTrue(extraTfNeedsRefresh(bucket, "1w", monday + 7 * DAY_MS))
    }

    @Test
    fun `el mes se refresca el dia 1 UTC`() {
        val bucket = Timeframes.bucketStartMs("1mo", BASE)
        assertFalse(extraTfNeedsRefresh(bucket, "1mo", BASE + 15 * DAY_MS))
        assertTrue(extraTfNeedsRefresh(bucket, "1mo", BASE + 31 * DAY_MS))
    }
}
