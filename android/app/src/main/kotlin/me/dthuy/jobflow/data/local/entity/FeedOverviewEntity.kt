package me.dthuy.jobflow.data.local.entity

import androidx.room3.Entity
import androidx.room3.PrimaryKey
import java.time.Instant
import me.dthuy.jobflow.domain.model.FeedOverview

/**
 * What the last sync said about one user's feed. [newCount] is the matches the user has not seen yet: the server resets
 * its count on every fetch, so a background sync adds to it and opening the feed clears it.
 */
@Entity(tableName = "feed_overview")
data class FeedOverviewEntity(
    @PrimaryKey val ownerUserId: String,
    val newCount: Int,
    val totalCount: Int,
    val lastScanAtEpochMillis: Long?,
    val matching: Boolean,
)

fun FeedOverviewEntity.toDomain(): FeedOverview = FeedOverview(
    newCount = newCount,
    totalCount = totalCount,
    lastScanAt = lastScanAtEpochMillis?.let(Instant::ofEpochMilli),
)
