package me.dthuy.jobflow.data.repository.impl

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.common.getOrNull
import me.dthuy.jobflow.core.common.leftOrNull
import me.dthuy.jobflow.data.local.dao.TrackerDao
import me.dthuy.jobflow.data.local.entity.JobEntity
import me.dthuy.jobflow.data.local.entity.TrackerEntryEntity
import me.dthuy.jobflow.data.local.entity.TrackerEntryWithJob
import me.dthuy.jobflow.data.local.entity.toEntity
import me.dthuy.jobflow.domain.auth.Session
import me.dthuy.jobflow.domain.model.Job
import me.dthuy.jobflow.domain.model.JobRemotePolicy
import me.dthuy.jobflow.domain.model.TrackerSort
import me.dthuy.jobflow.domain.model.TrackerStatus
import me.dthuy.jobflow.domain.repository.TrackerSyncScheduler
import me.dthuy.jobflow.testing.FakeAuthenticationService
import me.dthuy.jobflow.testing.GUEST_ID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackerRepositoryImplTest {
    private val now = Instant.parse("2026-12-21T10:00:00.123456789Z")
    private val clock = Clock.fixed(now, ZoneOffset.UTC)
    private val dao = FakeTrackerDao()
    private val scheduler = FakeScheduler()

    private fun repository(auth: FakeAuthenticationService = FakeAuthenticationService()) =
        TrackerRepositoryImpl(dao, auth, scheduler, clock)

    @Test
    fun `mark writes with the clock's time cut to millis and schedules a sync`() = runTest {
        val result = repository().mark(aJob(), TrackerStatus.APPLIED)

        assertTrue(result is Either.Right)
        val call = dao.marks.single()
        assertEquals(GUEST_ID.value, call.owner)
        assertEquals("applied", call.status)
        assertEquals("j1", call.job.jobId)
        assertEquals(Instant.parse("2026-12-21T10:00:00.123Z"), call.updatedAt)
        assertEquals(1, scheduler.calls)
    }

    @Test
    fun `mark with null writes a pending removal`() = runTest {
        repository().mark(aJob(), null)

        assertEquals(null, dao.marks.single().status)
        assertEquals(1, scheduler.calls)
    }

    @Test
    fun `mark without a session returns SessionExpired and writes nothing`() = runTest {
        val result = repository(FakeAuthenticationService(Session.SignedOut(canStartGuest = true)))
            .mark(aJob(), TrackerStatus.APPLIED)

        assertEquals(DataSourceError.SessionExpired, result.leftOrNull())
        assertTrue(dao.marks.isEmpty())
        assertEquals(0, scheduler.calls)
    }

    @Test
    fun `observeTracked maps rows and drops UNKNOWN statuses`() = runTest {
        dao.rows.value = listOf(row("j1", "interview"), row("j2", "from-the-future"), row("j3", "unknown"))

        val tracked = repository().observeTracked(null, TrackerSort.NEWEST_FIRST).first().getOrNull()!!

        assertEquals(listOf("j1"), tracked.map { it.job.jobId })
        assertEquals(TrackerStatus.INTERVIEW, tracked.single().status)
    }

    private fun aJob() = Job("j1", "Dev", "Acme", null, JobRemotePolicy.REMOTE, null, "https://x", now, false)

    private fun row(jobId: String, status: String) = TrackerEntryWithJob(
        TrackerEntryEntity(GUEST_ID.value, jobId, status, now, dirty = false),
        aJob().copy(jobId = jobId).toEntity(),
    )

    private class Mark(val owner: String, val job: JobEntity, val status: String?, val updatedAt: Instant)

    private class FakeScheduler : TrackerSyncScheduler {
        var calls = 0

        override suspend fun schedule() {
            calls++
        }

        override suspend fun cancel() = error("not used")
    }

    private class FakeTrackerDao : TrackerDao {
        val rows = MutableStateFlow<List<TrackerEntryWithJob>>(emptyList())
        val marks = mutableListOf<Mark>()

        override fun observeMarked(ownerUserId: String, status: String?, newestFirst: Boolean) = rows

        override fun observeStatus(ownerUserId: String, jobId: String) = MutableStateFlow<String?>(null)

        override suspend fun mark(
            ownerUserId: String,
            job: JobEntity?,
            jobId: String,
            status: String?,
            updatedAt: Instant,
        ) {
            marks += Mark(ownerUserId, job!!, status, updatedAt)
        }

        override suspend fun dirty(ownerUserId: String) = error("not used")

        override suspend fun clearDirty(ownerUserId: String, jobId: String, sentUpdatedAt: Instant) = error("not used")

        override suspend fun deleteIfUnchanged(ownerUserId: String, jobId: String, sentUpdatedAt: Instant) =
            error("not used")

        override suspend fun replaceFromServer(ownerUserId: String, entries: List<TrackerEntryWithJob>) =
            error("not used")

        override suspend fun insertJob(job: JobEntity) = error("not used")

        override suspend fun insertJobs(jobs: List<JobEntity>) = error("not used")

        override suspend fun upsert(entry: TrackerEntryEntity) = error("not used")

        override suspend fun upsertAll(entries: List<TrackerEntryEntity>) = error("not used")

        override suspend fun deleteClean(ownerUserId: String) = error("not used")
    }
}
