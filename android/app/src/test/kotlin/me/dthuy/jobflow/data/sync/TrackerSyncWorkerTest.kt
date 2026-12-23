package me.dthuy.jobflow.data.sync

import android.content.Context
import androidx.room3.Room
import androidx.room3.useWriterConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.dthuy.jobflow.data.local.JobFlowDatabase
import me.dthuy.jobflow.data.local.dao.TrackerDao
import me.dthuy.jobflow.data.local.entity.TrackerEntryEntity
import me.dthuy.jobflow.data.local.entity.toEntity
import me.dthuy.jobflow.data.remote.dto.JobSummaryDto
import me.dthuy.jobflow.data.remote.dto.TrackerEntryDto
import me.dthuy.jobflow.data.remote.dto.TrackerPageDto
import me.dthuy.jobflow.data.remote.dto.TrackerUpdateRequest
import me.dthuy.jobflow.domain.auth.Session
import me.dthuy.jobflow.testing.FakeAuthenticationService
import me.dthuy.jobflow.testing.FakeJobFlowApi
import me.dthuy.jobflow.testing.GUEST_ID
import me.dthuy.jobflow.testing.MEMBER_ID
import me.dthuy.jobflow.testing.contractFixture
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import retrofit2.HttpException
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
class TrackerSyncWorkerTest {
    private val owner = GUEST_ID.value
    private val database = Room.inMemoryDatabaseBuilder<JobFlowDatabase>(context())
        .setDriver(BundledSQLiteDriver())
        .build()
    private val dao: TrackerDao = database.trackerDao()
    private val reports = mutableListOf<String?>()

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `pushes each dirty row then pulls every page`() = runTest {
        dao.mark(owner, job("job_1").toEntity(), "job_1", "applied", at(5))
        dao.mark(owner, job("job_2").toEntity(), "job_2", null, at(6))
        val api = TrackerApi(
            pages = mapOf(
                null to TrackerPageDto(listOf(entry("job_1", "applied", 5)), nextCursor = "c2"),
                "c2" to TrackerPageDto(listOf(entry("job_3", "interview", 7)), nextCursor = null),
            ),
        )

        assertEquals(ListenableWorker.Result.success(), run(api))
        assertEquals(
            listOf("PUT job_1 applied ${at(5)}", "DELETE job_2 ${at(6)}", "GET null", "GET c2"),
            api.calls,
        )
        assertEquals(listOf("job_1" to "applied", "job_3" to "interview"), marked())
        assertTrue(dao.dirty(owner).isEmpty())
    }

    @Test
    fun `a PUT answered 200 writes the server's entry and clears dirty`() = runTest {
        dao.mark(owner, job("job_1").toEntity(), "job_1", "applied", at(5))
        // Another device's newer mark won on the server.
        val api = TrackerApi(put = { _, _ -> Response.success(entry("job_1", "interview", 9)) })

        assertEquals(ListenableWorker.Result.success(), run(api))
        assertEquals(listOf(TrackerEntryEntity(owner, "job_1", "interview", at(9), dirty = false)), rows())
    }

    @Test
    fun `a PUT answered 204 deletes the row`() = runTest {
        dao.mark(owner, job("job_1").toEntity(), "job_1", "applied", at(5))
        val api = TrackerApi(put = { _, _ -> Response.success<TrackerEntryDto>(204, null) })

        assertEquals(ListenableWorker.Result.success(), run(api))
        assertEquals(emptyList<TrackerEntryEntity>(), rows())
    }

    @Test
    fun `a sent removal deletes the row`() = runTest {
        dao.mark(owner, job("job_1").toEntity(), "job_1", null, at(5))

        assertEquals(ListenableWorker.Result.success(), run(TrackerApi()))
        assertEquals(emptyList<TrackerEntryEntity>(), rows())
    }

    @Test
    fun `a row changed during the send stays dirty`() = runTest {
        dao.mark(owner, job("job_1").toEntity(), "job_1", "applied", at(5))
        val sent = mutableListOf<TrackerUpdateRequest>()
        val api = TrackerApi(
            put = { jobId, request ->
                sent += request
                // The user taps again while the first PUT is on its way.
                if (sent.size == 1) dao.mark(owner, null, jobId, "interview", at(9))
                Response.success(entry(jobId, request.status, Instant.parse(request.updatedAt)))
            },
        )

        assertEquals(ListenableWorker.Result.success(), run(api))
        assertEquals(listOf(TrackerEntryEntity(owner, "job_1", "interview", at(9), dirty = true)), rows())

        // The next run, which the second tap enqueued, sends the newest change and the row is clean.
        assertEquals(ListenableWorker.Result.success(), run(api))
        assertEquals(TrackerUpdateRequest("interview", at(9).toString()), sent.last())
        assertEquals(listOf(TrackerEntryEntity(owner, "job_1", "interview", at(9), dirty = false)), rows())
    }

