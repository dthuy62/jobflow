package me.dthuy.jobflow.ui.jobdetail

import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.left
import me.dthuy.jobflow.core.common.right
import me.dthuy.jobflow.domain.model.FeedItem
import me.dthuy.jobflow.domain.model.FeedPage
import me.dthuy.jobflow.domain.model.Job
import me.dthuy.jobflow.domain.model.JobPosting
import me.dthuy.jobflow.domain.model.JobRemotePolicy
import me.dthuy.jobflow.domain.model.TrackedJob
import me.dthuy.jobflow.domain.model.TrackerStatus
import me.dthuy.jobflow.testing.FakeFeedRepository
import me.dthuy.jobflow.testing.FakeTrackerRepository
import me.dthuy.jobflow.ui.components.toUiError
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class JobDetailViewModelTest {
    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun aJob(title: String) =
        Job("1", title, "Acme", null, JobRemotePolicy.REMOTE, null, "https://x", Instant.EPOCH, false)

    private val cached = FeedPage(
        items = listOf(FeedItem(aJob("Cached title"), listOf("Matches your role"), null, Instant.EPOCH)),
        nextCursor = null,
        isMatching = false,
        overview = null,
    )

    @Test
    fun `the cached job and its reasons show while the description fails to load`() = runTest {
        val vm = JobDetailViewModel("1", FakeFeedRepository(cached = cached), FakeTrackerRepository())
        val state = vm.uiState.value
        assertEquals("Cached title", state.job?.title)
        assertEquals(listOf("Matches your role"), state.reasons)
        assertTrue(state.description is JobDescription.Failed)
    }

    @Test
    fun `the server's copy replaces the cached job and brings the description`() = runTest {
        val feed = FakeFeedRepository(cached = cached).apply {
            posting = JobPosting(aJob("Server title"), "Text").right()
        }
        val vm = JobDetailViewModel("1", feed, FakeTrackerRepository())
        assertEquals("Server title", vm.uiState.value.job?.title)
        assertEquals(JobDescription.Ready("Text"), vm.uiState.value.description)
        // A later cache write keeps the server's copy and the reasons.
        feed.cache.value = cached.copy(items = cached.items.map { it.copy(reasons = listOf("New reason")) }).right()
        assertEquals("Server title", vm.uiState.value.job?.title)
        assertEquals(listOf("New reason"), vm.uiState.value.reasons)
    }

    @Test
    fun `a job that is not in the cached feed shows without reasons`() = runTest {
        val feed = FakeFeedRepository().apply { posting = JobPosting(aJob("Server title"), "Text").right() }
        val vm = JobDetailViewModel("1", feed, FakeTrackerRepository())
        assertEquals("Server title", vm.uiState.value.job?.title)
        assertEquals(emptyList<String>(), vm.uiState.value.reasons)
    }

    @Test
    fun `the reasons go when the job leaves the cached feed`() = runTest {
        val feed = FakeFeedRepository(cached = cached)
        val vm = JobDetailViewModel("1", feed, FakeTrackerRepository())
        feed.cache.value = cached.copy(items = emptyList()).right()
        assertEquals(emptyList<String>(), vm.uiState.value.reasons)
        assertEquals("Cached title", vm.uiState.value.job?.title)
    }

    @Test
    fun `retry asks again only after a failure`() = runTest {
        val feed = FakeFeedRepository().apply { posting = DataSourceError.NetworkUnavailable.left() }
        val vm = JobDetailViewModel("1", feed, FakeTrackerRepository())
        feed.posting = JobPosting(aJob("Server title"), "Text").right()
        vm.onRetry()
        vm.onRetry()
        assertEquals(JobDescription.Ready("Text"), vm.uiState.value.description)
        assertEquals(2, feed.calls.count { it == FakeFeedRepository.JOB })
    }

    private fun marking(tracker: FakeTrackerRepository) = JobDetailViewModel(
        "1",
        FakeFeedRepository(cached = cached),
        tracker,
    )

    @Test
    fun `shows the stored status`() = runTest {
        val tracker = FakeTrackerRepository(TrackedJob(aJob("Cached title"), TrackerStatus.APPLIED, Instant.EPOCH))
        val vm = marking(tracker)
        assertEquals(TrackerStatus.APPLIED, vm.uiState.value.status)
        tracker.marks.value = emptyList()
        assertEquals(null, vm.uiState.value.status)
    }

    @Test
    fun `marking calls the repository with the shown job and closes the sheet`() = runTest {
        val tracker = FakeTrackerRepository()
        val vm = marking(tracker)
        vm.onOpenStatus()
        assertTrue(vm.uiState.value.statusSheetOpen)
        vm.onMark(TrackerStatus.INTERVIEW)
        assertEquals(listOf(vm.uiState.value.job!! to TrackerStatus.INTERVIEW), tracker.marked)
        assertFalse(vm.uiState.value.statusSheetOpen)
    }

    @Test
    fun `skipping the job keeps why it matches on the open detail`() = runTest {
        val feed = FakeFeedRepository(cached = cached)
        val tracker = FakeTrackerRepository()
        val vm = JobDetailViewModel("1", feed, tracker)
        vm.onMark(TrackerStatus.SKIPPED)
        // The feed leaves out skipped jobs, and may say so before the status arrives.
        feed.cache.value = cached.copy(items = emptyList()).right()
        tracker.marks.value = listOf(TrackedJob(aJob("Cached title"), TrackerStatus.SKIPPED, Instant.EPOCH))
        assertEquals(listOf("Matches your role"), vm.uiState.value.reasons)
        // Unskipped while still out of the feed: nothing says it matches any more.
        tracker.marks.value = emptyList()
        assertEquals(emptyList<String>(), vm.uiState.value.reasons)
    }

    @Test
    fun `remove is offered only when marked`() = runTest {
        val tracker = FakeTrackerRepository()
        val vm = marking(tracker)
        assertFalse(vm.uiState.value.status != null)
        tracker.marks.value = listOf(TrackedJob(aJob("Cached title"), TrackerStatus.SKIPPED, Instant.EPOCH))
        assertTrue(vm.uiState.value.status != null)
        vm.onMark(null)
        assertEquals(listOf(vm.uiState.value.job!! to null), tracker.marked)
    }

    @Test
    fun `a failed mark shows an error and keeps the old status`() = runTest {
        val tracker = FakeTrackerRepository(TrackedJob(aJob("Cached title"), TrackerStatus.APPLIED, Instant.EPOCH))
        tracker.markResult = DataSourceError.StorageFull.left()
        val vm = marking(tracker)
        vm.onMark(TrackerStatus.REJECTED)
        assertEquals(DataSourceError.StorageFull.toUiError(), vm.uiState.value.markError)
        assertEquals(TrackerStatus.APPLIED, vm.uiState.value.status)
        assertEquals(TrackerStatus.APPLIED, tracker.marks.value.single().status)
        assertFalse(vm.uiState.value.statusSheetOpen)
        vm.onErrorShown()
        assertEquals(null, vm.uiState.value.markError)
    }
}
