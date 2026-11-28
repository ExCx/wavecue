package com.wavecue.core.model

import kotlin.random.Random

/** Pure helpers for turning flag markers into bounded playback segments. */
object SegmentPlayback {
    data class Segment(val startMs: Long, val endMs: Long)

    /**
     * Each flag starts a segment that runs until the next flag (or the end of
     * the track). Flags are sorted, duplicates collapsed, and markers past the
     * end of the media are ignored.
     */
    fun segments(flags: List<FlagItem>, durationMs: Long): List<Segment> {
        if (durationMs <= 0L) return emptyList()
        val points = flags
            .asSequence()
            .map { it.timeMs }
            .filter { it in 0L until durationMs }
            .sorted()
            .distinct()
            .toList()
        return points.mapIndexed { index, start ->
            val end = points.getOrNull(index + 1) ?: durationMs
            Segment(start, maxOf(end, start + 1L))
        }
    }

    fun shuffled(segments: List<Segment>, random: Random = Random.Default): List<Segment> =
        segments.shuffled(random)
}
