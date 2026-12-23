package me.dthuy.jobflow.ui.tracker

import kotlinx.collections.immutable.toImmutableList
import me.dthuy.jobflow.domain.model.TrackerStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** How the overview splits the marked jobs between the cards and the closed list. */
class TrackerOverviewTest {
    private fun job(id: String, status: TrackerStatus) = sampleTracker.jobs[0].copy(id = id, status = status)

    @Test
    fun `interviews come before applied jobs, each in the given order`() {
        val overview = listOf(
            job("a1", TrackerStatus.APPLIED),
            job("i1", TrackerStatus.INTERVIEW),
            job("a2", TrackerStatus.APPLIED),
            job("i2", TrackerStatus.INTERVIEW),
        ).toOverview()

        assertEquals(listOf("i1", "i2", "a1", "a2"), overview.cards.map { it.id })
        assertTrue(overview.closed.isEmpty())
    }

    @Test
    fun `rejected and skipped jobs are closed`() {
        val overview = listOf(job("r", TrackerStatus.REJECTED), job("s", TrackerStatus.SKIPPED)).toOverview()

        assertEquals(listOf("r", "s"), overview.closed.map { it.id })
        assertTrue(overview.cards.isEmpty())
    }

    @Test
    fun `at most eight cards, the counts tell the rest`() {
        val jobs = (1..3).map { job("i$it", TrackerStatus.INTERVIEW) } +
            (1..9).map { job("a$it", TrackerStatus.APPLIED) }

        val overview = jobs.toImmutableList().toOverview()

        assertEquals(8, overview.cards.size)
        assertEquals(3, overview.interviews)
        assertEquals(9, overview.applied)
    }
}
