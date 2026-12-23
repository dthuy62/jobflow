package me.dthuy.jobflow.data.local.dao

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import kotlinx.coroutines.flow.Flow
import me.dthuy.jobflow.data.local.entity.FeedMatchEntity
import me.dthuy.jobflow.data.local.entity.FeedMatchWithJob
import me.dthuy.jobflow.data.local.entity.FeedOverviewEntity
import me.dthuy.jobflow.data.local.entity.JobEntity

@Dao
interface FeedDao {
    @Transaction
    @Query(
        "SELECT f.ownerUserId, f.jobId, f.position, f.reasons, f.matchedAt, f.evaluationStage, f.evaluationScore, " +
            // A local row wins, even with a null status (a removal not yet sent); no local row shows the server's.
            "CASE WHEN t.jobId IS NULL THEN f.trackerStatus ELSE t.status END AS trackerStatus " +
            "FROM feed_matches f LEFT JOIN tracker_entries t ON t.ownerUserId = f.ownerUserId AND t.jobId = f.jobId " +
            "WHERE f.ownerUserId = :ownerUserId AND t.status IS NOT 'skipped' ORDER BY f.position",
    )
    fun observeFeed(ownerUserId: String): Flow<List<FeedMatchWithJob>>

    // shortcut: holds the feed's first page only, add an append when a screen pages through it.
    @Transaction
    suspend fun replaceFeed(ownerUserId: String, feed: List<FeedMatchWithJob>) {
        deleteItems(ownerUserId)
        insertJobs(feed.map { it.job })
        insertItems(feed.map { it.item })
        deleteUnusedJobs()
    }

    @Query("SELECT * FROM feed_overview WHERE ownerUserId = :ownerUserId")
    fun observeOverview(ownerUserId: String): Flow<FeedOverviewEntity?>

    /** Stores a synced first page and its overview together, so a reader never sees one without the other. */
    @Transaction
    suspend fun saveFeed(ownerUserId: String, feed: List<FeedMatchWithJob>, overview: FeedOverviewEntity) {
        replaceFeed(ownerUserId, feed)
        insertOverview(overview)
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOverview(overview: FeedOverviewEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertJobs(jobs: List<JobEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItems(items: List<FeedMatchEntity>)

    @Query("DELETE FROM feed_matches WHERE ownerUserId = :ownerUserId")
    suspend fun deleteItems(ownerUserId: String)

    @Query(
        "DELETE FROM jobs WHERE jobId NOT IN (SELECT jobId FROM feed_matches) " +
            "AND jobId NOT IN (SELECT jobId FROM tracker_entries)",
    )
    suspend fun deleteUnusedJobs()
}
