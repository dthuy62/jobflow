package me.dthuy.jobflow.ui.feed

import java.time.Instant
import me.dthuy.jobflow.R
import me.dthuy.jobflow.core.common.ErrorAction
import me.dthuy.jobflow.core.common.UiError
import me.dthuy.jobflow.domain.model.FeedItem
import me.dthuy.jobflow.domain.model.Job
import me.dthuy.jobflow.domain.model.JobRemotePolicy
import me.dthuy.jobflow.ui.components.JobPlace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Every presentation rule of the feed lives in [toUiState]; each test pins one. */
class FeedUiMapperTest {
    private val now: Instant = Instant.parse("2026-12-15T10:00:00Z")
    private val jobs = sampleFeedJobs
    private val offline = UiError(R.string.error_unreachable, ErrorAction.Retry)

    private fun FeedSnapshot.content() = toUiState(now) as FeedUiState.Content

    @Test
    fun `jobs show as a hero and the rest as rows`() {
        val state = FeedSnapshot(FeedPhase.Ready, jobs).content()

        assertEquals(jobs.first(), state.hero)
        assertEquals(jobs.drop(1), state.rest)
        assertNull(state.banner)
    }

    @Test
    fun `jobs win over an error, which becomes a banner`() {
        val state = FeedSnapshot(FeedPhase.Ready, jobs, error = offline).content()

        assertEquals(FeedError(R.string.error_unreachable, WayOut(R.string.feed_retry, FeedIntent.Retry)), state.banner)
    }

    @Test
    fun `jobs still matching read as updating, and a refresh shows as refreshing`() {
        assertEquals(true, FeedSnapshot(FeedPhase.Matching, jobs).content().updating)
        assertEquals(false, FeedSnapshot(FeedPhase.Ready, jobs).content().updating)
        assertEquals(true, FeedSnapshot(FeedPhase.Ready, jobs, refreshing = true).content().refreshing)
    }

    @Test
    fun `jobs win over every phase`() {
        FeedPhase.entries.forEach { phase ->
            assertEquals(jobs.first(), FeedSnapshot(phase, jobs).content().hero)
        }
    }

    @Test
    fun `without jobs an error shows full screen whatever the phase`() {
        FeedPhase.entries.forEach { phase ->
            assertEquals(
                FeedUiState.Failed(offline.toFeedError()),
                FeedSnapshot(phase, error = offline).toUiState(now),
            )
        }
    }

    @Test
    fun `without jobs or an error the phase decides`() {
        assertEquals(FeedUiState.Loading, FeedSnapshot(FeedPhase.Loading).toUiState(now))
        assertEquals(FeedUiState.Matching, FeedSnapshot(FeedPhase.Matching).toUiState(now))
        assertEquals(FeedUiState.Empty, FeedSnapshot(FeedPhase.Ready).toUiState(now))
    }

    @Test
    fun `the headline counts new jobs, or the total when nothing is new`() {
        assertEquals(Headline.New(12), FeedSnapshot(jobs = jobs, newCount = 12, totalCount = 24).content().headline)
        assertEquals(Headline.Total(24), FeedSnapshot(jobs = jobs, newCount = 0, totalCount = 24).content().headline)
    }

    @Test
    fun `an old scan reads as a time ago`() {
        val at = now.minusSeconds(2 * 60 * 60)

        assertEquals(Updated.Ago(at, now), FeedSnapshot(jobs = jobs, updatedAt = at).content().updated)
    }

    @Test
    fun `a scan under a minute old or ahead of the device clock reads just now`() {
        assertEquals(Updated.JustNow, FeedSnapshot(jobs = jobs, updatedAt = now.minusSeconds(59)).content().updated)
        assertEquals(Updated.JustNow, FeedSnapshot(jobs = jobs, updatedAt = now.plusSeconds(120)).content().updated)
    }

    @Test
    fun `no scan time shows no updated line`() {
        assertNull(FeedSnapshot(jobs = jobs).content().updated)
    }

    @Test
    fun `each error action offers its own way out`() {
        assertEquals(WayOut(R.string.feed_retry, FeedIntent.Retry), UiError(1, ErrorAction.Retry).toFeedError().wayOut)
        assertEquals(
            WayOut(R.string.feed_sign_in, FeedIntent.SignIn),
            UiError(1, ErrorAction.SignIn).toFeedError().wayOut,
        )
        assertNull(UiError(1, ErrorAction.None).toFeedError().wayOut)
    }

    @Test
    fun `a feed item maps to a row with its first reason and its location`() {
        val job = item(listOf("Remote, as you want.", "Kotlin"), location = "Hanoi").toFeedJob(JobScore.NotScored)

        assertEquals(
            FeedJob(
                "j1",
                "Android Engineer",
                "Lumen",
                JobPlace.Named("Hanoi"),
                "Remote, as you want.",
                JobScore.NotScored,
            ),
            job,
        )
    }

    @Test
    fun `a job without a location shows its work mode, or nothing when unknown`() {
        assertEquals(JobPlace.Remote, item(policy = JobRemotePolicy.REMOTE).toFeedJob(JobScore.NotScored).place)
        assertEquals(JobPlace.Hybrid, item(policy = JobRemotePolicy.HYBRID).toFeedJob(JobScore.NotScored).place)
        assertEquals(JobPlace.OnSite, item(policy = JobRemotePolicy.ONSITE).toFeedJob(JobScore.NotScored).place)
        assertNull(item(policy = JobRemotePolicy.UNKNOWN).toFeedJob(JobScore.NotScored).place)
    }

    @Test
    fun `an item without a usable reason maps to no reason instead of crashing`() {
        assertNull(item(emptyList()).toFeedJob(JobScore.NotScored).reason)
        assertNull(item(listOf(" ")).toFeedJob(JobScore.NotScored).reason)
    }

    @Test
    fun `a 0 to 100 score reads out of five with one decimal, rounded half up`() {
        assertEquals(
            listOf("0.0", "0.1", "4.1", "4.6", "5.0"),
            listOf(0, 1, 82, 92, 100).map { JobScore.Scored(it).outOfFive() },
        )
    }

    private fun item(
        reasons: List<String> = listOf("A reason"),
        location: String? = null,
        policy: JobRemotePolicy = JobRemotePolicy.REMOTE,
    ) = FeedItem(
        job = Job(
            jobId = "j1",
            title = "Android Engineer",
            company = "Lumen",
            location = location,
            remotePolicy = policy,
            salary = null,
            url = "https://jobs.example/1",
            firstSeenAt = Instant.EPOCH,
            closed = false,
        ),
        reasons = reasons,
        trackerStatus = null,
        matchedAt = Instant.EPOCH,
    )
}
