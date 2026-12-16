package me.dthuy.jobflow.data.local.dao

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import kotlinx.coroutines.flow.Flow
import me.dthuy.jobflow.data.local.entity.FeedItemEntity
import me.dthuy.jobflow.data.local.entity.FeedItemWithJob
import me.dthuy.jobflow.data.local.entity.FeedOverviewEntity
import me.dthuy.jobflow.data.local.entity.JobEntity

@Dao
interface FeedDao {
    @Transaction
    @Query("SELECT * FROM feed_item WHERE ownerUserId = :ownerUserId ORDER BY position")
    fun observeFeed(ownerUserId: String): Flow<List<FeedItemWithJob>>

    // shortcut: holds the feed's first page only, add an append when a screen pages through it.
    @Transaction
    suspend fun replaceFeed(ownerUserId: String, feed: List<FeedItemWithJob>) {
        deleteItems(ownerUserId)
        insertJobs(feed.map { it.job })
        insertItems(feed.map { it.item })
        deleteUnusedJobs()
    }

    @Query("SELECT * FROM feed_overview WHERE ownerUserId = :ownerUserId")
    fun observeOverview(ownerUserId: String): Flow<FeedOverviewEntity?>

    /**
     * Stores a synced first page in one transaction and returns the unseen count. The server's [overview] counts only
     * what is new since its last fetch, so it adds to what is still unseen; [seen] means the user is looking at the
     * feed, so the total is returned and the stored count starts again at zero.
     */
    @Transaction
    suspend fun saveFeed(
        ownerUserId: String,
        feed: List<FeedItemWithJob>,
        overview: FeedOverviewEntity,
        seen: Boolean,
    ): Int {
        val unseen = (overview(ownerUserId)?.newCount ?: 0) + overview.newCount
        replaceFeed(ownerUserId, feed)
        insertOverview(overview.copy(newCount = if (seen) 0 else unseen))
        return unseen
    }

    @Query("SELECT * FROM feed_overview WHERE ownerUserId = :ownerUserId")
    suspend fun overview(ownerUserId: String): FeedOverviewEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOverview(overview: FeedOverviewEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertJobs(jobs: List<JobEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertItems(items: List<FeedItemEntity>)

    @Query("DELETE FROM feed_item WHERE ownerUserId = :ownerUserId")
    suspend fun deleteItems(ownerUserId: String)

    @Query("DELETE FROM job WHERE jobId NOT IN (SELECT jobId FROM feed_item)")
    suspend fun deleteUnusedJobs()
}
