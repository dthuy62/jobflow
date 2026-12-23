package me.dthuy.jobflow.ui

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import kotlinx.collections.immutable.toImmutableList
import me.dthuy.jobflow.R
import me.dthuy.jobflow.ui.feed.FeedContent
import me.dthuy.jobflow.ui.feed.sampleFeedJobs
import me.dthuy.jobflow.ui.feed.sampleNow
import me.dthuy.jobflow.ui.feed.sampleSnapshot
import me.dthuy.jobflow.ui.feed.toUiState
import me.dthuy.jobflow.ui.getstarted.GetStartedContent
import me.dthuy.jobflow.ui.getstarted.GetStartedState
import me.dthuy.jobflow.ui.getstarted.rememberSentenceState
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.tracker.TrackerContent
import me.dthuy.jobflow.ui.tracker.sampleTracker
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * What a window change (rotation, fold or unfold, a split-screen resize) must keep: the activity is recreated and
 * the screen comes back from saved state. Tier 3 of Google Play's adaptive app quality guidelines.
 */
@RunWith(RobolectricTestRunner::class)
class WindowChangeStateTest {
    @get:Rule
    val compose = createComposeRule()

    private val restoration = StateRestorationTester(compose)
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `the feed keeps its scroll position`() {
        // Scored rows only: a row being scored animates forever and the screen would never settle.
        val jobs = (1..30).map { sampleFeedJobs[1].copy(id = "job-$it", title = "Job $it") }
        val feed = sampleSnapshot.copy(jobs = jobs).toUiState(sampleNow)
        restoration.setContent { JobFlowTheme { FeedContent(feed, PaddingValues(), {}, {}, {}) } }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Job 25"))

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Job 25").assertIsDisplayed()
    }

    @Test
    fun `the tracker keeps its scroll position`() {
        val jobs = (1..30).map { sampleTracker.jobs[0].copy(id = "job-$it", title = "Job $it") }
        val tracker = sampleTracker.copy(showAll = true, jobs = jobs.toImmutableList())
        restoration.setContent { JobFlowTheme { TrackerContent(tracker, PaddingValues(), {}, {}) } }
        // The list, not the sideways chip row.
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Job 25"))

        restoration.emulateSavedInstanceStateRestore()

        compose.onNodeWithText("Job 25").assertIsDisplayed()
    }

    @Test
    fun `the preference sentence keeps what was typed`() {
        restoration.setContent {
            JobFlowTheme {
                GetStartedContent(GetStartedState(), {}, {}, {}, sentence = rememberSentenceState())
            }
        }
        val field = compose.onNodeWithContentDescription(context.getString(R.string.get_started_field))
        field.performTextInput("Nurse in Hanoi")

        restoration.emulateSavedInstanceStateRestore()

        field.assert(hasText("Nurse in Hanoi"))
    }
}
