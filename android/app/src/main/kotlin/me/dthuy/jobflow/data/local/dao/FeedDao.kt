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

    /** Stores a synced first page and its overview together, so a reader never sees one without the other. */
    @Transaction
    suspend fun saveFeed(ownerUserId: String, feed: List<FeedItemWithJob>, overview: FeedOverviewEntity) {
        replaceFeed(ownerUserId, feed)
        insertOverview(overview)
    }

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
