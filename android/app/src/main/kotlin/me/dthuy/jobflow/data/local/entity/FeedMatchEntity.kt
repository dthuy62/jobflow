package me.dthuy.jobflow.data.local.entity

import androidx.room3.Embedded
import androidx.room3.Entity
import androidx.room3.Index
import androidx.room3.Relation
import java.time.Instant
import kotlin.math.roundToInt
import me.dthuy.jobflow.data.remote.dto.FeedItemDto
import me.dthuy.jobflow.data.remote.toWireEnum
import me.dthuy.jobflow.domain.model.EvaluationStage
import me.dthuy.jobflow.domain.model.FeedEvaluation
import me.dthuy.jobflow.domain.model.FeedItem
import me.dthuy.jobflow.domain.model.TrackerStatus

/** One job in one user's feed. [ownerUserId] is in the key, so one account never reads another's feed. */
@Entity(tableName = "feed_matches", primaryKeys = ["ownerUserId", "jobId"], indices = [Index("jobId")])
data class FeedMatchEntity(
    val ownerUserId: String,
    val jobId: String,
    val position: Int,
    val reasons: List<String>,
    val trackerStatus: String?,
    val matchedAt: Instant,
    /** The AI evaluation's wire stage and 0 to 100 score; both null before one is asked for. */
    val evaluationStage: String? = null,
    val evaluationScore: Int? = null,
)

data class FeedMatchWithJob(
    @Embedded val item: FeedMatchEntity,
    @Relation(parentColumns = ["jobId"], entityColumns = ["jobId"]) val job: JobEntity,
)

fun FeedItemDto.toEntity(ownerUserId: String, position: Int): FeedMatchWithJob = FeedMatchWithJob(
    item = FeedMatchEntity(
        ownerUserId = ownerUserId,
        jobId = job.jobId,
        position = position,
        reasons = reasons,
        trackerStatus = trackerStatus,
        matchedAt = Instant.parse(matchedAt),
        evaluationStage = evaluation?.stage,
        evaluationScore = evaluation?.score?.roundToInt(),
    ),
    job = job.toEntity(),
)

fun FeedMatchWithJob.toDomain(): FeedItem = FeedItem(
    job = job.toDomain(),
    reasons = item.reasons,
    trackerStatus = item.trackerStatus?.toWireEnum(TrackerStatus::wireValue),
    matchedAt = item.matchedAt,
    evaluation = item.evaluationStage?.let {
        FeedEvaluation(stage = it.toWireEnum(EvaluationStage::wireValue), score = item.evaluationScore)
    },
)
