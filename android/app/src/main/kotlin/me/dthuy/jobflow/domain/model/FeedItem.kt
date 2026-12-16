package me.dthuy.jobflow.domain.model

import java.time.Instant

data class FeedItem(
    val job: Job,
    val reasons: List<String>,
    val trackerStatus: TrackerStatus?,
    val matchedAt: Instant,
    /** The AI evaluation of this job for this user; null until one is asked for. */
    val evaluation: FeedEvaluation? = null,
)

/** [score] is 0 to 100, present once [stage] is [EvaluationStage.DONE]. */
data class FeedEvaluation(val stage: EvaluationStage, val score: Int?)

enum class EvaluationStage(val wireValue: String) {
    QUEUED("queued"),
    FETCHING_JOB("fetching_job"),
    ANALYZING("analyzing"),
    WRITING_REPORT("writing_report"),
    DONE("done"),
    FAILED("failed"),
    UNKNOWN("unknown"),
}

/**
 * One page of the user's matches, best first. [matching] means the latest preferences are not matched yet, so the
 * items may be from the ones before, or none; ask again shortly. [overview] is on the first page only.
 */
data class FeedPage(
    val items: List<FeedItem>,
    val nextCursor: String?,
    val isMatching: Boolean,
    val overview: FeedOverview?,
)

/** [newCount] is the matches since the first page was last fetched; fetching it resets the count. */
data class FeedOverview(val newCount: Int, val totalCount: Int, val lastScanAt: Instant?)

enum class TrackerStatus(val wireValue: String) {
    APPLIED("applied"),
    INTERVIEW("interview"),
    REJECTED("rejected"),
    SKIPPED("skipped"),
    UNKNOWN("unknown"),
}
