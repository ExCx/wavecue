package com.wavecue.app.qa

import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.wavecue.app.testing.TestHarness
import com.wavecue.app.ui.TestTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SilenceDetectionTest : QaTest() {

    @Test
    fun gapIsDetectedReviewedAndOnlyStoredWhenAccepted() {
        playTrack(TRACK_OPENING)
        waitForWaveform()

        compose.onNodeWithText("Gaps").performClick()
        waitUntilText("Silence detected", 45_000)
        waitUntilText("1 region under -60 dB for at least 2.0s", 30_000, substring = true)

        // The fixture has three silent spans; the two that touch an edge are
        // excluded by default, leaving exactly the 12-17 s gap.
        waitUntilText("→", 60_000, substring = true)
        assertTrue(
            compose.onAllNodesWithText("0:00.0  →  0:05.0").fetchSemanticsNodes().isEmpty(),
        )
        assertTrue(
            compose.onAllNodesWithText("0:27.0  →  0:32.0").fetchSemanticsNodes().isEmpty(),
        )

        // Cancelling stores nothing.
        compose.onNodeWithText("Cancel").performClick()
        waitUntil(5_000) { TestHarness.flagTitles(context).isEmpty() }

        // Accepting stores one automatic flag at the midpoint of the gap.
        compose.onNodeWithText("Gaps").performClick()
        waitUntilText("Silence detected", 45_000)
        clickTag(TestTags.SilenceCreate)
        runCatching { waitUntil(30_000) { TestHarness.flagTitles(context) == listOf("Start", "Gap 1") } }
        openSegmentsTab()
        runCatching { waitUntilText("Slices", 10_000) }
        runCatching { waitUntilText("Gap 1", 10_000) }
        runCatching { waitUntilText("0:15.0", 10_000) }
        runCatching { waitUntilText("auto-detected", 10_000) }

        assertEquals(listOf("Start", "Gap 1"), TestHarness.flagTitles(context))

        // Creating the flags a second time replaces the generated set.
        clickTag(TestTags.TabPlayer)
        compose.onNodeWithText("Gaps").performClick()
        waitUntilText("Silence detected", 45_000)
        clickTag(TestTags.SilenceCreate)
        waitUntil(30_000) { TestHarness.flagTitles(context) == listOf("Start", "Gap 1") }
    }
}
