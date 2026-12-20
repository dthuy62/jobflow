package me.dthuy.jobflow.ui.feed

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateUtils
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import java.time.Instant
import kotlinx.coroutines.delay
import me.dthuy.jobflow.R
import me.dthuy.jobflow.ui.components.JobFlowLazyScaffold
import me.dthuy.jobflow.ui.components.JobFlowListPosition
import me.dthuy.jobflow.ui.components.JobFlowSectionHeader
import me.dthuy.jobflow.ui.components.LocalPageHeight
import me.dthuy.jobflow.ui.components.PageHeight
import me.dthuy.jobflow.ui.components.PullRefresh
import me.dthuy.jobflow.ui.components.errorText
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.Spacing

/**
 * The Job tab, stateless: it renders [FeedUiState] and decides nothing (the rules live in [toUiState]). Opening a job
 * and editing preferences leave the screen, so they are callbacks; retrying, evaluating and signing in are the
 * ViewModel's, so they are intents.
 */
/** The Job tab: state from [FeedViewModel], navigation out through callbacks. */
@Composable
fun FeedScreen(
    contentPadding: PaddingValues,
    onOpenJob: (jobId: String) -> Unit,
    onEditPreferences: () -> Unit,
    // Told the feed's first job when there is one; null where nothing should open by itself.
    onFirstJob: ((jobId: String) -> Unit)? = null,
    viewModel: FeedViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val firstJob = (state as? FeedUiState.Content)?.hero?.id
    val tellFirstJob by rememberUpdatedState(onFirstJob)
    // Again when the window gains a second pane, not only when the feed changes.
    LaunchedEffect(firstJob, onFirstJob != null) {
        if (firstJob != null) tellFirstJob?.invoke(firstJob)
    }
    // Android's dialog sits at the screen boundary; the card asks first, and either answer closes it for good.
    val context = LocalContext.current
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.onIntent(FeedIntent.AlertsAnswered)
    }
    val canAskAlerts = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED
    // Only while the tab is on screen: a hidden or backgrounded app does not wake each minute.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val activity = LocalActivity.current
    // Told before the next Shown: a stop for a rotation is not the end of a visit.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        viewModel.onIntent(FeedIntent.Hidden(activity?.isChangingConfigurations == true))
    }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            viewModel.onIntent(FeedIntent.Shown)
            while (true) {
                delay(TICK_MILLIS)
                viewModel.onIntent(FeedIntent.Tick)
            }
        }
    }
    FeedContent(
        state = state,
        contentPadding = contentPadding,
        onIntent = viewModel::onIntent,
        onOpenJob = onOpenJob,
        onEditPreferences = onEditPreferences,
        onEnableAlerts = if (canAskAlerts) {
            { askPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }
        } else {
            null
        },
    )
}

