package me.dthuy.jobflow.data.local.entity

import androidx.room3.Entity
import androidx.room3.PrimaryKey
import java.time.Instant
import me.dthuy.jobflow.data.remote.dto.FeedPageDto
import me.dthuy.jobflow.data.remote.dto.isMatching
import me.dthuy.jobflow.domain.model.FeedOverview

/**
 * What the last sync said about one user's feed: the server's counts and whether it is still matching.
 */
@Entity(tableName = "feed_overview")
data class FeedOverviewEntity(
    @PrimaryKey val ownerUserId: String,
    val newCount: Int,
    val totalCount: Int,
    val lastScanAtEpochMillis: Long?,
    val matching: Boolean,
)

/** [newCount] is what the server counts as new since the user last opened the feed. */
fun FeedPageDto.toOverviewEntity(ownerUserId: String): FeedOverviewEntity = FeedOverviewEntity(
    ownerUserId = ownerUserId,
    newCount = overview?.newCount?.toInt() ?: 0,
    totalCount = overview?.totalCount?.toInt() ?: items.size,
    lastScanAtEpochMillis = overview?.lastScanAt?.let { Instant.parse(it).toEpochMilli() },
    matching = isMatching,
)

fun FeedOverviewEntity.toDomain(): FeedOverview = FeedOverview(
    newCount = newCount,
    totalCount = totalCount,
    lastScanAt = lastScanAtEpochMillis?.let(Instant::ofEpochMilli),
)
