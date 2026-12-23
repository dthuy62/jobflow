package me.dthuy.jobflow.ui.tracker

import android.content.Context
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import me.dthuy.jobflow.R
import me.dthuy.jobflow.domain.model.TrackerStatus
import me.dthuy.jobflow.ui.components.LocalPageHeight
import me.dthuy.jobflow.ui.components.PageHeight
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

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

    /** The list inside the page's list. */
    private fun cardRow() = compose.onNode(hasScrollToNodeAction() and hasAnyAncestor(hasScrollToNodeAction()))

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
    fun `the system back is left alone on the overview`() {
        lateinit var back: OnBackPressedDispatcher
        compose.setContent {
            back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            JobFlowTheme { TrackerContent(sampleTracker, PaddingValues(), { intents += it }, {}) }
        }

        compose.runOnIdle { assertFalse(back.hasEnabledCallbacks()) }
    }

    @Test
    fun `a job that becomes the first card is in view`() {
        var state by mutableStateOf(sampleTracker)
        compose.setContent { JobFlowTheme { TrackerContent(state, PaddingValues(), {}, {}) } }
        val moved = sampleTracker.jobs.first { it.id == "northwind" }.copy(status = TrackerStatus.INTERVIEW)

        state = state.copy(jobs = (listOf(moved) + sampleTracker.jobs.filter { it.id != moved.id }).toImmutableList())

        // Not assertIsDisplayed: it passes for the sliver of a card scrolled off at the start.
        val left = compose.onNodeWithText(moved.title).getUnclippedBoundsInRoot().left
        assertTrue("starts at $left", left >= 0.dp)
    }

    @Test
    fun `a job marked interview from its detail is in view on the way back to a swiped row`() {
        var state by mutableStateOf(sampleTracker)
        var detailOpen by mutableStateOf(false)
        compose.setContent {
            val saved = rememberSaveableStateHolder()
            JobFlowTheme {
                if (!detailOpen) {
                    saved.SaveableStateProvider("tracker") { TrackerContent(state, PaddingValues(), {}, {}) }
                }
            }
        }
        cardRow().performScrollToIndex(1)
        val moved = sampleTracker.jobs.first { it.id == "northwind" }.copy(status = TrackerStatus.INTERVIEW)

        // On a phone the detail covers the tab: the mark changes while the row is gone, and its position is restored.
        detailOpen = true
        compose.waitForIdle()
        state = state.copy(jobs = (listOf(moved) + sampleTracker.jobs.filter { it.id != moved.id }).toImmutableList())
        detailOpen = false

        val left = compose.onNodeWithText(moved.title).getUnclippedBoundsInRoot().left
        assertTrue("starts at $left", left >= 0.dp)
    }

    @Test
    fun `a swiped row does not jump back when its first job leaves`() {
        val job = sampleTracker.jobs.first()
        val jobs = List(7) { job.copy(id = "i$it", title = "Job $it") }
        var state by mutableStateOf(sampleTracker.copy(jobs = jobs.toImmutableList()))
        compose.setContent { JobFlowTheme { TrackerContent(state, PaddingValues(), {}, {}) } }
        cardRow().performScrollToIndex(3)

        state = state.copy(jobs = jobs.drop(1).toImmutableList())

        compose.onNodeWithText("Job 4").assertIsDisplayed()
    }

    @Test
    fun `coming back to a swiped row that did not change keeps its place`() {
        val screen = StateRestorationTester(compose)
        screen.setContent { JobFlowTheme { TrackerContent(sampleTracker, PaddingValues(), {}, {}) } }
        cardRow().performScrollToIndex(1)
        val before = compose.onNodeWithText("Mobile Engineer, Kotlin").getUnclippedBoundsInRoot().left

        screen.emulateSavedInstanceStateRestore()

        val after = compose.onNodeWithText("Mobile Engineer, Kotlin").getUnclippedBoundsInRoot().left
        assertEquals(before.value, after.value, 1f)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE) // Real text widths.
    fun `the pinned summary stops before see all`() {
        val job = sampleTracker.jobs.first()
        val jobs =
            List(12) { job.copy(id = "i$it") } + List(14) { job.copy(id = "a$it", status = TrackerStatus.APPLIED) }
        compose.setContent {
            CompositionLocalProvider(
                LocalPageHeight provides PageHeight.Short,
                LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.3f),
            ) {
                JobFlowTheme {
                    TrackerContent(
                        sampleTracker.copy(jobs = jobs.toImmutableList()),
                        PaddingValues(),
                        {},
                        {},
                        Modifier.width(360.dp),
                    )
                }
            }
        }

        val summary = compose.onNodeWithText("12 interviews", substring = true).getUnclippedBoundsInRoot()
        val seeAll = compose.onNodeWithText(text(R.string.tracker_see_all), useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertTrue("$summary runs into $seeAll", summary.right <= seeAll.left)
    }

    @Test
    fun `swiping the cards brings the last one in`() {
        show(sampleTracker)
        val last = "Principal Android Engineer, Payments"
        repeat(3) { cardRow().performTouchInput { swipeLeft() } }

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