@Composable
fun FeedContent(
    state: FeedUiState,
    contentPadding: PaddingValues,
    onIntent: (FeedIntent) -> Unit,
    onOpenJob: (jobId: String) -> Unit,
    onEditPreferences: () -> Unit,
    modifier: Modifier = Modifier,
    // Null below Android 13 or once granted: there is nothing to ask.
    onEnableAlerts: (() -> Unit)? = null,
) {
    // Rows of a group touch; the subtitle, hero and section label add their own space above.
    JobFlowLazyScaffold(
        title = stringResource(R.string.feed_title),
        contentPadding = contentPadding,
        modifier = modifier,
        subtitle = (state as? FeedUiState.Content)?.let { summary(it.headline, it.updated) },
        itemSpacing = 0.dp,
        refresh = PullRefresh(running = (state as? FeedUiState.Content)?.refreshing == true) {
            onIntent(FeedIntent.Refresh)
        },
    ) {
        when (state) {
            is FeedUiState.Content -> {
                if (state.offerAlerts && onEnableAlerts != null) {
                    item(key = FeedItemType.Alerts, contentType = FeedItemType.Alerts) {
                        AlertsCard(
                            onEnable = onEnableAlerts,
                            onLater = { onIntent(FeedIntent.AlertsAnswered) },
                            modifier = Modifier.padding(bottom = Spacing.sm),
                        )
                    }
                }
                content(state, onIntent, onOpenJob)
            }
            is FeedUiState.Failed -> item(key = FeedItemType.Message, contentType = FeedItemType.Message) {
                FeedMessage(
                    title = stringResource(R.string.feed_error_title),
                    body = errorText(state.error.message, state.error.code),
                    action = state.error.wayOut?.let { stringResource(it.label) },
                    onAction = { state.error.wayOut?.let { onIntent(it.intent) } },
                )
            }
            FeedUiState.Loading -> skeleton()
            FeedUiState.Matching -> {
                item(key = FeedItemType.Message, contentType = FeedItemType.Message) {
                    FeedMessage(
                        title = stringResource(R.string.feed_matching_title),
                        body = stringResource(R.string.feed_matching_body),
                        // The push normally fills the feed in; this is the way out when it is late or lost.
                        action = stringResource(R.string.feed_refresh),
                        onAction = { onIntent(FeedIntent.Retry) },
                    )
                }
                skeleton()
            }
            FeedUiState.Empty -> item(key = FeedItemType.Message, contentType = FeedItemType.Message) {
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

/** Every kind of item in the feed's list: its key where there is one of it, and its content type. */
private enum class FeedItemType { Alerts, Banner, Updating, Message, Hero, Section, Job, Skeleton }

private fun LazyListScope.content(
    state: FeedUiState.Content,
    onIntent: (FeedIntent) -> Unit,
    onOpenJob: (String) -> Unit,
) {
    state.banner?.let { banner ->
        item(key = FeedItemType.Banner, contentType = FeedItemType.Banner) {
            RetryRow(
                message = errorText(banner.message, banner.code),
                action = banner.wayOut?.let { stringResource(it.label) },
                onAction = { banner.wayOut?.let { onIntent(it.intent) } },
                modifier = Modifier.feedMotion(this).padding(bottom = Spacing.sm),
            )
        }
    }
    if (state.updating) {
        item(key = FeedItemType.Updating, contentType = FeedItemType.Updating) {
            UpdatingCard(Modifier.feedMotion(this).padding(bottom = Spacing.sm))
        }
    }
    val hero = state.hero
    item(key = jobKey(hero.id), contentType = FeedItemType.Hero) {
        // On a very short window the hero is an ordinary row, so the list starts at once.
        if (LocalPageHeight.current == PageHeight.VeryShort) {
            JobRow(
                job = hero,
                position = JobFlowListPosition.Only,
                onClick = { onOpenJob(hero.id) },
                onEvaluate = { onIntent(FeedIntent.Evaluate(hero.id)) },
                modifier = Modifier.feedMotion(this).padding(top = Spacing.sm),
            )
        } else {
            HeroCard(hero, onClick = {
                onOpenJob(hero.id)
            }, modifier = Modifier.feedMotion(this).padding(top = Spacing.sm))
        }
    }
    if (state.rest.isNotEmpty()) {
        item(key = FeedItemType.Section, contentType = FeedItemType.Section) {
            JobFlowSectionHeader(
                text = stringResource(R.string.feed_latest),
                modifier = Modifier
                    .padding(start = Spacing.xs, top = Spacing.lg, bottom = Spacing.sm)
                    .semantics { heading() },
            )
        }
        itemsIndexed(state.rest, key = { _, job -> jobKey(job.id) }, contentType = { _, _ -> FeedItemType.Job }) {
                index,
                job,
            ->
            JobRow(
                job = job,
                position = JobFlowListPosition.of(index, state.rest.size),
                onClick = { onOpenJob(job.id) },
                onEvaluate = { onIntent(FeedIntent.Evaluate(job.id)) },
                modifier = Modifier.feedMotion(this),
            )
        }
    }
}

/** When the new matches land, rows fade and slide into place on the theme's springs instead of jumping. */
@Composable
private fun Modifier.feedMotion(item: LazyItemScope): Modifier {
    val motion = MaterialTheme.motionScheme
    return with(item) {
        animateItem(
            fadeInSpec = motion.defaultEffectsSpec(),
            placementSpec = motion.defaultSpatialSpec(),
            fadeOutSpec = motion.defaultEffectsSpec(),
        )
    }
}

/** One quiet line under the page title: "12 new jobs fit you · Updated 2 hours ago", or the total when none is new. */
@Composable
private fun summary(headline: Headline, updated: Updated?): String {
    val count = when (headline) {
        is Headline.New -> pluralStringResource(R.plurals.feed_headline_new, headline.count, headline.count)
        is Headline.Total -> pluralStringResource(R.plurals.feed_headline_total, headline.count, headline.count)
    }
    val ago = when (updated) {
        null -> null
        Updated.JustNow -> stringResource(R.string.feed_just_now)
        is Updated.Ago -> DateUtils.getRelativeTimeSpanString(
            updated.at.toEpochMilli(),
            updated.now.toEpochMilli(),
            DateUtils.MINUTE_IN_MILLIS,
        ).toString()
    }
    return if (ago ==
        null
    ) {
        count
    } else {
        stringResource(R.string.feed_subtitle, count, stringResource(R.string.feed_updated, ago))
    }
}

/** Skeleton rows, never a blocking spinner; one label speaks for all of them. */
private fun LazyListScope.skeleton() {
    items(SKELETON_ROWS, key = { "${FeedItemType.Skeleton}:$it" }, contentType = { FeedItemType.Skeleton }) { index ->
        val label = stringResource(R.string.feed_loading)
        SkeletonRow(
            position = JobFlowListPosition.of(index, SKELETON_ROWS),
            modifier = Modifier.clearAndSetSemantics { if (index == 0) contentDescription = label },
        )
    }
}

private const val SKELETON_ROWS = 5

// Job ids are opaque and could equal another item's key; the prefix keeps keys unique.
private fun jobKey(id: String) = "job:$id"

/** Sample jobs for previews and screenshots: every trailing state, a remote job without a place, a long title. */
internal val sampleFeedJobs = listOf(
    FeedJob(
        id = "lumen",
        title = "Senior Android Engineer",
        company = "Lumen Labs",
        place = JobPlace.Named("Ho Chi Minh City"),
        reason = "The Android role you asked for, remote as you want.",
        score = JobScore.Scored(92),
    ),
    FeedJob(
        id = "northwind",
        title = "Mobile Engineer, Kotlin",
        company = "Northwind",
        place = JobPlace.Named("Hanoi"),
        reason = "Kotlin, as you asked.",
        score = JobScore.Scored(82),
    ),
    FeedJob(
        id = "orchid",
        title = "Android Developer",
        company = "Orchid Pay",
        place = JobPlace.Remote,
        reason = "Remote, as you want.",
        score = JobScore.Evaluating,
    ),
    FeedJob(
        id = "kestrel",
        title = "Lead Android Engineer, Payments and Platform",
        company = "Kestrel Studio",
        place = JobPlace.Named("Ho Chi Minh City"),
        reason = "Lead level, as you asked.",
        score = JobScore.NotScored,
    ),
    FeedJob(
        id = "tidewater",
        title = "Senior Mobile Engineer",
        company = "Tidewater",
        place = JobPlace.Named("Da Nang"),
        reason = "Senior mobile, as you asked.",
        score = JobScore.Failed("Could not read the posting."),
    ),
)

internal val sampleNow: Instant = Instant.parse("2026-12-15T10:00:00Z")

internal val sampleSnapshot = FeedSnapshot(
    phase = FeedPhase.Ready,
    jobs = sampleFeedJobs,
    newCount = 12,
    totalCount = 24,
    updatedAt = sampleNow.minusSeconds(2 * 60 * 60),
)

internal val sampleFeed: FeedUiState = sampleSnapshot.toUiState(sampleNow)

@Preview
@Composable
private fun FeedContentPreview() {
    JobFlowTheme {
        FeedContent(sampleFeed, PaddingValues(), {}, {}, {})
    }
}

@Preview
@Composable
private fun FeedMatchingPreview() {
    JobFlowTheme {
        FeedContent(FeedUiState.Matching, PaddingValues(), {}, {}, {})
    }
}

@Preview
@Composable
private fun FeedEmptyPreview() {
    JobFlowTheme {
        FeedContent(FeedUiState.Empty, PaddingValues(), {}, {}, {})
    }
}

private const val TICK_MILLIS = 60_000L
