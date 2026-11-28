package com.wavecue.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SegmentPlaybackTest {
    private fun flag(id: Long, timeMs: Long) =
        FlagItem(id, trackId = 1L, timeMs = timeMs, title = "Flag $id")

    @Test
    fun segmentsAreSortedAndPartitionTheTrack() {
        val segments = SegmentPlayback.segments(
            listOf(flag(1, 6_000L), flag(2, 2_000L), flag(3, 9_000L)),
            durationMs = 12_000L,
        )
        assertEquals(
            listOf(
                SegmentPlayback.Segment(2_000L, 6_000L),
                SegmentPlayback.Segment(6_000L, 9_000L),
                SegmentPlayback.Segment(9_000L, 12_000L),
            ),
            segments,
        )
    }

    @Test
    fun duplicateAndOutOfRangeFlagsAreIgnored() {
        val segments = SegmentPlayback.segments(
            listOf(flag(1, 3_000L), flag(2, 3_000L), flag(3, 20_000L), flag(4, -1L)),
            durationMs = 10_000L,
        )
        assertEquals(listOf(SegmentPlayback.Segment(3_000L, 10_000L)), segments)
    }

    @Test
    fun noFlagsOrNoDurationYieldsNoSegments() {
        assertTrue(SegmentPlayback.segments(emptyList(), 10_000L).isEmpty())
        assertTrue(SegmentPlayback.segments(listOf(flag(1, 1_000L)), 0L).isEmpty())
    }

    @Test
    fun shufflingPreservesEverySegment() {
        val segments = (1..20).map { SegmentPlayback.Segment(it * 1_000L, (it + 1) * 1_000L) }
        val shuffled = SegmentPlayback.shuffled(segments, Random(42))
        assertEquals(segments.size, shuffled.size)
        assertEquals(segments.toSet(), shuffled.toSet())
        assertTrue(shuffled != segments)
    }
}
