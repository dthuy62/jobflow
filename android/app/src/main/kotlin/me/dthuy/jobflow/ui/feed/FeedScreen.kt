package me.dthuy.jobflow.ui.feed

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import java.time.Duration
import java.time.Instant
import me.dthuy.jobflow.R
import me.dthuy.jobflow.core.common.ErrorAction
import me.dthuy.jobflow.core.common.UiError
import me.dthuy.jobflow.domain.model.JobRemotePolicy
import me.dthuy.jobflow.ui.components.JobFlowListPage
import me.dthuy.jobflow.ui.components.JobFlowSectionTitle
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.Spacing

/**
 * The Job tab, stateless: what shows is decided by [FeedState] alone (see its rules). Opening a job and editing
 * preferences leave the screen, so they are callbacks; retrying, evaluating and signing in are the ViewModel's, so
 * they are intents. [now] only formats "Updated … ago".
 */
@Composable
fun FeedContent(
    state: FeedState,
    contentPadding: PaddingValues,
    onIntent: (FeedIntent) -> Unit,
    onOpenJob: (jobId: String) -> Unit,
    onEditPreferences: () -> Unit,
    modifier: Modifier = Modifier,
    now: Instant = Instant.now(),
) {
    // Rows sit 8 apart (spec); the headline, hero and section title add their own space above.
    JobFlowListPage(
        title = stringResource(R.string.feed_title),
        contentPadding = contentPadding,
        modifier = modifier,
        itemSpacing = Spacing.sm,
    ) {
        val error = state.error
        when {
            state.jobs.isNotEmpty() -> {
                if (error != null) {
                    item(key = "retry", contentType = "retry") {
                        val way = wayOut(error, onIntent)
                        RetryRow(stringResource(error.message), action = way?.first, onAction = way?.second ?: {})
                    }
                }
                jobs(state, now, onIntent, onOpenJob)
            }
            error != null -> item(key = "error", contentType = "message") {
                val way = wayOut(error, onIntent)
                FeedMessage(
                    title = stringResource(R.string.feed_error_title),
                    body = stringResource(error.message),
                    action = way?.first,
                    onAction = way?.second ?: {},
                )
            }
            state.phase == FeedPhase.Loading -> skeleton()
            state.phase == FeedPhase.Matching -> {
                item(key = "matching", contentType = "message") {
                    FeedMessage(
                        title = stringResource(R.string.feed_matching_title),
                        body = stringResource(R.string.feed_matching_body),
                    )
                }
                skeleton()
            }
            else -> item(key = "empty", contentType = "message") {
                FeedMessage(
                    title = stringResource(R.string.feed_empty_title),
                    body = stringResource(R.string.feed_empty_body),
                    action = stringResource(R.string.feed_edit_preferences),
                    onAction = onEditPreferences,
                )
            }
        }
    }
}

/** The button an error offers, by its [ErrorAction]: retry, sign in, or none. */
@Composable
private fun wayOut(error: UiError, onIntent: (FeedIntent) -> Unit): Pair<String, () -> Unit>? = when (error.action) {
    ErrorAction.Retry -> stringResource(R.string.feed_retry) to { onIntent(FeedIntent.Retry) }
    ErrorAction.SignIn -> stringResource(R.string.feed_sign_in) to { onIntent(FeedIntent.SignIn) }
    ErrorAction.None -> null
}

private fun LazyListScope.jobs(
    state: FeedState,
    now: Instant,
    onIntent: (FeedIntent) -> Unit,
    onOpenJob: (String) -> Unit,
) {
    item(key = "headline", contentType = "headline") { Headline(state, now, Modifier.padding(top = Spacing.xs)) }
    val hero = state.jobs.first()
    item(key = jobKey(hero.id), contentType = "hero") {
        HeroCard(hero, onClick = { onOpenJob(hero.id) }, modifier = Modifier.padding(top = Spacing.ms))
    }
    if (state.jobs.size > 1) {
        item(key = "latest", contentType = "section") {
            JobFlowSectionTitle(
                text = stringResource(R.string.feed_latest),
                modifier = Modifier
                    .padding(top = Spacing.ms)
                    .semantics { heading() },
            )
        }
        items(state.jobs.subList(1, state.jobs.size), key = { jobKey(it.id) }, contentType = { "job" }) { job ->
            JobRow(
                job = job,
                onClick = { onOpenJob(job.id) },
                onEvaluate = { onIntent(FeedIntent.Evaluate(job.id)) },
            )
        }
    }
}

