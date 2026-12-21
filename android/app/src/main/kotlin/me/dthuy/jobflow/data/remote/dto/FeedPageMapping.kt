package me.dthuy.jobflow.data.remote.dto

import java.time.Instant
import kotlin.math.roundToInt
import me.dthuy.jobflow.data.local.entity.toDomain
import me.dthuy.jobflow.data.local.entity.toEntity
import me.dthuy.jobflow.data.remote.toWireEnum
import me.dthuy.jobflow.domain.model.EvaluationStage
import me.dthuy.jobflow.domain.model.FeedEvaluation
import me.dthuy.jobflow.domain.model.FeedItem
import me.dthuy.jobflow.domain.model.FeedOverview
import me.dthuy.jobflow.domain.model.FeedPage
import me.dthuy.jobflow.domain.model.JobPosting
import me.dthuy.jobflow.domain.model.TrackerStatus

/** An unknown state from a newer server reads as ready: the items are what it has. */
val FeedPageDto.isMatching: Boolean get() = state == "matching"

fun FeedPageDto.toDomain(): FeedPage = FeedPage(
    items = items.map { it.toDomain() },
    nextCursor = nextCursor,
    isMatching = isMatching,
    overview = overview?.let {
        FeedOverview(
            newCount = it.newCount.toInt(),
            totalCount = it.totalCount.toInt(),
            lastScanAt = it.lastScanAt?.let(Instant::parse),
        )
    },
)

// The job goes through the cache's own mapping, so the wire enums read the same way everywhere.
fun FeedItemDto.toDomain(): FeedItem = FeedItem(
    job = job.toEntity().toDomain(),
    reasons = reasons,
    trackerStatus = trackerStatus?.toWireEnum(TrackerStatus::wireValue),
    matchedAt = Instant.parse(matchedAt),
    evaluation = evaluation?.let {
        FeedEvaluation(stage = it.stage.toWireEnum(EvaluationStage::wireValue), score = it.score?.roundToInt())
    },
)

// Through the feed's own job mapping, so a job reads the same in the list and in its detail.
fun JobDto.toDomain(): JobPosting = JobPosting(
    job = JobSummaryDto(jobId, title, company, location, remotePolicy, salary, url, firstSeenAt, closed)
        .toEntity()
        .toDomain(),
    description = descriptionText,
)