    @Test
    fun `404 deletes the row and goes on`() = runTest {
        dao.mark(owner, job("job_1").toEntity(), "job_1", "applied", at(5))
        dao.mark(owner, job("job_2").toEntity(), "job_2", "applied", at(5))
        val api = TrackerApi(
            put = { jobId, request ->
                if (jobId == "job_1") return@TrackerApi errorResponse(404, contractFixture("errors/not-found.json"))
                Response.success(entry(jobId, request.status, Instant.parse(request.updatedAt)))
            },
        )

        assertEquals(ListenableWorker.Result.success(), run(api))
        assertEquals(listOf(TrackerEntryEntity(owner, "job_2", "applied", at(5), dirty = false)), rows())
    }

    @Test
    fun `a server without the tracker API costs no mark`() = runTest {
        dao.mark(owner, job("job_1").toEntity(), "job_1", "skipped", at(5))
        dao.mark(owner, job("job_2").toEntity(), "job_2", null, at(6))
        val notFound = contractFixture("errors/not-found.json")
        // An older server answers 404 to every tracker route, the list included.
        val api = TrackerApi(
            put = { _, _ -> errorResponse(404, notFound) },
            delete = { throw httpError(404, notFound) },
            list = { throw httpError(404, notFound) },
        )

        assertEquals(ListenableWorker.Result.failure(), run(api))
        assertEquals(listOf("job_1", "job_2"), dao.dirty(owner).map { it.jobId })

        // Once the server has it, the next run sends them.
        assertEquals(ListenableWorker.Result.success(), run(TrackerApi()))
        assertEquals(listOf(TrackerEntryEntity(owner, "job_1", "skipped", at(5), dirty = false)), rows())
    }

    @Test
    fun `a proxy's 404 page costs no mark`() = runTest {
        dao.mark(owner, job("job_1").toEntity(), "job_1", "skipped", at(5))
        val page = "<html>Not Found</html>"
        val api = TrackerApi(put = { _, _ -> errorResponse(404, page) }, list = { throw httpError(404, page) })

        assertEquals(ListenableWorker.Result.failure(), run(api))
        assertEquals(listOf("job_1"), dao.dirty(owner).map { it.jobId })
    }

    @Test
    fun `a mark changed after its 404 is kept`() = runTest {
        dao.mark(owner, job("job_1").toEntity(), "job_1", "applied", at(5))
        val api = TrackerApi(
            put = { _, _ -> errorResponse(404, contractFixture("errors/not-found.json")) },
            list = { dao.mark(owner, null, "job_1", "interview", at(9)) },
        )

        assertEquals(ListenableWorker.Result.success(), run(api))
        assertEquals(listOf(TrackerEntryEntity(owner, "job_1", "interview", at(9), dirty = true)), rows())
    }

    @Test
    fun `400 drops the row and reports it`() = runTest {
        dao.mark(owner, job("job_1").toEntity(), "job_1", "applied", at(5))
        val api = TrackerApi(put = { _, _ -> errorResponse(400, contractFixture("errors/validation-error.json")) })

        assertEquals(ListenableWorker.Result.success(), run(api))
        assertEquals(emptyList<TrackerEntryEntity>(), rows())
        assertEquals(1, reports.size)
    }

    @Test
    fun `a 4xx without the API's body drops the row and goes on`() = runTest {
        dao.mark(owner, job("job_1").toEntity(), "job_1", "applied", at(5))
        dao.mark(owner, job("job_2").toEntity(), "job_2", "applied", at(5))
        val api = TrackerApi(
            put = { jobId, request ->
                if (jobId == "job_1") return@TrackerApi errorResponse(400, "<html>Bad Request</html>")
                Response.success(entry(jobId, request.status, Instant.parse(request.updatedAt)))
            },
        )

        assertEquals(ListenableWorker.Result.success(), run(api))
        assertTrue(dao.dirty(owner).isEmpty())
        assertTrue(api.calls.contains("PUT job_2 applied ${at(5)}"))
        assertEquals(1, reports.size)
    }

    @Test
    fun `a proxy's 408 keeps the row dirty and retries`() = runTest {
        dao.mark(owner, job("job_1").toEntity(), "job_1", "applied", at(5))
        val api = TrackerApi(put = { _, _ -> errorResponse(408, "<html>Request Timeout</html>") })

        assertEquals(ListenableWorker.Result.retry(), run(api))
        assertEquals(listOf("job_1"), dao.dirty(owner).map { it.jobId })
    }

