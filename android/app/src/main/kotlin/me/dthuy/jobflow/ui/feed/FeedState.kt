package me.dthuy.jobflow.ui.feed

import androidx.compose.runtime.Immutable
import java.time.Instant
import me.dthuy.jobflow.core.common.UiError
import me.dthuy.jobflow.core.mvi.UiIntent
import me.dthuy.jobflow.core.mvi.UiState
import me.dthuy.jobflow.domain.model.FeedItem
import me.dthuy.jobflow.domain.model.JobRemotePolicy

/** Where the feed is, before its jobs decide what shows. */
enum class FeedPhase {
    /** First load, nothing cached yet: skeleton rows. */
    Loading,

    /** Preferences saved, the first match not finished: orb and skeleton rows, never a false "no matches". */
    Matching,

    /** The server answered; with no [FeedState.jobs] that means no matches. */
    Ready,
}

/**
 * The Job tab. Jobs win over everything else: with jobs and an [error] (offline, server down) the cached jobs stay
 * and a retry row sits above them. Without jobs, [error] shows full screen, then [phase] decides.
 */
@Immutable
data class FeedState(
    val phase: FeedPhase = FeedPhase.Loading,
    /** Newest and best first, as `GET /feed` orders them; the first is the hero card. */
    val jobs: List<FeedJob> = emptyList(),
    /** Matches first seen since the user last opened the feed. 0 falls back to [totalCount] in the headline. */
    val newCount: Int = 0,
    val totalCount: Int = 0,
    /** The last server scan, not the device sync, which would nearly always read "just now". */
    val updatedAt: Instant? = null,
    val error: UiError? = null,
) : UiState

/** One feed row, already shaped for display. [reason] is the first match reason (or blank), on the hero card. */
@Immutable
data class FeedJob(
    val id: String,
    val title: String,
    val company: String,
    val location: String?,
    val remotePolicy: JobRemotePolicy,
    val reason: String,
    val score: JobScore,
)

/** A job's AI score: from the evaluations API, not the feed. Having none is normal, not second class. */
@Immutable
sealed interface JobScore {
    /** [value] is the contract's 0 to 100. */
    data class Scored(val value: Int) : JobScore

    data object Evaluating : JobScore

    data object NotScored : JobScore

    /** The last evaluation failed; [message] is the API's `failureMessage`, shown on the row with a retry. */
    data class Failed(val message: String) : JobScore
}

/** The score as the owner thinks of it: out of 5, one decimal, rounded half up ("82" is "4.1"). */
fun JobScore.Scored.outOfFive(): String {
    val tenths = (value + 1) / 2
    return "${tenths / TENTHS}.${tenths % TENTHS}"
}

private const val TENTHS = 10

fun FeedItem.toFeedJob(score: JobScore): FeedJob = FeedJob(
    id = job.jobId,
    title = job.title,
    company = job.company,
    location = job.location,
    remotePolicy = job.remotePolicy,
    // The contract promises a reason, but one bad item must not crash the whole feed.
    reason = reasons.firstOrNull().orEmpty(),
    score = score,
)

sealed interface FeedIntent : UiIntent {
    data object Retry : FeedIntent

    /** Open the sign-in sheet, which the ViewModel shows as state (spec: "Sign-in needed"). */
    data object SignIn : FeedIntent

    /** Start an AI evaluation; the ViewModel opens sign-in first for a guest. */
    data class Evaluate(val jobId: String) : FeedIntent
}
