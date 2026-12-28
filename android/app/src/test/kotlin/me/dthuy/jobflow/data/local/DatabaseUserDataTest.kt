package me.dthuy.jobflow.data.local

import android.content.ContextWrapper
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.dthuy.jobflow.data.local.entity.CvDraftEntity
import me.dthuy.jobflow.data.local.entity.FeedOverviewEntity
import me.dthuy.jobflow.domain.auth.UserId
import me.dthuy.jobflow.domain.repository.TrackerSyncScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DatabaseUserDataTest {
    private val database = Room.inMemoryDatabaseBuilder<JobFlowDatabase>(ContextWrapper(null))
        .setDriver(BundledSQLiteDriver())
        .build()

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `cancels the tracker sync before clearing, so a running sync cannot write the old user's rows back`() =
        runTest {
            val dao = database.trackerDao()
            dao.mark("user_a", null, "job_1", "applied", Instant.EPOCH)
            database.cvDraftDao().upsert(CvDraftEntity("user_a", "# Draft"))
            val rowsAtCancel = mutableListOf<Int>()
            val scheduler = object : TrackerSyncScheduler {
                override suspend fun schedule() = error("not used")

                override suspend fun cancel() {
                    rowsAtCancel += dao.dirty("user_a").size
                }
            }

            DatabaseUserData(database, scheduler).clearUserData()

            assertEquals(listOf(1), rowsAtCancel)
            assertTrue(dao.dirty("user_a").isEmpty())
            assertEquals(null, database.cvDraftDao().observe("user_a").first())
        }

    @Test
    fun `moving hands every row that names its owner to the new one, sent or not`() = runTest {
        val tracker = database.trackerDao()
        tracker.mark("guest", null, "job_1", "applied", Instant.EPOCH)
        database.cvDraftDao().upsert(CvDraftEntity("guest", "# Draft"))
        database.feedDao().insertOverview(FeedOverviewEntity("guest", 1, 2, null, isMatching = false))
        val rowsAtCancel = mutableListOf<Int>()
        val scheduler = object : TrackerSyncScheduler {
            override suspend fun schedule() = error("not used")
            override suspend fun cancel() {
                rowsAtCancel += tracker.dirty("guest").size
            }
        }

        DatabaseUserData(database, scheduler).moveUserData(UserId("guest"), UserId("member"))

        // The sync is stopped first: one still running for the guest would write rows under the old owner.
        assertEquals(listOf(1), rowsAtCancel)
        assertEquals(listOf("job_1"), tracker.dirty("member").map { it.jobId })
        assertEquals("# Draft", database.cvDraftDao().observe("member").first())
        assertEquals(2, database.feedDao().observeOverview("member").first()?.totalCount)
        assertTrue(tracker.dirty("guest").isEmpty())
        assertEquals(null, database.cvDraftDao().observe("guest").first())
        assertEquals(null, database.feedDao().observeOverview("guest").first())
    }

    @Test
    fun `a cancel that fails still moves the rows and reports the failure`() = runTest {
        database.cvDraftDao().upsert(CvDraftEntity("guest", "# Draft"))
        val scheduler = object : TrackerSyncScheduler {
            override suspend fun schedule() = error("not used")
            override suspend fun cancel() = error("WorkManager broken")
        }

        val failure = runCatching {
            DatabaseUserData(database, scheduler).moveUserData(UserId("guest"), UserId("member"))
        }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertEquals("# Draft", database.cvDraftDao().observe("member").first())
    }

    @Test
    fun `a cancel that fails still clears the tables and reports the failure`() = runTest {
        val dao = database.trackerDao()
        dao.mark("user_a", null, "job_1", "applied", Instant.EPOCH)
        val scheduler = object : TrackerSyncScheduler {
            override suspend fun schedule() = error("not used")

            override suspend fun cancel() = error("WorkManager broken")
        }

        val failure = runCatching { DatabaseUserData(database, scheduler).clearUserData() }.exceptionOrNull()

        assertTrue(failure is IllegalStateException)
        assertTrue(dao.dirty("user_a").isEmpty())
    }
}
