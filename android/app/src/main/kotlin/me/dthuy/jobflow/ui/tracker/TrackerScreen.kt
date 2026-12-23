package me.dthuy.jobflow.ui.tracker

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Duration
import java.time.Instant
import kotlinx.collections.immutable.persistentListOf
import me.dthuy.jobflow.R
import me.dthuy.jobflow.domain.model.Salary
import me.dthuy.jobflow.domain.model.SalaryPeriod
import me.dthuy.jobflow.domain.model.TrackerSort
import me.dthuy.jobflow.domain.model.TrackerStatus
import me.dthuy.jobflow.ui.components.JobFlowChip
import me.dthuy.jobflow.ui.components.JobFlowFloatingSheet
import me.dthuy.jobflow.ui.components.JobFlowLazyScaffold
import me.dthuy.jobflow.ui.components.JobFlowListItem
import me.dthuy.jobflow.ui.components.JobFlowListPosition
import me.dthuy.jobflow.ui.components.JobFlowLogoTile
import me.dthuy.jobflow.ui.components.JobFlowOrb
import me.dthuy.jobflow.ui.components.JobFlowSheetOption
import me.dthuy.jobflow.ui.components.JobPlace
import me.dthuy.jobflow.ui.components.TrackerStatusChoices
import me.dthuy.jobflow.ui.components.TrackerStatusTag
import me.dthuy.jobflow.ui.components.companyAndPlace
import me.dthuy.jobflow.ui.components.errorText
import me.dthuy.jobflow.ui.components.label
import me.dthuy.jobflow.ui.components.pageSides
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.JobFlowTone
import me.dthuy.jobflow.ui.theme.Spacing

/** The Tracker tab: state from [TrackerViewModel], opening a job through [onOpenJob]. */
@Composable
fun TrackerScreen(
    contentPadding: PaddingValues,
    onOpenJob: (jobId: String) -> Unit,
    viewModel: TrackerViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    TrackerContent(state, contentPadding, viewModel::onIntent, onOpenJob)
}

@Composable
fun TrackerContent(
    state: TrackerUiState,
    contentPadding: PaddingValues,
    onIntent: (TrackerIntent) -> Unit,
    onOpenJob: (jobId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state.showAll) {
        BackHandler { onIntent(TrackerIntent.CloseAll) }
        TrackerList(state, contentPadding, onIntent, onOpenJob, modifier)
    } else {
        TrackerHome(state, contentPadding, onIntent, onOpenJob, modifier)
    }
}

