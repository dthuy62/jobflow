package me.dthuy.jobflow.ui.feed

import java.time.Duration
import java.time.Instant
import me.dthuy.jobflow.R
import me.dthuy.jobflow.core.common.ErrorAction
import me.dthuy.jobflow.core.common.UiError
import me.dthuy.jobflow.domain.model.FeedItem
import me.dthuy.jobflow.domain.model.JobRemotePolicy

/** Where loading the feed is, before its jobs decide what shows. */
enum class FeedPhase { Loading, Matching, Ready }

/**
 * What the ViewModel holds for the feed: the loaded jobs and what it knows about them. [toUiState] turns it into what
 * the screen shows.
 */
data class FeedSnapshot(
    val phase: FeedPhase = FeedPhase.Loading,
    /** Newest and best first, as `GET /feed` orders them. */
    val jobs: List<FeedJob> = emptyList(),
    /** Matches first seen since the user last opened the feed. */
    val newCount: Int = 0,
    val totalCount: Int = 0,
    /** The last server scan, not the device sync, which would nearly always read "just now". */
    val updatedAt: Instant? = null,
    val error: UiError? = null,
    /** Whether to offer new-job alerts; asked once, on a feed with jobs. */
    val offerAlerts: Boolean = false,
    /** A pull to refresh is waiting for its sync. */
    val refreshing: Boolean = false,
)

/**
 * The feed's presentation rules, in order. Jobs win: with jobs and an error (offline, server down) the cached jobs stay
 * and the error becomes a banner above them. Without jobs an error shows full screen, then the phase decides, so an
 * unfinished match never reads as "no matches". [now] is the device clock, passed in so the ViewModel can tick it.
 */
fun FeedSnapshot.toUiState(now: Instant): FeedUiState {
    val error = error?.toFeedError()
    val hero = jobs.firstOrNull()
    return when {
        hero != null -> FeedUiState.Content(
            headline = if (newCount > 0) Headline.New(newCount) else Headline.Total(totalCount),
            updated = updatedAt?.let { updated(it, now) },
            hero = hero,
            rest = jobs.drop(1),
            banner = error,
            offerAlerts = offerAlerts,
            // Jobs still matching are the old choices' jobs: they stay, marked as updating, until the new ones land.
            updating = phase == FeedPhase.Matching,
            refreshing = refreshing,
        )
        error != null -> FeedUiState.Failed(error)
        phase == FeedPhase.Loading -> FeedUiState.Loading
        phase == FeedPhase.Matching -> FeedUiState.Matching
        else -> FeedUiState.Empty
    }
}

// A server clock ahead of the device's must not read "in 2 minutes"; under a minute reads "just now".
private fun updated(at: Instant, now: Instant): Updated =
    if (Duration.between(at, now) < Duration.ofMinutes(1)) Updated.JustNow else Updated.Ago(at, now)

/** The button an error offers, by its [ErrorAction]: retry, sign in, or none. */
fun UiError.toFeedError(): FeedError = FeedError(
    message = message,
    wayOut = when (action) {
        ErrorAction.Retry -> WayOut(R.string.feed_retry, FeedIntent.Retry)
        ErrorAction.SignIn -> WayOut(R.string.feed_sign_in, FeedIntent.SignIn)
        ErrorAction.None -> null
    },
    code = code,
)

/** A domain feed item as a row; [score] comes from the evaluations API, not the feed. */
fun FeedItem.toFeedJob(score: JobScore): FeedJob = FeedJob(
    id = job.jobId,
    title = job.title,
    company = job.company,
    place = job.location?.let(JobPlace::Named) ?: job.remotePolicy.toJobPlace(),
    // The contract promises a reason, but one bad item must not crash the whole feed.
    reason = reasons.firstOrNull()?.takeIf { it.isNotBlank() },
    score = score,
)

private fun JobRemotePolicy.toJobPlace(): JobPlace? = when (this) {
    JobRemotePolicy.REMOTE -> JobPlace.Remote
    JobRemotePolicy.HYBRID -> JobPlace.Hybrid
    JobRemotePolicy.ONSITE -> JobPlace.OnSite
    JobRemotePolicy.UNKNOWN -> null
}
