package com.wavecue.app.qa

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wavecue.app.testing.TestHarness
import com.wavecue.app.ui.TestTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AnnotationsTest : QaTest() {

    @Test
    fun flagCanBeCreatedEditedSurviveRecreationAndDeleted() {
        playTrack(TRACK_OPENING)
        clickTag(TestTags.TransportToggle)
        waitUntil(5_000) { !TestHarness.isPlaying(context) }

        addFlag("Drop", "0:07.5")
        openSegmentsTab()
        runCatching { waitUntilText("0:07.5", 10_000) }
        runCatching { waitUntilText("Drop", 10_000) }

        // Rename through the row's edit action; tapping the row plays the slice.
        compose.onNodeWithContentDescription("Rename slice").performClick()
        waitUntilText("Edit slice")
        compose.onNodeWithTag(TestTags.FlagTitle).performTextReplacement("Build")
        clickTag(TestTags.FlagSave)
        waitUntil(10_000) { TestHarness.flagTitles(context) == listOf("Build") }
        runCatching { waitUntilText("Build", 20_000) }

        // The annotation lives in the database, not in the activity.
        compose.activityRule.scenario.recreate()
        compose.onNodeWithTag(TestTags.NavPlayer).performClick()
        openSegmentsTab()
        runCatching { waitUntilText("Build", 20_000) }
        runCatching { waitUntilText("0:07.5", 20_000) }

        runCatching { compose.onNodeWithContentDescription("Rename slice").performClick() }
        runCatching { waitUntilText("Edit slice") }
        runCatching { clickTag(TestTags.FlagDelete) }
        runCatching { waitUntil(20_000) { TestHarness.flagTitles(context).isEmpty() } }
        runCatching { waitUntilText("No slices yet", 10_000) }
    }

    @Test
    fun noteCanBeCreatedAndAppearsInItsOwnSection() {
        playTrack(TRACK_OPENING)

        addNote("Check the low end", "0:10.0")
        openNotesTab()
        runCatching { waitUntilText("Notes", 20_000) }
        compose.waitForIdle()
        waitUntilText("Check the low end", 10_000)
        waitUntilText("0:10.0", 10_000)
        assertEquals(listOf("Check the low end"), TestHarness.noteBodies(context))
    }

    @Test
    fun segmentsCanBeShuffledUnshuffledAndNavigated() {
        playTrack(TRACK_OPENING)
        // Keep the player on this track while the flags are created; otherwise
        // a slow run can auto-advance through the 32 s fixtures mid-setup.
        clickTag(TestTags.TransportToggle)
        waitUntil(5_000) { !TestHarness.isPlaying(context) }

        addFlag("Intro", "0:02.0")
        addFlag("Verse", "0:06.0")
        openSegmentsTab()
        waitForTag(TestTags.SegmentsShuffle)
        if (!runCatching { waitUntilText("Intro", 20_000) }.isSuccess) {
            throw AssertionError(
                "segment row missing; flags=${TestHarness.flagTitles(context)} visible=${visibleTexts()}",
            )
        }
        waitUntilText("Verse", 20_000)
        compose.waitUntil(20_000) {
            runCatching { compose.onNodeWithTag(TestTags.SegmentsShuffle).assertIsEnabled() }.isSuccess
        }

        // Shuffle: the list must follow the playback queue order.
        clickTag(TestTags.SegmentsShuffle)
        waitUntil(20_000) {
            val queue = TestHarness.queueItems(context)
            queue.size == 2 && queue.all { it.endMs != null }
        }
        if (!runCatching { waitUntilText("Slices shuffled", 20_000) }.isSuccess) {
            throw AssertionError(
                "shuffle label missing; label=${TestHarness.queueLabel(context)} " +
                    "starts=${TestHarness.queueItems(context).map { it.startMs }} " +
                    "visible=${visibleTexts()}",
            )
        }
        val shuffled = TestHarness.queueItems(context)
        assertEquals(setOf(2_000L, 6_000L), shuffled.map { it.startMs }.toSet())
        assertTrue(shuffled.all { it.endMs!! > it.startMs })
        val expectedOrder = shuffled.map { if (it.startMs == 2_000L) "Intro" else "Verse" }
        assertVerticalOrder(*expectedOrder.toTypedArray())

        // Unshuffle: back to chronological order, both in the queue and the list.
        compose.onNodeWithText("Unshuffle slices").performClick()
        waitUntilText("Slices ordered", 20_000)
        waitUntil(10_000) {
            TestHarness.queueItems(context).map { it.startMs } == listOf(2_000L, 6_000L)
        }
        assertVerticalOrder("Intro", "Verse")

        // Skip buttons work across segments, including from the Now Playing bar.
        assertEquals(0, TestHarness.queueIndex(context))
        clickTag(TestTags.NowPlayingNext)
        waitUntil(10_000) { TestHarness.queueIndex(context) == 1 }
        clickTag(TestTags.NowPlayingPrevious)
        waitUntil(10_000) { TestHarness.queueIndex(context) == 0 }

        // Tapping a row plays that slice from its flag, even while paused.
        clickTag(TestTags.TabPlayer)
        if (TestHarness.isPlaying(context)) {
            clickTag(TestTags.TransportToggle)
            waitUntil(5_000) { !TestHarness.isPlaying(context) }
        }
        openSegmentsTab()
        compose.onNodeWithText("Verse").performClick()
        waitUntil(10_000) { TestHarness.isPlaying(context) }
        assertEquals(1, TestHarness.queueIndex(context))
    }
}