/** "12 new jobs fit you" (or the total when nothing is new) over "Updated 2 hours ago". */
@Composable
private fun Headline(state: FeedState, now: Instant, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            text = if (state.newCount > 0) {
                pluralStringResource(R.plurals.feed_headline_new, state.newCount, state.newCount)
            } else {
                pluralStringResource(R.plurals.feed_headline_total, state.totalCount, state.totalCount)
            },
            style = MaterialTheme.typography.titleLarge,
        )
        state.updatedAt?.let { updatedAt ->
            // A server clock ahead of the device's must not read "in 2 minutes"; under a minute reads "just now".
            val ago = if (Duration.between(updatedAt, now) < Duration.ofMinutes(1)) {
                stringResource(R.string.feed_just_now)
            } else {
                DateUtils.getRelativeTimeSpanString(
                    updatedAt.toEpochMilli(),
                    now.toEpochMilli(),
                    DateUtils.MINUTE_IN_MILLIS,
                ).toString()
            }
            Text(
                text = stringResource(R.string.feed_updated, ago),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Skeleton rows, never a blocking spinner; one label speaks for all of them. */
private fun LazyListScope.skeleton() {
    items(SKELETON_ROWS, key = { "skeleton-$it" }, contentType = { "skeleton" }) { index ->
        val label = stringResource(R.string.feed_loading)
        SkeletonRow(
            Modifier.clearAndSetSemantics { if (index == 0) contentDescription = label },
        )
    }
}

private const val SKELETON_ROWS = 5

// Job ids are opaque and could equal a fixed key such as "headline"; the prefix keeps keys unique.
private fun jobKey(id: String) = "job:$id"

/** Sample jobs for previews and screenshots: every trailing state, a remote job without a place, a long title. */
internal val sampleFeedJobs = listOf(
    FeedJob(
        "lumen",
        "Senior Android Engineer",
        "Lumen Labs",
        "Ho Chi Minh City",
        JobRemotePolicy.REMOTE,
        "The Android role you asked for, remote as you want.",
        JobScore.Scored(92),
    ),
    FeedJob(
        "northwind",
        "Mobile Engineer, Kotlin",
        "Northwind",
        "Hanoi",
        JobRemotePolicy.ONSITE,
        "Kotlin, as you asked.",
        JobScore.Scored(82),
    ),
    FeedJob(
        "orchid",
        "Android Developer",
        "Orchid Pay",
        null,
        JobRemotePolicy.REMOTE,
        "Remote, as you want.",
        JobScore.Evaluating,
    ),
    FeedJob(
        "kestrel",
        "Lead Android Engineer, Payments and Platform",
        "Kestrel Studio",
        "Ho Chi Minh City",
        JobRemotePolicy.HYBRID,
        "Lead level, as you asked.",
        JobScore.NotScored,
    ),
    FeedJob(
        "tidewater",
        "Senior Mobile Engineer",
        "Tidewater",
        "Da Nang",
        JobRemotePolicy.ONSITE,
        "Senior mobile, as you asked.",
        JobScore.Failed("Could not read the posting."),
    ),
)

internal val sampleNow: Instant = Instant.parse("2026-12-15T10:00:00Z")

internal val sampleFeed = FeedState(
    phase = FeedPhase.Ready,
    jobs = sampleFeedJobs,
    newCount = 12,
    totalCount = 24,
    updatedAt = sampleNow.minusSeconds(2 * 60 * 60),
)

@Preview
@Composable
private fun FeedContentPreview() {
    JobFlowTheme {
        FeedContent(sampleFeed, PaddingValues(), {}, {}, {}, now = sampleNow)
    }
}

@Preview
@Composable
private fun FeedMatchingPreview() {
    JobFlowTheme {
        FeedContent(FeedState(phase = FeedPhase.Matching), PaddingValues(), {}, {}, {})
    }
}

@Preview
@Composable
private fun FeedEmptyPreview() {
    JobFlowTheme {
        FeedContent(FeedState(phase = FeedPhase.Ready), PaddingValues(), {}, {}, {})
    }
}
