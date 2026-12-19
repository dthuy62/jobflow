package me.dthuy.jobflow.ui.feed

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.left
import me.dthuy.jobflow.core.common.right
import me.dthuy.jobflow.domain.model.EvaluationStage
import me.dthuy.jobflow.domain.model.FeedEvaluation
import me.dthuy.jobflow.domain.model.FeedItem
import me.dthuy.jobflow.domain.model.FeedOverview
import me.dthuy.jobflow.domain.model.FeedPage
import me.dthuy.jobflow.domain.model.Job
import me.dthuy.jobflow.domain.model.JobRemotePolicy
import me.dthuy.jobflow.testing.FakeFeedRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

// No advanceUntilIdle: the clock tick never ends, so time is moved by hand.
@OptIn(ExperimentalCoroutinesApi::class)
class FeedViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val now = Instant.parse("2026-12-16T10:00:00Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a ready page shows its jobs with the new count and scan time`() = runTest(dispatcher) {
        val vm = FeedViewModel(FakeFeedRepository(page(item("a"), item("b")).right()), clock)
        runCurrent()

        val state = vm.state.value as FeedUiState.Content
        assertEquals("a", state.hero.id)
        assertEquals(listOf("b"), state.rest.map { it.id })
        assertEquals(Headline.New(2), state.headline)
        assertEquals(Updated.Ago(now.minusSeconds(HOUR), now), state.updated)
    }

    @Test
    fun `the cached feed shows before the sync answers, with the matches background syncs found`() =
        runTest(dispatcher) {
            val cached = page(
                item("old"),
            ).copy(overview = FeedOverview(newCount = 5, totalCount = 1, lastScanAt = null))
            val repository = FakeFeedRepository(DataSourceError.NetworkUnavailable.left(), cached = cached)
            val vm = FeedViewModel(repository, clock)
            runCurrent()

            val state = vm.state.value as FeedUiState.Content
            assertEquals("old", state.hero.id)
            assertEquals(Headline.New(5), state.headline)
            assertTrue(state.banner != null)
            assertEquals(listOf(FakeFeedRepository.MARK_SEEN), repository.calls)
        }

    @Test
    fun `matches found while the feed was matching add to those new at open`() = runTest(dispatcher) {
        val repository = FakeFeedRepository(
            page(isMatching = true).withNew(5).right(),
            page(item("a")).withNew(12).right(),
        )
        val vm = FeedViewModel(repository, clock)
        runCurrent()
        advanceTimeBy(POLL)
        runCurrent()

        assertEquals(Headline.New(17), (vm.state.value as FeedUiState.Content).headline)
        assertEquals(listOf(FakeFeedRepository.MARK_SEEN, FakeFeedRepository.SYNC), repository.calls)
    }

    @Test
    fun `a retry after a failed poll keeps the count new at open`() = runTest(dispatcher) {
        val repository = FakeFeedRepository(
            page(item("a"), isMatching = true).withNew(5).right(),
            DataSourceError.NetworkUnavailable.left(),
            page(item("a")).withNew(0).right(),
        )
        val vm = FeedViewModel(repository, clock)
        runCurrent()
        advanceTimeBy(POLL)
        runCurrent()
        vm.onIntent(FeedIntent.Retry)
        runCurrent()

        assertEquals(Headline.New(5), (vm.state.value as FeedUiState.Content).headline)
    }

    @Test
    fun `a matching page polls until the feed is ready`() = runTest(dispatcher) {
        val repository = FakeFeedRepository(page(isMatching = true).right(), page(item("a")).right())
        val vm = FeedViewModel(repository, clock)
        runCurrent()
        assertEquals(FeedUiState.Matching, vm.state.value)

        advanceTimeBy(POLL)
        runCurrent()

        assertTrue(vm.state.value is FeedUiState.Content)
        assertEquals(2, repository.calls.size)
        advanceTimeBy(POLL * 3)
        runCurrent()
        assertEquals(2, repository.calls.size)
    }

    @Test
    fun `preferences saved elsewhere start the matching poll again`() = runTest(dispatcher) {
        val repository = FakeFeedRepository(page(item("a")).right(), page(item("b")).right())
        val vm = FeedViewModel(repository, clock)
        runCurrent()
        assertEquals(1, repository.calls.size)

        // What the editor's sync writes after a save: the server is matching the new preferences.
        repository.cache.value = page(isMatching = true).right()
        runCurrent()

        assertEquals(listOf(FakeFeedRepository.MARK_SEEN, FakeFeedRepository.SYNC), repository.calls)
        assertEquals("b", (vm.state.value as FeedUiState.Content).hero.id)
    }

    @Test
    fun `a failed first load shows the error and retry loads again`() = runTest(dispatcher) {
        val repository = FakeFeedRepository(DataSourceError.NetworkUnavailable.left(), page(item("a")).right())
        val vm = FeedViewModel(repository, clock)
        runCurrent()
        assertTrue(vm.state.value is FeedUiState.Failed)

        vm.onIntent(FeedIntent.Retry)
        assertEquals(FeedUiState.Loading, vm.state.value)
        runCurrent()

        assertTrue(vm.state.value is FeedUiState.Content)
    }

    @Test
    fun `a failed reload keeps the jobs under a banner`() = runTest(dispatcher) {
        val repository = FakeFeedRepository(page(item("a")).right(), DataSourceError.ServerUnavailable.left())
        val vm = FeedViewModel(repository, clock)
        runCurrent()

        vm.onIntent(FeedIntent.Retry)
        runCurrent()

        val state = vm.state.value as FeedUiState.Content
        assertEquals("a", state.hero.id)
        assertTrue(state.banner != null)
    }

    @Test
    fun `a job shows the AI score only once its evaluation is done`() {
        assertEquals(JobScore.Unavailable, item("a").score())
        assertEquals(JobScore.Evaluating, item("a", FeedEvaluation(EvaluationStage.ANALYZING, null)).score())
        assertEquals(JobScore.Scored(81), item("a", FeedEvaluation(EvaluationStage.DONE, 81)).score())
        assertEquals(JobScore.Unavailable, item("a", FeedEvaluation(EvaluationStage.FAILED, null)).score())
    }

    private fun page(vararg items: FeedItem, isMatching: Boolean = false) = FeedPage(
        items = items.toList(),
        nextCursor = null,
        isMatching = isMatching,
        overview = FeedOverview(newCount = items.size, totalCount = items.size, lastScanAt = now.minusSeconds(HOUR)),
    )

    private fun item(id: String, evaluation: FeedEvaluation? = null) = FeedItem(
        job = Job(
            jobId = id,
            title = "Android Engineer",
            company = "Lumen",
            location = null,
            remotePolicy = JobRemotePolicy.REMOTE,
            salary = null,
            url = "https://example.com",
            firstSeenAt = now,
            closed = false,
        ),
        reasons = listOf("Matches your role"),
        trackerStatus = null,
        matchedAt = now,
        evaluation = evaluation,
    )

    private fun FeedPage.withNew(count: Int) = copy(overview = overview?.copy(newCount = count))

    private companion object {
        const val HOUR = 3_600L
        const val POLL = 10_000L
    }
}
