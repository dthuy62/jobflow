package me.dthuy.jobflow.data.local

import android.content.ContextWrapper
import android.database.SQLException
import androidx.room3.Room
import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.dthuy.jobflow.core.network.ApiJson
import me.dthuy.jobflow.data.local.dao.FeedDao
import me.dthuy.jobflow.data.local.entity.FeedMatchEntity
import me.dthuy.jobflow.data.local.entity.FeedMatchWithJob
import me.dthuy.jobflow.data.local.entity.FeedOverviewEntity
import me.dthuy.jobflow.data.local.entity.JobEntity
import me.dthuy.jobflow.data.local.entity.toDomain
import me.dthuy.jobflow.data.local.entity.toEntity
import me.dthuy.jobflow.data.remote.dto.FeedPageDto
import me.dthuy.jobflow.testing.contractFixture
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class FeedDaoTest {
    private lateinit var database: JobFlowDatabase
    private lateinit var dao: FeedDao

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder<JobFlowDatabase>(ContextWrapper(null))
            .setDriver(BundledSQLiteDriver())
            .build()
        dao = database.feedDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `a feed from the contract comes back from the database unchanged`() = runTest {
        val page = ApiJson.decodeFromString<FeedPageDto>(contractFixture("feed.valid.json"))
        val feed = page.items.mapIndexed { position, item -> item.toEntity("user_a", position) }

        dao.replaceFeed("user_a", feed)

        assertEquals(feed.map { it.toDomain() }, dao.observeFeed("user_a").first().map { it.toDomain() })
    }

    @Test
    fun `a job with no salary reads back with no salary`() = runTest {
        dao.replaceFeed("user_a", listOf(entry("user_a", "job_1", 0)))

        assertNull(dao.observeFeed("user_a").first().single().job.salary)
    }

    @Test
    fun `the feed reads in position order`() = runTest {
        dao.replaceFeed("user_a", listOf(entry("user_a", "job_1", 1), entry("user_a", "job_2", 0)))

        assertEquals(listOf("job_2", "job_1"), dao.observeFeed("user_a").first().map { it.item.jobId })
    }

    @Test
    fun `a job listed twice keeps its last place`() = runTest {
        dao.replaceFeed(
            "user_a",
            listOf(entry("user_a", "job_1", 0), entry("user_a", "job_2", 1), entry("user_a", "job_1", 2, "Second")),
        )

        val feed = dao.observeFeed("user_a").first()
        assertEquals(listOf("job_2", "job_1"), feed.map { it.item.jobId })
        assertEquals("Second", feed.last().job.title)
    }

    @Test
    fun `replacing a feed removes what the new one left out`() = runTest {
        dao.replaceFeed("user_a", listOf(entry("user_a", "job_1", 0)))

        dao.replaceFeed("user_a", listOf(entry("user_a", "job_2", 0)))

        assertEquals(listOf("job_2"), dao.observeFeed("user_a").first().map { it.item.jobId })
        assertEquals(listOf("job_2"), jobIds())
    }

    @Test
    fun `a refresh that fails halfway keeps the old feed`() = runTest {
        dao.replaceFeed("user_a", listOf(entry("user_a", "job_1", 0, "Old")))
        database.useWriterConnection { connection ->
            connection.usePrepared(
                "CREATE TRIGGER fail_bad BEFORE INSERT ON feed_matches WHEN NEW.jobId = 'job_bad' " +
                    "BEGIN SELECT RAISE(ABORT, 'full'); END",
            ) { it.step() }
        }

        try {
            dao.replaceFeed("user_a", listOf(entry("user_a", "job_1", 0, "New"), entry("user_a", "job_bad", 1)))
            fail("The insert should have failed")
        } catch (_: SQLException) {
            assertEquals("Old", dao.observeFeed("user_a").first().single().job.title)
            assertEquals(listOf("job_1"), jobIds())
        }
    }

    @Test
    fun `one user never reads another user's feed`() = runTest {
        dao.replaceFeed("user_a", listOf(entry("user_a", "job_1", 0)))

        assertTrue(dao.observeFeed("user_b").first().isEmpty())
    }

    @Test
    fun `a job two users share updates for both, and replacing one feed keeps it for the other`() = runTest {
        dao.replaceFeed("user_a", listOf(entry("user_a", "job_1", 0, "Old")))
        dao.replaceFeed("user_b", listOf(entry("user_b", "job_1", 0, "New")))

        assertEquals("New", dao.observeFeed("user_a").first().single().job.title)

        dao.replaceFeed("user_b", emptyList())

        assertEquals("New", dao.observeFeed("user_a").first().single().job.title)
    }

    @Test
    fun `a saved feed reads back with its overview`() = runTest {
        dao.saveFeed("user_a", listOf(entry("user_a", "job_1", 0)), overview("user_a", 3))

        assertEquals(listOf("job_1"), dao.observeFeed("user_a").first().map { it.item.jobId })
        assertEquals(3, dao.observeOverview("user_a").first()?.newCount)
    }

    @Test
    fun `observeFeed hides a job marked skipped locally`() = runTest {
        dao.replaceFeed("user_a", listOf(entry("user_a", "job_1", 0), entry("user_a", "job_2", 1)))

        database.trackerDao().mark("user_a", null, "job_1", "skipped", Instant.ofEpochMilli(5))

        assertEquals(listOf("job_2"), dao.observeFeed("user_a").first().map { it.item.jobId })
    }

    @Test
    fun `observeFeed shows the local status over the server's`() = runTest {
        dao.replaceFeed(
            "user_a",
            listOf(entry("user_a", "job_1", 0, status = "applied"), entry("user_a", "job_2", 1, status = "applied")),
        )

        database.trackerDao().mark("user_a", null, "job_1", "interview", Instant.ofEpochMilli(5))
        database.trackerDao().mark("user_a", null, "job_2", null, Instant.ofEpochMilli(5))

        assertEquals(listOf("interview", null), dao.observeFeed("user_a").first().map { it.item.trackerStatus })
    }

    @Test
    fun `deleteUnusedJobs keeps jobs a tracker row references`() = runTest {
        dao.replaceFeed("user_a", listOf(entry("user_a", "job_1", 0)))
        database.trackerDao().mark("user_a", null, "job_1", "applied", Instant.ofEpochMilli(5))

        dao.replaceFeed("user_a", emptyList())

        assertEquals(listOf("job_1"), jobIds())
    }

    private fun overview(user: String, newCount: Int) = FeedOverviewEntity(
        ownerUserId = user,
        newCount = newCount,
        totalCount = 1,
        lastScanAt = null,
        isMatching = false,
    )

    private suspend fun jobIds(): List<String> = database.useReaderConnection { connection ->
        connection.usePrepared("SELECT jobId FROM jobs ORDER BY jobId") { statement ->
            buildList { while (statement.step()) add(statement.getText(0)) }
        }
    }

    private fun entry(user: String, jobId: String, position: Int, title: String = "Nurse", status: String? = null) =
        FeedMatchWithJob(
            item = FeedMatchEntity(
                ownerUserId = user,
                jobId = jobId,
                position = position,
                reasons = listOf("Matches your role"),
                trackerStatus = status,
                matchedAt = Instant.ofEpochMilli(1),
            ),
            job = JobEntity(
                jobId = jobId,
                title = title,
                company = "Example",
                location = null,
                remotePolicy = "onsite",
                salary = null,
                url = "https://jobs.example.com/$jobId",
                firstSeenAt = Instant.ofEpochMilli(1),
                closed = false,
            ),
        )
}
