package me.dthuy.jobflow.ui.feed

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import java.time.Instant
import me.dthuy.jobflow.core.common.ErrorCode
import me.dthuy.jobflow.core.mvi.UiIntent
import me.dthuy.jobflow.core.mvi.UiState

/**
 * What the Job tab shows, decided by [toUiState]. The screen only renders it: one case per screen state, so
 * combinations that cannot happen (an empty feed with a hero card, an error both full screen and as a banner) cannot be
 * built.
 */
@Immutable
sealed interface FeedUiState : UiState {
    /** First load, nothing cached yet: skeleton rows, never a blocking spinner. */
    data object Loading : FeedUiState

    /** Preferences saved, the first match not finished: orb and skeleton rows, never a false "no matches". */
    data object Matching : FeedUiState

    /** Matching finished and nothing fits. */
    data object Empty : FeedUiState

    /** No jobs to show and the load failed. */
    data class Failed(val error: FeedError) : FeedUiState

    /** Jobs, newest and best first: [hero] on the black card, [rest] as rows; [banner] when cached jobs may be old. */
    data class Content(
        val headline: Headline,
        val updated: Updated?,
        val hero: FeedJob,
        val rest: List<FeedJob>,
        val banner: FeedError?,
        /** Show the card that asks for notification permission; the screen also checks it is not granted yet. */
        val offerAlerts: Boolean = false,
        /** These jobs fit the old choices; the new ones are being matched and replace them when the push lands. */
        val updating: Boolean = false,
        /** A pull to refresh is running. */
        val refreshing: Boolean = false,
    ) : FeedUiState
}

/** "12 new jobs fit you", or the total when nothing is new. */
@Immutable
sealed interface Headline {
    data class New(val count: Int) : Headline

    data class Total(val count: Int) : Headline
}

/** When the server last scanned. [Ago] carries both instants so the screen only formats them. */
@Immutable
sealed interface Updated {
    data object JustNow : Updated

    data class Ago(val at: Instant, val now: Instant) : Updated
}

/** An error's message and the one button it offers, if any. */
@Immutable
data class FeedError(@param:StringRes val message: Int, val wayOut: WayOut?, val code: ErrorCode? = null)

/** A button label and the intent it sends. */
@Immutable
data class WayOut(@param:StringRes val label: Int, val intent: FeedIntent)

/** One feed job, shaped for display by [toFeedJob]. */
@Immutable
data class FeedJob(
    val id: String,
    val title: String,
    val company: String,
    /** Shown after the company; null when the posting says nothing about place or work mode. */
    val place: JobPlace?,
    /** The first match reason, for the hero card; null when there is none. */
    val reason: String?,
    val score: JobScore,
)

/** Where a job is: the posting's location, or its work mode when it names no location. */
@Immutable
sealed interface JobPlace {
    data class Named(val name: String) : JobPlace

    data object Remote : JobPlace

    data object Hybrid : JobPlace

    data object OnSite : JobPlace
}

/** A job's AI score: from the evaluations API, not the feed. Having none is normal, not second class. */
@Immutable
sealed interface JobScore {
    /** [value] is the contract's 0 to 100. */
    data class Scored(val value: Int) : JobScore

    data object Evaluating : JobScore

    data object NotScored : JobScore

    /** The last evaluation failed; [message] is the API's `failureMessage`, shown on the row with a retry. */
    data class Failed(val message: String) : JobScore

    /** No evaluation and none can be asked for yet: the row shows no score and no button. */
    data object Unavailable : JobScore
}

/** The score as the owner thinks of it: out of 5, one decimal, rounded half up ("82" is "4.1"). */
fun JobScore.Scored.outOfFive(): String {
    val tenths = (value + 1) / 2
    return "${tenths / TENTHS}.${tenths % TENTHS}"
}

private const val TENTHS = 10

sealed interface FeedIntent : UiIntent {
    data object Retry : FeedIntent

    /** The user pulled to refresh: sync again within this visit. */
    data object Refresh : FeedIntent

    /** The tab left the screen; [changingConfiguration] (a rotation) means it comes straight back, not a new visit. */
    data class Hidden(val changingConfiguration: Boolean) : FeedIntent

    /** The user answered the alerts card, either way: it does not come back. */
    data object AlertsAnswered : FeedIntent

    /** The tab came on screen: sync and mark the feed seen. Sent each time, so a return to the tab is a visit. */
    data object Shown : FeedIntent

    /** A minute passed while the screen is visible, so "Updated 2 hours ago" moves on. */
    data object Tick : FeedIntent

    /** Open the sign-in sheet, which the ViewModel shows as state (spec: "Sign-in needed"). */
    data object SignIn : FeedIntent

    /** Start an AI evaluation; the ViewModel opens sign-in first for a guest. */
    data class Evaluate(val jobId: String) : FeedIntent
}
