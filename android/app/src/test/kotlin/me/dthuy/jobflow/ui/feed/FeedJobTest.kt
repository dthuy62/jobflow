package me.dthuy.jobflow.ui.feed

import java.time.Instant
import me.dthuy.jobflow.domain.model.FeedItem
import me.dthuy.jobflow.domain.model.Job
import me.dthuy.jobflow.domain.model.JobRemotePolicy
import org.junit.Assert.assertEquals
import org.junit.Test

class FeedJobTest {
    private fun item(reasons: List<String>) = FeedItem(
        job = Job(
            jobId = "j1",
            title = "Android Engineer",
            company = "Lumen",
            location = null,
            remotePolicy = JobRemotePolicy.REMOTE,
            salary = null,
            url = "https://jobs.example/1",
            firstSeenAt = Instant.EPOCH,
            closed = false,
        ),
        reasons = reasons,
        trackerStatus = null,
        matchedAt = Instant.EPOCH,
    )

    @Test
    fun `a 0 to 100 score reads out of five with one decimal, rounded half up`() {
        assertEquals(
            listOf("0.0", "0.1", "4.1", "4.6", "5.0"),
            listOf(0, 1, 82, 92, 100).map { JobScore.Scored(it).outOfFive() },
        )
    }

    @Test
    fun `a feed item maps to a row with its first reason`() {
        val job = item(listOf("Remote, as you want.", "Kotlin")).toFeedJob(JobScore.NotScored)

        assertEquals(
            FeedJob(
                "j1",
                "Android Engineer",
                "Lumen",
                null,
                JobRemotePolicy.REMOTE,
                "Remote, as you want.",
                JobScore.NotScored,
            ),
            job,
        )
    }

    @Test
    fun `an item without reasons maps to a blank reason instead of crashing`() {
        assertEquals("", item(emptyList()).toFeedJob(JobScore.NotScored).reason)
    }
}
