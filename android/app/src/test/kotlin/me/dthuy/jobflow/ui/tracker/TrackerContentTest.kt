package me.dthuy.jobflow.ui.tracker

import android.content.Context
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
    fun `a row tap opens the job`() {
        show(sampleTracker)

        compose.onNodeWithText("Senior Android Engineer").performClick()

        assertEquals(listOf("lumen"), opened)
    }

    @Test
    fun `a chip tap selects its status`() {
        show(sampleTracker)

        chip(R.string.tracker_status_interview).performClick()

        assertEquals(listOf<TrackerIntent>(TrackerIntent.SelectFilter(TrackerStatus.INTERVIEW)), intents)
    }

    @Test
    fun `the chip of the current filter is selected`() {
        show(sampleTracker.copy(filter = TrackerStatus.APPLIED))

        chip(R.string.tracker_status_applied).assertIsSelected()
        chip(R.string.tracker_filter_all).assertIsNotSelected()
    }

    @Test
    fun `the sort button opens the sort sheet`() {
        show(sampleTracker)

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
        show(sampleTracker.copy(filter = TrackerStatus.REJECTED, jobs = persistentListOf()))

        compose.onNodeWithText(text(R.string.tracker_empty_filter_title)).assertExists()
    }
}
