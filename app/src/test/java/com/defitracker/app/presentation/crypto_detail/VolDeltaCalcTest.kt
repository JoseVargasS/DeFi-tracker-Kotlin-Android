package com.defitracker.app.presentation.crypto_detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VolDeltaCalcTest {
    @Test
    fun deltaIsBuyMinusSellAndKeepsCandleIndices() {
        val series = calculateVolDelta(
            buy = listOf(2L to 8.0, 4L to 3.0),
            sell = listOf(2L to 5.0, 4L to 7.0)
        )

        assertEquals(listOf(2L to 3.0, 4L to -4.0), series.delta)
        assertTrue(series.average.isEmpty())
    }

    @Test
    fun averageStartsAfterTwentyContiguousBarsAndResetsAcrossGaps() {
        val buy = (0L..19L).map { it to 3.0 }
        val sell = (0L..19L).map { it to 1.0 }
        val firstWindow = calculateVolDelta(buy, sell)

        assertEquals(listOf(19L to 2.0), firstWindow.average)

        val withGap = calculateVolDelta(
            buy = (0L..19L).filter { it != 10L }.map { it to 3.0 },
            sell = (0L..19L).filter { it != 10L }.map { it to 1.0 }
        )
        assertTrue(withGap.average.isEmpty())
    }
}
