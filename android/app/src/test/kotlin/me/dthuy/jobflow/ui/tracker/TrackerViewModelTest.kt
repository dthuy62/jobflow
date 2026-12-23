package me.dthuy.jobflow.ui.tracker

import androidx.lifecycle.SavedStateHandle
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import me.dthuy.jobflow.R
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.domain.model.Job
import me.dthuy.jobflow.domain.model.JobRemotePolicy
import me.dthuy.jobflow.domain.model.TrackedJob
import me.dthuy.jobflow.domain.model.TrackerSort
import me.dthuy.jobflow.domain.model.TrackerStatus
import me.dthuy.jobflow.testing.FakeTrackerRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TrackerViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val now = Instant.parse("2026-12-21T10:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val repository = FakeTrackerRepository(
        mark("old", TrackerStatus.APPLIED, hoursAgo = 30),
        mark("new", TrackerStatus.INTERVIEW, hoursAgo = 2),
        mark("mid", TrackerStatus.APPLIED, hoursAgo = 5),
    )

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(saved: SavedStateHandle = SavedStateHandle()) = TrackerViewModel(repository, saved, clock)

    @Test
    fun `starts on all, newest first`() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()

        val state = vm.state.value
        assertEquals(null, state.filter)
        assertEquals(TrackerSort.NEWEST_FIRST, state.sort)
        assertFalse(state.loading)
        assertEquals(listOf("new", "mid", "old"), state.jobs.map { it.id })
        assertEquals(now, state.now)
    }

    @Test
    fun `selecting a chip filters`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.onIntent(TrackerIntent.ShowAll)
        vm.onIntent(TrackerIntent.SelectFilter(TrackerStatus.APPLIED))
        advanceUntilIdle()

        assertEquals(TrackerStatus.APPLIED, vm.state.value.filter)
        assertEquals(listOf("mid", "old"), vm.state.value.jobs.map { it.id })
    }

    @Test
    fun `choosing a sort closes the sheet and reorders`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.onIntent(TrackerIntent.ShowAll)
        vm.onIntent(TrackerIntent.OpenSort)
        advanceUntilIdle()
        assertTrue(vm.state.value.sortSheetOpen)

        vm.onIntent(TrackerIntent.SelectSort(TrackerSort.OLDEST_FIRST))
        advanceUntilIdle()

        assertFalse(vm.state.value.sortSheetOpen)
        assertEquals(TrackerSort.OLDEST_FIRST, vm.state.value.sort)
        assertEquals(listOf("old", "mid", "new"), vm.state.value.jobs.map { it.id })
    }

    @Test
    fun `dismissing the sort sheet keeps the sort`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.onIntent(TrackerIntent.OpenSort)
        vm.onIntent(TrackerIntent.DismissSort)
        advanceUntilIdle()

        assertFalse(vm.state.value.sortSheetOpen)
        assertEquals(TrackerSort.NEWEST_FIRST, vm.state.value.sort)
    }

    @Test
    fun `filter and sort survive a SavedStateHandle restore`() = runTest(dispatcher) {
        val saved = SavedStateHandle()
        val first = viewModel(saved)
        first.onIntent(TrackerIntent.ShowAll)
        first.onIntent(TrackerIntent.SelectFilter(TrackerStatus.APPLIED))
        first.onIntent(TrackerIntent.SelectSort(TrackerSort.OLDEST_FIRST))
        advanceUntilIdle()

        // Process death: a new ViewModel over the same saved values.
        val restored = viewModel(SavedStateHandle(saved.keys().associateWith { saved.get<Any?>(it) }))
        advanceUntilIdle()

        assertTrue(restored.state.value.showAll)
        assertEquals(TrackerStatus.APPLIED, restored.state.value.filter)
        assertEquals(TrackerSort.OLDEST_FIRST, restored.state.value.sort)
        assertEquals(listOf("old", "mid"), restored.state.value.jobs.map { it.id })
    }

    @Test
    fun `closing the full list drops its filter and shows every job, newest first`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.onIntent(TrackerIntent.ShowAll)
        vm.onIntent(TrackerIntent.SelectFilter(TrackerStatus.APPLIED))
        vm.onIntent(TrackerIntent.SelectSort(TrackerSort.OLDEST_FIRST))
        vm.onIntent(TrackerIntent.CloseAll)
        advanceUntilIdle()

        assertFalse(vm.state.value.showAll)
        assertEquals(null, vm.state.value.filter)
        assertEquals(TrackerSort.OLDEST_FIRST, vm.state.value.sort)
        assertEquals(listOf("new", "mid", "old"), vm.state.value.jobs.map { it.id })
    }

    @Test
    fun `the overview never shows over the closed list's jobs`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.onIntent(TrackerIntent.ShowAll)
        vm.onIntent(TrackerIntent.SelectFilter(TrackerStatus.REJECTED))
        advanceUntilIdle()
        repository.answerAfterMillis = 20
        vm.onIntent(TrackerIntent.CloseAll)
        runCurrent()

        // Room has not answered: an overview now would say "No marks yet" to a user with three.
        assertTrue(vm.state.value.showAll)

        advanceUntilIdle()
        assertFalse(vm.state.value.showAll)
        assertEquals(3, vm.state.value.jobs.size)
    }

    @Test
    fun `a new mark shows without a reload`() = runTest(dispatcher) {
        val vm = viewModel()
        advanceUntilIdle()
        repository.marks.value += mark("fresh", TrackerStatus.REJECTED, hoursAgo = 0)
        advanceUntilIdle()

        assertEquals("fresh", vm.state.value.jobs.first().id)
    }

    @Test
    fun `a failed read shows its error`() = runTest(dispatcher) {
        repository.error = DataSourceError.Unexpected
        val vm = viewModel()
        advanceUntilIdle()

        assertEquals(R.string.error_unexpected, vm.state.value.error?.message)
        assertTrue(vm.state.value.jobs.isEmpty())
    }

    private fun mark(id: String, status: TrackerStatus, hoursAgo: Long) = TrackedJob(
        job = Job(
            jobId = id,
            title = "Job $id",
            company = "Company $id",
            location = "Hanoi",
            remotePolicy = JobRemotePolicy.UNKNOWN,
            salary = null,
            url = "https://example.com/$id",
            firstSeenAt = now,
            closed = false,
        ),
        status = status,
        updatedAt = now.minusSeconds(hoursAgo * HOUR),
    )

    private companion object {
        const val HOUR = 3600L
    }
}
