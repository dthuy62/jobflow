package me.dthuy.jobflow.ui.tracker

import android.content.Context
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.core.app.ApplicationProvider
import kotlinx.collections.immutable.persistentListOf
import me.dthuy.jobflow.R
import me.dthuy.jobflow.domain.model.TrackerStatus
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** What the Tracker tab shows, and that taps reach the right callback or intent (ADR 18). */
@RunWith(RobolectricTestRunner::class)
class TrackerContentTest {
    @get:Rule
    val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val intents = mutableListOf<TrackerIntent>()
    private val opened = mutableListOf<String>()

    private val fullList = sampleTracker.copy(showAll = true)

    private fun show(state: TrackerUiState) = compose.setContent {
        JobFlowTheme {
            TrackerContent(
                state = state,
                contentPadding = PaddingValues(),
                onIntent = { intents += it },
                onOpenJob = { opened += it },
            )
        }
    }

    private fun text(id: Int) = context.getString(id)

    // Rows carry the same words in their status tags; only chips are selectable.
    private fun chip(label: Int) = compose.onNode(hasText(text(label)) and isSelectable())

    @Test
    fun `a card tap opens the job`() {
        show(sampleTracker)

        compose.onNodeWithText("Senior Android Engineer").performClick()

        assertEquals(listOf("lumen"), opened)
    }

    @Test
    fun `a closed job opens too`() {
        show(sampleTracker)

        compose.onNode(hasScrollToNodeAction() and hasAnyDescendant(hasText("Tracker")))
            .performScrollToNode(hasText("Android Developer"))
        compose.onNodeWithText("Android Developer").performClick()

        assertEquals(listOf("orchid"), opened)
    }

    @Test
    fun `see all opens the full list`() {
        show(sampleTracker)
        compose.onNodeWithText(text(R.string.tracker_see_all)).performClick()

        assertEquals(listOf<TrackerIntent>(TrackerIntent.ShowAll), intents)
    }

    @Test
    fun `the full list's back button closes it`() {
        show(fullList)
        compose.onNodeWithContentDescription(text(R.string.job_detail_back)).performClick()

        assertEquals(listOf<TrackerIntent>(TrackerIntent.CloseAll), intents)
    }

    @Test
    fun `the system back closes the full list`() {
        lateinit var back: OnBackPressedDispatcher
        compose.setContent {
            back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            JobFlowTheme { TrackerContent(fullList, PaddingValues(), { intents += it }, {}) }
        }
        compose.runOnIdle { back.onBackPressed() }

        assertEquals(listOf<TrackerIntent>(TrackerIntent.CloseAll), intents)
    }

    @Test
    fun `swiping the cards brings the last one in`() {
        show(sampleTracker)
        val last = "Principal Android Engineer, Payments"
        // The card row is the list inside the page's list.
        val row = compose.onNode(hasScrollToNodeAction() and hasAnyAncestor(hasScrollToNodeAction()))
        repeat(3) { row.performTouchInput { swipeLeft() } }

        compose.onNodeWithText(last).assertIsDisplayed().performClick()

        assertEquals(listOf("maple"), opened)
    }

    @Test
    fun `a chip tap selects its status`() {
        show(fullList)

        chip(R.string.tracker_status_interview).performClick()

        assertEquals(listOf<TrackerIntent>(TrackerIntent.SelectFilter(TrackerStatus.INTERVIEW)), intents)
    }

    @Test
    fun `the chip of the current filter is selected`() {
        show(fullList.copy(filter = TrackerStatus.APPLIED))

        chip(R.string.tracker_status_applied).assertIsSelected()
        chip(R.string.tracker_filter_all).assertIsNotSelected()
    }

    @Test
    fun `the sort button opens the sort sheet`() {
        show(fullList)

        compose.onNodeWithContentDescription(text(R.string.tracker_sort)).performClick()

        assertEquals(listOf<TrackerIntent>(TrackerIntent.OpenSort), intents)
    }

    @Test
    fun `no marks yet`() {
        show(sampleTracker.copy(jobs = persistentListOf()))

        compose.onNodeWithText(text(R.string.tracker_empty_title)).assertExists()
    }

    @Test
    fun `none with this status`() {
        show(fullList.copy(filter = TrackerStatus.REJECTED, jobs = persistentListOf()))

        compose.onNodeWithText(text(R.string.tracker_empty_filter_title)).assertExists()
    }
}