/** The overview: cards for the open jobs, then the closed ones. "See all" leads to the filters and the sort. */
@Composable
private fun TrackerHome(
    state: TrackerUiState,
    contentPadding: PaddingValues,
    onIntent: (TrackerIntent) -> Unit,
    onOpenJob: (jobId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val overview = remember(state.jobs) { state.jobs.toOverview() }
    val seeAll = stringResource(R.string.tracker_see_all)
    // The pinned summary ends before the button. At a large font it sits below the button instead, and keeps its width.
    val largeFont = LocalDensity.current.fontScale >= STACKED_FONT_SCALE
    val seeAllStyle = MaterialTheme.typography.labelLarge
    val seeAllWidth = with(LocalDensity.current) {
        rememberTextMeasurer().measure(seeAll, seeAllStyle).size.width.toDp()
    }
    BoxWithConstraints(modifier) {
        val sides = pageSides(maxWidth, contentPadding, LocalLayoutDirection.current)
        JobFlowLazyScaffold(
            title = stringResource(R.string.tracker_title),
            contentPadding = contentPadding,
            subtitle = overview.summary(),
            itemSpacing = 0.dp,
            barInset = if (largeFont) 0.dp else seeAllWidth + Spacing.sm,
        ) {
            if (overview.cards.isNotEmpty()) {
                item(key = TrackerItem.Cards, contentType = TrackerItem.Cards) {
                    JobCards(overview.cards, state.now, sides, onOpenJob)
                }
            }
            if (overview.closed.isNotEmpty()) {
                item(key = TrackerItem.Closed, contentType = TrackerItem.Closed) {
                    Text(
                        text = stringResource(R.string.tracker_closed),
                        modifier = Modifier.padding(top = Spacing.ml, bottom = Spacing.xs).semantics { heading() },
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                items(overview.closed, key = { "job:${it.id}" }, contentType = { TrackerItem.Job }) { job ->
                    ClosedRow(job, onClick = { onOpenJob(job.id) })
                }
            }
            if (state.jobs.isEmpty()) noJobs(state)
        }
        if (state.jobs.isNotEmpty()) {
            TextButton(
                onClick = { onIntent(TrackerIntent.ShowAll) },
                modifier = barButton(Alignment.TopEnd, contentPadding),
            ) {
                Text(seeAll, color = MaterialTheme.colorScheme.onSurface, style = seeAllStyle)
            }
        }
    }
}

/** Every marked job in one list, with the status chips and the sort. */
@Composable
private fun TrackerList(
    state: TrackerUiState,
    contentPadding: PaddingValues,
    onIntent: (TrackerIntent) -> Unit,
    onOpenJob: (jobId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        JobFlowLazyScaffold(
            title = stringResource(R.string.tracker_all_title),
            contentPadding = contentPadding,
            itemSpacing = 0.dp,
        ) {
            item(key = TrackerItem.Chips, contentType = TrackerItem.Chips) {
                FilterChips(state.filter, onSelect = { onIntent(TrackerIntent.SelectFilter(it)) })
            }
            itemsIndexed(
                state.jobs,
                key = { _, job -> "job:${job.id}" },
                contentType = { _, _ -> TrackerItem.Job },
            ) { index, job ->
                TrackedRow(
                    job = job,
                    now = state.now,
                    position = JobFlowListPosition.of(index, state.jobs.size),
                    onClick = { onOpenJob(job.id) },
                )
            }
            if (state.jobs.isEmpty()) noJobs(state)
        }
        IconButton(
            onClick = { onIntent(TrackerIntent.CloseAll) },
            modifier = barButton(Alignment.TopStart, contentPadding),
        ) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.job_detail_back))
        }
        IconButton(
            onClick = { onIntent(TrackerIntent.OpenSort) },
            modifier = barButton(Alignment.TopEnd, contentPadding),
        ) {
            Icon(painterResource(R.drawable.ic_sort), contentDescription = stringResource(R.string.tracker_sort))
        }
    }
    if (state.sortSheetOpen) SortSheet(state.sort, onIntent)
}

/** Why there is nothing to list; nothing at all until Room first answers. */
private fun LazyListScope.noJobs(state: TrackerUiState) {
    if (state.loading) return
    item(key = TrackerItem.Message, contentType = TrackerItem.Message) {
        val error = state.error
        when {
            error != null ->
                TrackerMessage(stringResource(R.string.tracker_error_title), errorText(error.message, error.code))
            state.filter == null ->
                TrackerMessage(
                    stringResource(R.string.tracker_empty_title),
                    stringResource(R.string.tracker_empty_body),
                )
            else -> TrackerMessage(
                stringResource(R.string.tracker_empty_filter_title),
                stringResource(R.string.tracker_empty_filter_body),
            )
        }
    }
}

/** Places a button in a corner of the pinned bar, over the page. */
@Composable
private fun BoxScope.barButton(corner: Alignment, contentPadding: PaddingValues): Modifier {
    val direction = LocalLayoutDirection.current
    return Modifier
        .align(corner)
        .statusBarsPadding()
        .padding(
            start = contentPadding.calculateStartPadding(direction) + Spacing.xs,
            end = contentPadding.calculateEndPadding(direction) + Spacing.xs,
        )
}

/** The two sorts, the current one checked; a tap applies and closes. */
@Composable
private fun SortSheet(current: TrackerSort, onIntent: (TrackerIntent) -> Unit) {
    JobFlowFloatingSheet(
        onDismiss = { onIntent(TrackerIntent.DismissSort) },
        title = stringResource(R.string.tracker_sort),
    ) {
        TrackerSort.entries.forEach { sort ->
            JobFlowSheetOption(
                text = stringResource(sort.label()),
                selected = sort == current,
                onClick = { onIntent(TrackerIntent.SelectSort(sort)) },
            )
        }
    }
}

private enum class TrackerItem { Cards, Closed, Chips, Job, Message }

/** "All" and the four statuses; one is selected, shown by fill and told to screen readers. */
@Composable
private fun FilterChips(selected: TrackerStatus?, onSelect: (TrackerStatus?) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(bottom = Spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        (listOf(null) + TrackerStatusChoices).forEach { status ->
            val isSelected = status == selected
            JobFlowChip(
                text = stringResource(status?.label() ?: R.string.tracker_filter_all),
                tone = if (isSelected) {
                    JobFlowTone(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary)
                } else {
                    JobFlowTone(JobFlowTheme.tokens.panel, MaterialTheme.colorScheme.onSurface)
                },
                modifier = Modifier.semantics { this.selected = isSelected },
                onClick = { onSelect(status) },
            )
        }
    }
}

