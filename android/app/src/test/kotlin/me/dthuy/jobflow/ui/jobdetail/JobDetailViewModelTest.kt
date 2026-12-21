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
import me.dthuy.jobflow.testing.FakeFeedRepository
import org.junit.After
import org.junit.Assert.assertEquals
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
        val vm = JobDetailViewModel("1", FakeFeedRepository(cached = cached))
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
        val vm = JobDetailViewModel("1", feed)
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
        val vm = JobDetailViewModel("1", feed)
        assertEquals("Server title", vm.uiState.value.job?.title)
        assertEquals(emptyList<String>(), vm.uiState.value.reasons)
    }

    @Test
    fun `the reasons go when the job leaves the cached feed`() = runTest {
        val feed = FakeFeedRepository(cached = cached)
        val vm = JobDetailViewModel("1", feed)
        feed.cache.value = cached.copy(items = emptyList()).right()
        assertEquals(emptyList<String>(), vm.uiState.value.reasons)
        assertEquals("Cached title", vm.uiState.value.job?.title)
    }

    @Test
    fun `retry asks again only after a failure`() = runTest {
        val feed = FakeFeedRepository().apply { posting = DataSourceError.NetworkUnavailable.left() }
        val vm = JobDetailViewModel("1", feed)
        feed.posting = JobPosting(aJob("Server title"), "Text").right()
        vm.onRetry()
        vm.onRetry()
        assertEquals(JobDescription.Ready("Text"), vm.uiState.value.description)
        assertEquals(2, feed.calls.count { it == FakeFeedRepository.JOB })
    }
}
