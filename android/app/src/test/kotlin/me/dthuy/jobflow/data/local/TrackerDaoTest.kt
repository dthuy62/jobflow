package me.dthuy.jobflow.data.local

import android.content.ContextWrapper
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.dthuy.jobflow.data.local.dao.TrackerDao
import me.dthuy.jobflow.data.local.entity.JobEntity
import me.dthuy.jobflow.data.local.entity.TrackerEntryEntity
import me.dthuy.jobflow.data.local.entity.TrackerEntryWithJob
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TrackerDaoTest {
    private lateinit var database: JobFlowDatabase
    private lateinit var dao: TrackerDao

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder<JobFlowDatabase>(ContextWrapper(null))
            .setDriver(BundledSQLiteDriver())
            .build()
        dao = database.trackerDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `mark writes a dirty row and observeStatus emits it`() = runTest {
        dao.mark("user_a", job("job_1"), "job_1", "applied", at(5))

        assertEquals("applied", dao.observeStatus("user_a", "job_1").first())
        assertEquals(listOf(TrackerEntryEntity("user_a", "job_1", "applied", at(5), dirty = true)), dao.dirty("user_a"))
    }

    @Test
    fun `clearDirty clears when updatedAt is unchanged`() = runTest {
        dao.mark("user_a", job("job_1"), "job_1", "applied", at(5))

        assertEquals(1, dao.clearDirty("user_a", "job_1", at(5)))
        assertTrue(dao.dirty("user_a").isEmpty())
    }

    @Test
    fun `clearDirty does nothing when updatedAt changed`() = runTest {
        dao.mark("user_a", job("job_1"), "job_1", "applied", at(5))
        dao.mark("user_a", null, "job_1", "interview", at(9))

        assertEquals(0, dao.clearDirty("user_a", "job_1", at(5)))
        assertEquals(listOf("interview"), dao.dirty("user_a").map { it.status })
    }

    @Test
    fun `deleteIfUnchanged removes a sent removal only if unchanged`() = runTest {
        dao.mark("user_a", job("job_1"), "job_1", null, at(5))
        dao.mark("user_a", job("job_2"), "job_2", null, at(5))
        dao.mark("user_a", null, "job_2", "applied", at(9))

        assertEquals(1, dao.deleteIfUnchanged("user_a", "job_1", at(5)))
        assertEquals(0, dao.deleteIfUnchanged("user_a", "job_2", at(5)))
        assertEquals(listOf("job_2"), dao.dirty("user_a").map { it.jobId })
    }

    @Test
    fun `replaceFromServer keeps dirty rows`() = runTest {
        dao.mark("user_a", job("job_1"), "job_1", "interview", at(9))

        dao.replaceFromServer("user_a", listOf(fromServer("job_1", "applied", 1), fromServer("job_2", "applied", 1)))

        assertEquals("interview", dao.observeStatus("user_a", "job_1").first())
        assertEquals("applied", dao.observeStatus("user_a", "job_2").first())
    }

    @Test
    fun `replaceFromServer removes non-dirty rows the server no longer lists`() = runTest {
        dao.replaceFromServer("user_a", listOf(fromServer("job_1", "applied", 1), fromServer("job_2", "applied", 1)))
        dao.mark("user_a", job("job_3"), "job_3", "applied", at(5))

        dao.replaceFromServer("user_a", listOf(fromServer("job_2", "rejected", 2)))

        assertNull(dao.observeStatus("user_a", "job_1").first())
        assertEquals("rejected", dao.observeStatus("user_a", "job_2").first())
        assertEquals("applied", dao.observeStatus("user_a", "job_3").first())
    }

    @Test
    fun `replaceFromServer takes a list longer than SQLite's variable limit`() = runTest {
        // Android 8-11 allow 999 variables, the bundled test SQLite 32766: this passes the larger limit too.
        val entries = (1..33_000).map { fromServer("job_$it", "applied", 1) }
        dao.mark("user_a", job("job_0"), "job_0", "applied", at(5))

        dao.replaceFromServer("user_a", entries)

        assertEquals(33_001, dao.observeMarked("user_a", null, true).first().size)
    }

    @Test
    fun `observeMarked filters by status, sorts by updatedAt both ways, and leaves out pending removals`() = runTest {
        dao.mark("user_a", job("job_1"), "job_1", "applied", at(1))
        dao.mark("user_a", job("job_2"), "job_2", "interview", at(2))
        dao.mark("user_a", job("job_3"), "job_3", "applied", at(3))
        dao.mark("user_a", job("job_4"), "job_4", null, at(4))
        dao.mark("user_b", job("job_5"), "job_5", "applied", at(5))

        assertEquals(listOf("job_3", "job_2", "job_1"), marked(null, newestFirst = true))
        assertEquals(listOf("job_1", "job_2", "job_3"), marked(null, newestFirst = false))
        assertEquals(listOf("job_3", "job_1"), marked("applied", newestFirst = true))
    }

    private suspend fun marked(status: String?, newestFirst: Boolean) =
        dao.observeMarked("user_a", status, newestFirst).first().map { it.entry.jobId }

    private fun at(millis: Long) = Instant.ofEpochMilli(millis)

    private fun fromServer(jobId: String, status: String, millis: Long) =
        TrackerEntryWithJob(TrackerEntryEntity("user_a", jobId, status, at(millis), dirty = false), job(jobId))

    private fun job(jobId: String) = JobEntity(
        jobId = jobId,
        title = "Nurse",
        company = "Example",
        location = null,
        remotePolicy = "onsite",
        salary = null,
        url = "https://jobs.example.com/$jobId",
        firstSeenAt = at(1),
        closed = false,
    )
}
