package me.dthuy.jobflow.ui.feed

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import me.dthuy.jobflow.R
import me.dthuy.jobflow.core.common.ErrorAction
import me.dthuy.jobflow.core.common.UiError
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What each feed state shows, and that taps reach the right callback or intent (ADR 18). */
@RunWith(RobolectricTestRunner::class)
class FeedContentTest {
    @get:Rule
    val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val intents = mutableListOf<FeedIntent>()
    private val opened = mutableListOf<String>()
    private var editedPreferences = 0

    // The evaluating orb turns forever and would keep the test clock busy; it has its own screenshot.
    private val feed = sampleSnapshot.copy(jobs = sampleFeedJobs.filter { it.score != JobScore.Evaluating })
    private val offline = UiError(R.string.error_unreachable, ErrorAction.Retry)

    private fun show(snapshot: FeedSnapshot) = show(snapshot.toUiState(sampleNow))

    private fun show(state: FeedUiState) = compose.setContent {
        JobFlowTheme {
            FeedContent(
                state = state,
                contentPadding = PaddingValues(),
                onIntent = { intents += it },
                onOpenJob = { opened += it },
                onEditPreferences = { editedPreferences++ },
            )
        }
    }

    private fun text(id: Int, vararg args: Any) = context.getString(id, *args)

    private fun scrollTo(text: String) =
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text, substring = true))

    @Test
    fun `tapping the hero card opens its job`() {
        show(feed)

        compose.onNodeWithText("Senior Android Engineer").performClick()

        assertEquals(listOf("lumen"), opened)
        assertEquals(emptyList<FeedIntent>(), intents)
    }

    @Test
    fun `tapping a row opens its job`() {
        show(feed)
        scrollTo("Northwind")

        compose.onNodeWithText("Mobile Engineer, Kotlin").performClick()

        assertEquals(listOf("northwind"), opened)
    }

    @Test
    fun `tapping score evaluates the job without opening it`() {
        show(feed)
        scrollTo("Kestrel Studio")

        compose.onNodeWithContentDescription(
            text(R.string.feed_evaluate_description, "Lead Android Engineer, Payments and Platform"),
        )
            .performClick()

        assertEquals(listOf<FeedIntent>(FeedIntent.Evaluate("kestrel")), intents)
        assertEquals(emptyList<String>(), opened)
    }

    @Test
    fun `a failed evaluation shows its message and retries the evaluation`() {
        show(feed)
        scrollTo("Could not read the posting.")

        compose.onNodeWithContentDescription(text(R.string.feed_evaluate_description, "Senior Mobile Engineer"))
            .performClick()

        assertEquals(listOf<FeedIntent>(FeedIntent.Evaluate("tidewater")), intents)
    }

    @Test
    fun `a scored row reads its score out of five`() {
        show(feed)

        scrollTo("Northwind")

        compose.onNodeWithContentDescription(text(R.string.feed_score_description, "4.1")).assertExists()
    }

    @Test
    fun `the headline falls back to the total when nothing is new`() {
        show(feed.copy(newCount = 0, totalCount = 24))

        compose.onNodeWithText("24 jobs fit you", substring = true).assertExists()
        compose.onNodeWithText(text(R.string.feed_updated, "2 hours ago"), substring = true).assertExists()
    }

    @Test
    fun `a scan time ahead of the device clock reads just now`() {
        show(feed.copy(updatedAt = sampleNow.plusSeconds(120)))

        compose.onNodeWithText(
            text(R.string.feed_updated, text(R.string.feed_just_now)),
            substring = true,
        ).assertExists()
    }

    @Test
    fun `a job whose id equals a fixed key still shows`() {
        show(feed.copy(jobs = listOf(feed.jobs[0].copy(id = "headline"), feed.jobs[1].copy(id = "latest"))))

        compose.onNodeWithText("Senior Android Engineer").performClick()

        assertEquals(listOf("headline"), opened)
    }

    @Test
    fun `a screen reader can refresh the list, as a pull does`() {
        show(feed)

        val actions = compose.onNode(
            hasScrollToNodeAction(),
        ).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        compose.runOnIdle { actions.single { it.label == text(R.string.action_refresh) }.action() }

        assertEquals(listOf(FeedIntent.Refresh), intents)
    }

    @Test
    fun `matching shows that jobs are being found, never no matches`() {
        show(FeedUiState.Matching)

        compose.onNodeWithText(text(R.string.feed_matching_title)).assertExists()
        compose.onNodeWithText(text(R.string.feed_empty_title)).assertDoesNotExist()
    }

    @Test
    fun `no matches offers to edit preferences`() {
        show(FeedUiState.Empty)
        scrollTo(text(R.string.feed_edit_preferences))

        compose.onNodeWithText(text(R.string.feed_edit_preferences)).performClick()

        assertEquals(1, editedPreferences)
    }

    @Test
    fun `an error without jobs retries`() {
        show(FeedSnapshot(error = offline))
        scrollTo(text(R.string.feed_retry))

        compose.onNodeWithText(text(R.string.feed_retry)).performClick()

        assertEquals(listOf<FeedIntent>(FeedIntent.Retry), intents)
    }

    @Test
    fun `a sign-in error offers sign-in instead of a retry`() {
        show(FeedSnapshot(error = UiError(R.string.error_sign_in_required, ErrorAction.SignIn)))
        scrollTo(text(R.string.feed_sign_in))

        compose.onNodeWithText(text(R.string.feed_sign_in)).performClick()

        assertEquals(listOf<FeedIntent>(FeedIntent.SignIn), intents)
        compose.onNodeWithText(text(R.string.feed_retry)).assertDoesNotExist()
    }

    @Test
    fun `an error with jobs keeps the jobs and offers a retry`() {
        // Without the failed evaluation, whose row has its own "Try again".
        show(feed.copy(jobs = feed.jobs.filter { it.score !is JobScore.Failed }, error = offline))

        compose.onNodeWithText(text(R.string.error_unreachable)).assertExists()
        compose.onNodeWithText("Senior Android Engineer").assertExists()
        compose.onNodeWithText(text(R.string.feed_retry)).performClick()

        assertEquals(listOf<FeedIntent>(FeedIntent.Retry), intents)
    }
}
