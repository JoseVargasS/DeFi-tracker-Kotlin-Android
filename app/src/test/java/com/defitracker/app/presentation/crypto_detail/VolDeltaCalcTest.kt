package com.defitracker.app.presentation.crypto_detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VolDeltaCalcTest {
    @Test
    fun deltaIsBuyMinusSellAndKeepsCandleIndices() {
        val delta = calculateVolDelta(
            buy = listOf(2L to 8.0, 4L to 3.0),
            sell = listOf(2L to 5.0, 4L to 7.0)
        )

        assertEquals(listOf(2L to 3.0, 4L to -4.0), delta)
    }

    @Test
    fun withoutTakerThereAreNoBars() {
        assertTrue(calculateVolDelta(emptyList(), emptyList()).isEmpty())
    }

    @Test
    fun aCandleMissingOnOneSideStillCounts() {
        val delta = calculateVolDelta(buy = listOf(3L to 5.0), sell = emptyList())

        assertEquals(listOf(3L to 5.0), delta)
    }
}
