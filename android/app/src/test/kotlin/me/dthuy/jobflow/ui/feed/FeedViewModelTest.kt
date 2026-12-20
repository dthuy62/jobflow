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
import me.dthuy.jobflow.testing.FakeAlertsOffer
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
    private val offer = FakeAlertsOffer()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a ready page shows its jobs with the new count and scan time`() = runTest(dispatcher) {
        val vm = FeedViewModel(FakeFeedRepository(page(item("a"), item("b")).right()), clock, offer)
        vm.onIntent(FeedIntent.Shown)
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
            val vm = FeedViewModel(repository, clock, offer)
            vm.onIntent(FeedIntent.Shown)
            runCurrent()

            val state = vm.state.value as FeedUiState.Content
            assertEquals("old", state.hero.id)
            assertEquals(Headline.New(5), state.headline)
            assertTrue(state.banner != null)
            assertEquals(listOf(FakeFeedRepository.MARK_SEEN), repository.calls)
        }

    @Test
    fun `matches found while the feed was matching add to those new at open`() = runTest(dispatcher) {
        val repository = FakeFeedRepository(page(isMatching = true).withNew(5).right())
        val vm = FeedViewModel(repository, clock, offer)
        vm.onIntent(FeedIntent.Shown)
        runCurrent()
        // What the sync after a feed_ready push writes to the cache.
        repository.cache.value = page(item("a")).withNew(12).right()
        runCurrent()

        assertEquals(Headline.New(17), (vm.state.value as FeedUiState.Content).headline)
        assertEquals(listOf(FakeFeedRepository.MARK_SEEN), repository.calls)
    }

    @Test
    fun `a retry after a failed sync keeps the count new at open`() = runTest(dispatcher) {
        val repository = FakeFeedRepository(
            page(item("a"), isMatching = true).withNew(5).right(),
            DataSourceError.NetworkUnavailable.left(),
            page(item("a")).withNew(0).right(),
        )
        val vm = FeedViewModel(repository, clock, offer)
        vm.onIntent(FeedIntent.Shown)
        runCurrent()
        vm.onIntent(FeedIntent.Retry)
        runCurrent()
        vm.onIntent(FeedIntent.Retry)
        runCurrent()

        assertEquals(Headline.New(5), (vm.state.value as FeedUiState.Content).headline)
    }

    @Test
    fun `a matching feed waits for the push instead of asking again`() = runTest(dispatcher) {
        val repository = FakeFeedRepository(page(isMatching = true).right())
        val vm = FeedViewModel(repository, clock, offer)
        vm.onIntent(FeedIntent.Shown)
        runCurrent()
        assertEquals(FeedUiState.Matching, vm.state.value)

        advanceTimeBy(TEN_MINUTES)
        runCurrent()
        assertEquals(1, repository.calls.size)

        // The sync after feed_ready writes the cache; the screen follows it.
        repository.cache.value = page(item("a")).right()
        runCurrent()
        assertEquals("a", (vm.state.value as FeedUiState.Content).hero.id)
        assertEquals(1, repository.calls.size)
    }

    @Test
    fun `old jobs stay on screen while the new choices are matched, marked as updating`() = runTest(dispatcher) {
        val repository = FakeFeedRepository(page(item("old"), isMatching = true).right())
        val vm = FeedViewModel(repository, clock, offer)
        vm.onIntent(FeedIntent.Shown)
        runCurrent()

        val state = vm.state.value as FeedUiState.Content
        assertEquals("old", state.hero.id)
        assertTrue(state.updating)

        repository.cache.value = page(item("new")).right()
        runCurrent()
        assertEquals(false, (vm.state.value as FeedUiState.Content).updating)
    }

    @Test
    fun `pulling to refresh syncs without ending the visit and shows until it answers`() = runTest(dispatcher) {
        val repository = FakeFeedRepository(page(item("a")).withNew(5).right(), page(item("b")).withNew(0).right())
        val vm = FeedViewModel(repository, clock, offer)
        vm.onIntent(FeedIntent.Shown)
        runCurrent()

        vm.onIntent(FeedIntent.Refresh)
        assertTrue((vm.state.value as FeedUiState.Content).refreshing)
        runCurrent()

        val state = vm.state.value as FeedUiState.Content
        assertEquals(false, state.refreshing)
        assertEquals("b", state.hero.id)
        assertEquals(Headline.New(5), state.headline)
        assertEquals(listOf(FakeFeedRepository.MARK_SEEN, FakeFeedRepository.SYNC), repository.calls)
    }

    @Test
    fun `a pull during the visit's first sync waits for it, so the new count is kept`() = runTest(dispatcher) {
        val repository = FakeFeedRepository(
            page(item("a")).withNew(5).right(),
            page(item("a")).withNew(0).right(),
            cached = page(item("a")),
        ).apply { latency = SECOND }
        val vm = FeedViewModel(repository, clock, offer)
        vm.onIntent(FeedIntent.Shown)
        advanceTimeBy(SECOND / 2)

        vm.onIntent(FeedIntent.Refresh)
        advanceTimeBy(SECOND)
        runCurrent()

        val state = vm.state.value as FeedUiState.Content
        assertEquals(Headline.New(5), state.headline)
        assertEquals(false, state.refreshing)
    }

    @Test
    fun `a failed refresh stops the indicator and keeps the jobs under a banner`() = runTest(dispatcher) {
        val repository = FakeFeedRepository(page(item("a")).right(), DataSourceError.NetworkUnavailable.left())
        val vm = FeedViewModel(repository, clock, offer)
        vm.onIntent(FeedIntent.Shown)
        runCurrent()

        vm.onIntent(FeedIntent.Refresh)
        runCurrent()

        val state = vm.state.value as FeedUiState.Content
        assertEquals(false, state.refreshing)
        assertTrue(state.banner != null)
    }

    @Test
    fun `a return to the tab is a new visit, so its count is the one the alert gave`() = runTest(dispatcher) {
        val repository = FakeFeedRepository(page(item("a")).withNew(5).right(), page(item("a")).withNew(3).right())
        val vm = FeedViewModel(repository, clock, offer)
        vm.onIntent(FeedIntent.Shown)
        runCurrent()
        vm.onIntent(FeedIntent.Hidden(changingConfiguration = false))
        vm.onIntent(FeedIntent.Shown)
        runCurrent()

        assertEquals(listOf(FakeFeedRepository.MARK_SEEN, FakeFeedRepository.MARK_SEEN), repository.calls)
        assertEquals(Headline.New(3), (vm.state.value as FeedUiState.Content).headline)
    }

    @Test
    fun `a rotation is not a new visit, so it keeps the count new at open`() = runTest(dispatcher) {
        val repository = FakeFeedRepository(page(item("a")).withNew(5).right(), page(item("a")).withNew(0).right())
        val vm = FeedViewModel(repository, clock, offer)
        vm.onIntent(FeedIntent.Shown)
        runCurrent()
        // The activity is recreated, the ViewModel is not: the old screen stops while changing configuration.
        vm.onIntent(FeedIntent.Hidden(changingConfiguration = true))
        vm.onIntent(FeedIntent.Shown)
        runCurrent()

        assertEquals(listOf(FakeFeedRepository.MARK_SEEN), repository.calls)
        assertEquals(Headline.New(5), (vm.state.value as FeedUiState.Content).headline)
    }

    @Test
    fun `nothing loads until the tab is shown`() = runTest(dispatcher) {
        val repository = FakeFeedRepository(page(item("a")).right())
        FeedViewModel(repository, clock, offer)
        runCurrent()

        assertEquals(emptyList<String>(), repository.calls)
    }

    @Test
    fun `the jobs offer new-job alerts until the user answers once`() = runTest(dispatcher) {
        val vm = FeedViewModel(FakeFeedRepository(page(item("a")).right()), clock, offer)
        vm.onIntent(FeedIntent.Shown)
        runCurrent()
        assertTrue((vm.state.value as FeedUiState.Content).offerAlerts)

        vm.onIntent(FeedIntent.AlertsAnswered)
        runCurrent()

        assertEquals(false, (vm.state.value as FeedUiState.Content).offerAlerts)
        assertEquals(false, offer.isOpen.value)
    }

    @Test
    fun `a failed first load shows the error and retry loads again`() = runTest(dispatcher) {
        val repository = FakeFeedRepository(DataSourceError.NetworkUnavailable.left(), page(item("a")).right())
        val vm = FeedViewModel(repository, clock, offer)
        vm.onIntent(FeedIntent.Shown)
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
        val vm = FeedViewModel(repository, clock, offer)
        vm.onIntent(FeedIntent.Shown)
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
        const val TEN_MINUTES = 600_000L
        const val SECOND = 1_000L
    }
}
