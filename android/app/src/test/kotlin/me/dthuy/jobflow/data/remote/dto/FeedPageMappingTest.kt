package me.dthuy.jobflow.data.remote.dto

import java.time.Instant
import me.dthuy.jobflow.core.network.ApiJson
import me.dthuy.jobflow.domain.model.EvaluationStage
import me.dthuy.jobflow.domain.model.FeedEvaluation
import me.dthuy.jobflow.domain.model.FeedOverview
import me.dthuy.jobflow.domain.model.JobRemotePolicy
import me.dthuy.jobflow.testing.contractFixture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class FeedPageMappingTest {
    private fun page(name: String) = ApiJson.decodeFromString<FeedPageDto>(contractFixture(name)).toDomain()

    @Test
    fun `the contract's feed page maps jobs, evaluations and the overview`() {
        val page = page("feed.valid.json")

        assertFalse(page.isMatching)
        assertEquals("7b2273223a36377d", page.nextCursor)
        val first = page.items.first()
        assertEquals("Staff Nurse, Pediatrics", first.job.title)
        assertEquals(JobRemotePolicy.ONSITE, first.job.remotePolicy)
        assertNull(first.evaluation)
        assertEquals(FeedEvaluation(EvaluationStage.DONE, 81), page.items.last().evaluation)
        assertEquals(Instant.parse("2026-11-02T09:30:00.000Z"), first.matchedAt)
        assertEquals(FeedOverview(1, 42, Instant.parse("2026-11-02T09:00:00.000Z")), page.overview)
    }

    @Test
    fun `a matching page says so`() {
        val dto = ApiJson.decodeFromString<FeedPageDto>(contractFixture("feed.empty.json")).copy(state = "matching")

        assert(dto.toDomain().isMatching)
    }
}
