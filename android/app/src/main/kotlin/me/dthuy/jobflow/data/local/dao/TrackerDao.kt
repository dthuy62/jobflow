package me.dthuy.jobflow.data.local.dao

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import java.time.Instant
import kotlinx.coroutines.flow.Flow
import me.dthuy.jobflow.data.local.entity.JobEntity
import me.dthuy.jobflow.data.local.entity.TrackerEntryEntity
import me.dthuy.jobflow.data.local.entity.TrackerEntryWithJob

@Dao
interface TrackerDao {
    /** [status] null means every status. Pending removals (null status) are left out. */
    @Transaction
    @Query(
        "SELECT * FROM tracker_entries WHERE ownerUserId = :ownerUserId AND status IS NOT NULL " +
            "AND (:status IS NULL OR status = :status) " +
            "ORDER BY CASE WHEN :newestFirst THEN updatedAt END DESC, " +
            "CASE WHEN NOT :newestFirst THEN updatedAt END ASC",
    )
    fun observeMarked(ownerUserId: String, status: String?, newestFirst: Boolean): Flow<List<TrackerEntryWithJob>>

    @Query("SELECT status FROM tracker_entries WHERE ownerUserId = :ownerUserId AND jobId = :jobId")
    fun observeStatus(ownerUserId: String, jobId: String): Flow<String?>

    /** Records a mark as not yet sent; [job] is stored too when the caller has it, so the marked list can show it. */
    @Transaction
    suspend fun mark(ownerUserId: String, job: JobEntity?, jobId: String, status: String?, updatedAt: Instant) {
        if (job != null) insertJob(job)
        upsert(TrackerEntryEntity(ownerUserId, jobId, status, updatedAt, dirty = true))
    }

    @Query("SELECT * FROM tracker_entries WHERE ownerUserId = :ownerUserId AND dirty = 1")
    suspend fun dirty(ownerUserId: String): List<TrackerEntryEntity>

    /** Only if the row is still the one that was sent: a newer mark made meanwhile stays dirty. */
    @Query(
        "UPDATE tracker_entries SET dirty = 0 " +
            "WHERE ownerUserId = :ownerUserId AND jobId = :jobId AND updatedAt = :sentUpdatedAt",
    )
    suspend fun clearDirty(ownerUserId: String, jobId: String, sentUpdatedAt: Instant): Int

    @Query(
        "DELETE FROM tracker_entries " +
            "WHERE ownerUserId = :ownerUserId AND jobId = :jobId AND updatedAt = :sentUpdatedAt",
    )
    suspend fun deleteIfUnchanged(ownerUserId: String, jobId: String, sentUpdatedAt: Instant): Int

    /** A PUT's answer, which may be another device's newer mark: stored only if the row is still the one sent. */
    @Transaction
    suspend fun acceptFromServer(fromServer: TrackerEntryWithJob, sentUpdatedAt: Instant) {
        val entry = fromServer.entry
        if (clearDirty(entry.ownerUserId, entry.jobId, sentUpdatedAt) == 0) return
        insertJob(fromServer.job)
        upsert(entry.copy(dirty = false))
    }

    /** Takes the server's list as truth for every row that has nothing waiting to be sent. */
    @Transaction
    suspend fun replaceFromServer(ownerUserId: String, entries: List<TrackerEntryWithJob>) {
        // No id list is bound: Android 8-11 allow 999 SQL variables, and a user can have more marks than that.
        val dirtyIds = dirty(ownerUserId).map { it.jobId }.toSet()
        deleteClean(ownerUserId)
        val fromServer = entries.filter { it.entry.jobId !in dirtyIds }
        insertJobs(fromServer.map { it.job })
        upsertAll(fromServer.map { it.entry })
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertJob(job: JobEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertJobs(jobs: List<JobEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: TrackerEntryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entries: List<TrackerEntryEntity>)

    @Query("DELETE FROM tracker_entries WHERE ownerUserId = :ownerUserId AND dirty = 0")
    suspend fun deleteClean(ownerUserId: String)
}