/** Logo tile, title over company and place over when it was set, then the status tag. */
@Composable
private fun TrackedRow(job: TrackedJobUi, now: Instant, position: JobFlowListPosition, onClick: () -> Unit) {
    // At a large font the tag takes a third of the row and cuts the title to a few letters, so it goes under the text.
    val stacked = LocalDensity.current.fontScale >= STACKED_FONT_SCALE
    JobFlowListItem(position = position, dividerInset = DIVIDER_INSET, onClick = onClick) {
        JobFlowLogoTile(job.company)
        Column(Modifier.weight(1f)) {
            Text(
                text = job.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = companyAndPlace(job.company, job.place),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = ago(job.updatedAt, now),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
            if (stacked) TrackerStatusTag(job.status, Modifier.padding(top = Spacing.xs))
        }
        if (!stacked) TrackerStatusTag(job.status)
    }
}

// Under a minute, or a clock ahead of the device's, reads "just now" rather than "in 0 minutes".
@Composable
internal fun ago(at: Instant, now: Instant): String = if (Duration.between(at, now) < Duration.ofMinutes(1)) {
    stringResource(R.string.feed_just_now)
} else {
    DateUtils.getRelativeTimeSpanString(at.toEpochMilli(), now.toEpochMilli(), DateUtils.MINUTE_IN_MILLIS).toString()
}

/** The empty and error states: an orb, a title and a line saying what to do. */
@Composable
private fun TrackerMessage(title: String, body: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = Spacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.ms),
    ) {
        JobFlowOrb(Modifier.size(MESSAGE_ORB))
        Text(text = title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

private fun TrackerSort.label(): Int = when (this) {
    TrackerSort.NEWEST_FIRST -> R.string.tracker_sort_newest
    TrackerSort.OLDEST_FIRST -> R.string.tracker_sort_oldest
}

// The hairline starts under the title, past the row's 16 padding, the 40 logo and the 12 gap.
private val DIVIDER_INSET = 68.dp
internal const val STACKED_FONT_SCALE = 1.5f
private val MESSAGE_ORB = 72.dp

internal val sampleNow: Instant = Instant.parse("2026-12-21T10:00:00Z")

/** Every status, each kind of salary and none, a remote job, a job without a place, long titles. */
internal val sampleTracker = TrackerUiState(
    loading = false,
    now = sampleNow,
    jobs = persistentListOf(
        TrackedJobUi(
            "lumen",
            "Senior Android Engineer",
            "Lumen Labs",
            JobPlace.Named("Ho Chi Minh City"),
            Salary(2_500.0, 3_500.0, "USD", SalaryPeriod.MONTH),
            TrackerStatus.INTERVIEW,
            sampleNow.minusSeconds(2 * HOUR),
        ),
        TrackedJobUi(
            "northwind",
            "Mobile Engineer, Kotlin",
            "Northwind",
            JobPlace.Named("Hanoi"),
            Salary(40_000_000.0, 55_000_000.0, "VND", SalaryPeriod.MONTH),
            TrackerStatus.APPLIED,
            sampleNow.minusSeconds(26 * HOUR),
        ),
        TrackedJobUi(
            "orchid",
            "Android Developer",
            "Orchid Pay",
            JobPlace.Remote,
            null,
            TrackerStatus.REJECTED,
            sampleNow.minusSeconds(3 * 24 * HOUR),
        ),
        TrackedJobUi(
            "kestrel",
            "Lead Android Engineer, Payments and Platform",
            "Kestrel Studio",
            null,
            null,
            TrackerStatus.SKIPPED,
            sampleNow.minusSeconds(9 * 24 * HOUR),
        ),
        TrackedJobUi(
            "maple",
            "Principal Android Engineer, Payments",
            "Maple Bank",
            JobPlace.Named("Da Nang"),
            null,
            TrackerStatus.APPLIED,
            sampleNow.minusSeconds(10 * 24 * HOUR),
        ),
    ),
)

private const val HOUR = 3600L

@Preview
@Composable
private fun TrackerContentPreview() {
    JobFlowTheme { TrackerContent(sampleTracker, PaddingValues(), {}, {}) }
}

@Preview
@Composable
private fun TrackerEmptyPreview() {
    JobFlowTheme { TrackerContent(TrackerUiState(loading = false), PaddingValues(), {}, {}) }
}