    @Test
    fun `a 5xx keeps the row dirty and retries`() = runTest {
        dao.mark(owner, job("job_1").toEntity(), "job_1", "applied", at(5))
        val api = TrackerApi(put = { _, _ -> errorResponse(503, contractFixture("errors/unavailable.json")) })

        assertEquals(ListenableWorker.Result.retry(), run(api))
        assertEquals(listOf("job_1"), dao.dirty(owner).map { it.jobId })
    }

    @Test
    fun `a storage error while settling keeps the row dirty and retries`() = runTest {
        dao.mark(owner, job("job_1").toEntity(), "job_1", "applied", at(5))
        database.useWriterConnection { connection ->
            connection.usePrepared(
                "CREATE TRIGGER fail_settle BEFORE UPDATE ON tracker_entries BEGIN SELECT RAISE(ABORT, 'full'); END",
            ) { it.step() }
        }

        assertEquals(ListenableWorker.Result.retry(), run(TrackerApi()))
        assertEquals(listOf("job_1"), dao.dirty(owner).map { it.jobId })
    }

    @Test
    fun `network error keeps the row dirty and retries`() = runTest {
        dao.mark(owner, job("job_1").toEntity(), "job_1", "applied", at(5))
        val api = TrackerApi(put = { _, _ -> throw IOException("offline") })

        assertEquals(ListenableWorker.Result.retry(), run(api))
        assertEquals(listOf("job_1"), dao.dirty(owner).map { it.jobId })
    }

    @Test
    fun `gives up after MAX_RETRIES`() = runTest {
        dao.mark(owner, job("job_1").toEntity(), "job_1", "applied", at(5))
        val api = TrackerApi(put = { _, _ -> throw IOException("offline") })

        assertEquals(ListenableWorker.Result.failure(), run(api, attempts = 3))
        assertEquals(listOf("job_1"), dao.dirty(owner).map { it.jobId })
    }

    @Test
    fun `signed out returns failure and sends nothing`() = runTest {
        dao.mark(owner, job("job_1").toEntity(), "job_1", "applied", at(5))
        val api = TrackerApi()
        val signedOut = FakeAuthenticationService(Session.SignedOut(canStartGuest = false))

        assertEquals(ListenableWorker.Result.failure(), run(api, authentication = signedOut))
        assertEquals(emptyList<String>(), api.calls)
        assertEquals(listOf("job_1"), dao.dirty(owner).map { it.jobId })
    }

    @Test
    fun `a 401 stops the run and keeps the row dirty`() = runTest {
        dao.mark(owner, job("job_1").toEntity(), "job_1", "applied", at(5))
        val api = TrackerApi(put = { _, _ -> throw httpError(401, "") })

        assertEquals(ListenableWorker.Result.failure(), run(api))
        assertEquals(listOf("job_1"), dao.dirty(owner).map { it.jobId })
    }

    @Test
    fun `a user change mid-run ends the run as done and sends no more of the old user's rows`() = runTest {
        dao.mark(owner, job("job_1").toEntity(), "job_1", "applied", at(5))
        dao.mark(owner, job("job_2").toEntity(), "job_2", "applied", at(5))
        val authentication = FakeAuthenticationService()
        val api = TrackerApi(
            put = { jobId, request ->
                authentication.publish(Session.Member(MEMBER_ID))
                Response.success(entry(jobId, request.status, Instant.parse(request.updatedAt)))
            },
        )

        // Success: a failure would also fail the new user's run appended behind this one.
        assertEquals(ListenableWorker.Result.success(), run(api, authentication = authentication))
        assertEquals(1, api.calls.count { it.startsWith("PUT") })
    }

    @Test
    fun `a server that repeats its cursor fails the run instead of looping`() = runTest {
        val api = TrackerApi(
            pages = mapOf(
                null to TrackerPageDto(emptyList(), nextCursor = "c1"),
                "c1" to TrackerPageDto(emptyList(), nextCursor = "c1"),
            ),
        )

        assertEquals(ListenableWorker.Result.failure(), run(api))
        assertEquals(listOf("GET null", "GET c1"), api.calls)
    }

    @Test
    fun `sends only the signed-in user's rows`() = runTest {
        dao.mark(owner, job("job_1").toEntity(), "job_1", "applied", at(5))
        dao.mark("someone_else", job("job_2").toEntity(), "job_2", "applied", at(5))
        val api = TrackerApi()

        assertEquals(ListenableWorker.Result.success(), run(api))
        assertEquals(listOf("PUT job_1 applied ${at(5)}", "GET null"), api.calls)
        assertEquals(listOf("job_2"), dao.dirty("someone_else").map { it.jobId })
    }

