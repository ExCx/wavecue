package com.wavecue.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class SilenceRegionTest {

    @Test
    fun shortGapIsFlaggedAtItsMidpoint() {
        assertEquals(1_500L, SilenceRegion(1_000L, 2_000L).flagTimeMs)
        assertEquals(2_500L, SilenceRegion(1_000L, 4_000L).flagTimeMs)
    }

    @Test
    fun longGapIsFlaggedTwoSecondsBeforeItsEnd() {
        assertEquals(15_000L, SilenceRegion(12_000L, 17_000L).flagTimeMs)
        assertEquals(8_000L, SilenceRegion(0L, 10_000L).flagTimeMs)
    }
}
