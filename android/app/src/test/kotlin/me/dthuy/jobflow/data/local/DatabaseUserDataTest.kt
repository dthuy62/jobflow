package me.dthuy.jobflow.data.local

import android.content.ContextWrapper
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.dthuy.jobflow.data.local.entity.CvDraftEntity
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