    @Test
    fun `a mark while a sync waits queues one more run after it, never replacing it`() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context())
        val workManager = WorkManager.getInstance(context())

        TrackerSyncWorker.enqueue(workManager)
        val first = live(workManager).single().id
        TrackerSyncWorker.enqueue(workManager)

        // REPLACE would cancel the first; KEEP would drop the second. APPEND_OR_REPLACE chains them.
        assertEquals(2, live(workManager).size)
        assertTrue(live(workManager).any { it.id == first })
    }

    @Test
    fun `cancel stops every queued sync`() = runTest {
        WorkManagerTestInitHelper.initializeTestWorkManager(context())
        val workManager = WorkManager.getInstance(context())
        TrackerSyncWorker.enqueue(workManager)
        TrackerSyncWorker.enqueue(workManager)

        WorkManagerTrackerSyncScheduler(context()) { _, message -> reports += message }.cancel()

        assertEquals(emptyList<Any>(), live(workManager))
    }

    private fun live(workManager: WorkManager) =
        workManager.getWorkInfosForUniqueWork(TrackerSyncWorker.UNIQUE_WORK_NAME).get().filterNot {
            it.state.isFinished
        }

    private suspend fun run(
        api: TrackerApi,
        attempts: Int = 0,
        authentication: FakeAuthenticationService = FakeAuthenticationService(),
    ): ListenableWorker.Result = TestListenableWorkerBuilder<TrackerSyncWorker>(context())
        .setRunAttemptCount(attempts)
        .setWorkerFactory(
            object : WorkerFactory() {
                override fun createWorker(context: Context, className: String, params: WorkerParameters) =
                    TrackerSyncWorker(context, params, dao, api, authentication) { _, message ->
                        reports += message
                    }
            },
        )
        .build()
        .doWork()

    private suspend fun rows(): List<TrackerEntryEntity> =
        dao.dirty(owner) + dao.observeMarked(owner, null, true).first().map { it.entry }.filterNot { it.dirty }

    private suspend fun marked(): List<Pair<String, String?>> =
        dao.observeMarked(owner, null, false).first().map { it.entry.jobId to it.entry.status }

    /** A small server: it lists what it accepted, unless [pages] are given. [delete] and [list] run first. */
    private class TrackerApi(
        private val pages: Map<String?, TrackerPageDto>? = null,
        private val delete: suspend () -> Unit = {},
        private val list: suspend () -> Unit = {},
        private val put: suspend (String, TrackerUpdateRequest) -> Response<TrackerEntryDto> = { jobId, request ->
            Response.success(entry(jobId, request.status, Instant.parse(request.updatedAt)))
        },
    ) : FakeJobFlowApi() {
        val calls = mutableListOf<String>()
        private val stored = linkedMapOf<String, TrackerEntryDto>()

        override suspend fun putTracker(jobId: String, request: TrackerUpdateRequest): Response<TrackerEntryDto> {
            calls += "PUT $jobId ${request.status} ${request.updatedAt}"
            return put(jobId, request).also { response ->
                val entry = response.body()
                if (entry == null) stored.remove(jobId) else stored[jobId] = entry
            }
        }

        override suspend fun deleteTracker(jobId: String, updatedAt: String) {
            calls += "DELETE $jobId $updatedAt"
            delete()
            stored.remove(jobId)
        }

        override suspend fun getTracker(cursor: String?, limit: Int?): TrackerPageDto {
            calls += "GET $cursor"
            list()
            return pages?.getValue(cursor) ?: TrackerPageDto(stored.values.toList(), nextCursor = null)
        }
    }

    private companion object {
        fun context(): Context = ApplicationProvider.getApplicationContext()

        fun at(second: Long): Instant = Instant.parse("2026-12-21T10:00:00Z").plusSeconds(second)

        fun job(jobId: String) = JobSummaryDto(
            jobId = jobId,
            title = "Staff Nurse",
            company = "Example Hospital",
            location = null,
            remotePolicy = "onsite",
            salary = null,
            url = "https://jobs.example.com/$jobId",
            firstSeenAt = "2026-12-01T00:00:00Z",
            closed = false,
        )

        fun entry(jobId: String, status: String, second: Long) = entry(jobId, status, at(second))

        fun entry(jobId: String, status: String, updatedAt: Instant) =
            TrackerEntryDto(job(jobId), status, updatedAt.toString())

        // What Retrofit hands a suspend function declared to return Response<T>: it does not throw.
        fun errorResponse(status: Int, body: String) = Response.error<TrackerEntryDto>(status, body.toResponseBody())

        fun httpError(status: Int, body: String) = HttpException(Response.error<Unit>(status, body.toResponseBody()))
    }
}
