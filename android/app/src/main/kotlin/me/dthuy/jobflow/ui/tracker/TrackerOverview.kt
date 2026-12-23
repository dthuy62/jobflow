package me.dthuy.jobflow.ui.tracker

import android.animation.ValueAnimator
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import java.time.Instant
import me.dthuy.jobflow.R
import me.dthuy.jobflow.domain.model.TrackerStatus
import me.dthuy.jobflow.ui.components.JobFlowLogoTile
import me.dthuy.jobflow.ui.components.companyAndPlace
import me.dthuy.jobflow.ui.components.label
import me.dthuy.jobflow.ui.components.text
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.Spacing
import me.dthuy.jobflow.ui.theme.bloomBackground

/** The tab at rest: [cards] for the jobs still open to the user, [closed] for the rest. The counts cover every job. */
@Immutable
data class TrackerOverview(
    val cards: List<TrackedJobUi>,
    val closed: List<TrackedJobUi>,
    val interviews: Int,
    val applied: Int,
)

/** Interviews first, then applied, each in the list's order; past [MAX_CARDS] the full list has them. */
fun List<TrackedJobUi>.toOverview(): TrackerOverview {
    val interviews = filter { it.status == TrackerStatus.INTERVIEW }
    val applied = filter { it.status == TrackerStatus.APPLIED }
    return TrackerOverview(
        cards = (interviews + applied).take(MAX_CARDS),
        closed = filter { it.status == TrackerStatus.REJECTED || it.status == TrackerStatus.SKIPPED },
        interviews = interviews.size,
        applied = applied.size,
    )
}

/** "2 interviews, 3 waiting for a reply"; null when no job is open. */
@Composable
internal fun TrackerOverview.summary(): String? = listOfNotNull(
    interviews.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.tracker_interviews, it, it) },
    applied.takeIf { it > 0 }?.let { stringResource(R.string.tracker_waiting, it) },
).joinToString().ifEmpty { null }

/** The open jobs as cards to swipe through. The row undoes the page's [sides], so it runs to the window's edges. */
@Composable
internal fun JobCards(
    jobs: List<TrackedJobUi>,
    now: Instant,
    sides: PaddingValues,
    onOpenJob: (jobId: String) -> Unit,
) {
    val direction = LocalLayoutDirection.current
    val start = sides.calculateStartPadding(direction)
    val end = sides.calculateEndPadding(direction)
    val state = rememberLazyListState()
    // A job that moves to the front is the news: go back to it. Saved like the scroll position, so a job marked from
    // its detail counts too, though the row was gone at the time.
    val first = jobs.first().id
    var shownFirst by rememberSaveable { mutableStateOf(first) }
    LaunchedEffect(first) {
        // Not when the first job only left: nothing new is at the front, and the user would lose their place.
        if (first != shownFirst && jobs.any { it.id == shownFirst }) state.scrollToItem(0)
        shownFirst = first
    }
    // The system's "remove animations" setting: the cards then only scroll.
    val animated = remember { ValueAnimator.areAnimatorsEnabled() }
    LazyRow(
        modifier = Modifier.bleed(start, end),
        state = state,
        contentPadding = PaddingValues(start = start, top = Spacing.ms, end = end),
        horizontalArrangement = Arrangement.spacedBy(CARD_GAP),
        flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Start),
    ) {
        // No key: with one the row follows the card that was first, and a job that moves ahead of it lands off-screen.
        itemsIndexed(jobs) { index, job ->
            JobCard(
                job = job,
                now = now,
                palette = index,
                onClick = { onOpenJob(job.id) },
                modifier = if (animated) Modifier.tiltAway(state, index) else Modifier,
            )
        }
    }
}

/** A gradient frame naming the status and when it was set, around a white panel with the job. */
@Composable
private fun JobCard(job: TrackedJobUi, now: Instant, palette: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val fills = JobFlowTheme.tokens.jobCards
    val fill = fills[palette % fills.size]
    val fontScale = LocalDensity.current.fontScale
    val large = fontScale >= STACKED_FONT_SCALE
    Surface(
        onClick = onClick,
        modifier = modifier.width(CARD_WIDTH * fontScale.coerceIn(1f, MAX_CARD_GROWTH)),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        Column(Modifier.bloomBackground(SolidColor(fill.base), fill.blooms).padding(Spacing.sm)) {
            CardHeader(job, now, large)
            Surface(shape = MaterialTheme.shapes.largeIncreased, color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.fillMaxWidth().padding(Spacing.ms)) {
                    // Cards share one height, so a large font reserves the second line on every one.
                    val titleLines = if (large) 2 else 1
                    Text(
                        text = job.title,
                        style = MaterialTheme.typography.titleLarge,
                        minLines = titleLines,
                        maxLines = titleLines,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = companyAndPlace(job.company, job.place),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    CardSalary(job)
                }
            }
        }
    }
}

@Composable
private fun CardHeader(job: TrackedJobUi, now: Instant, stacked: Boolean) {
    val status = @Composable {
        Text(job.status.label()?.let { stringResource(it) }.orEmpty(), style = MaterialTheme.typography.titleMedium)
    }
    val time = @Composable { Text(ago(job.updatedAt, now), style = MaterialTheme.typography.bodySmall, maxLines = 1) }
    val padding = Modifier.padding(start = Spacing.ms, top = Spacing.xs, end = Spacing.ms, bottom = Spacing.sm)
    if (stacked) {
        Column(padding) {
            status()
            time()
        }
    } else {
        Row(padding.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            status()
            time()
        }
    }
}

@Composable
private fun CardSalary(job: TrackedJobUi) {
    val salary = job.salary?.text(compact = true)
    Text(
        text = salary ?: stringResource(R.string.tracker_no_salary),
        modifier = Modifier.padding(top = Spacing.ms),
        style = if (salary == null) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleSmall,
        color = if (salary == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** A rejected or skipped job: quieter than a card, no container. */
@Composable
internal fun ClosedRow(job: TrackedJobUi, onClick: () -> Unit) {
    val status = job.status.label()?.let { stringResource(it) }.orEmpty()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = CLOSED_ROW_HEIGHT)
            .padding(vertical = Spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(Spacing.ms),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        JobFlowLogoTile(job.company)
        Column(Modifier.weight(1f)) {
            Text(
                text = job.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(R.string.feed_company_place, status, job.company),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Draws wider than the space given by [start] and [end], so a sideways list is not cut at the page's padding. */
private fun Modifier.bleed(start: Dp, end: Dp): Modifier = layout { measurable, constraints ->
    val before = start.roundToPx()
    val placeable = measurable.measure(constraints.offset(horizontal = before + end.roundToPx()))
    layout(constraints.maxWidth, placeable.height) { placeable.placeRelative(-before, 0) }
}

/** Leans and shrinks the card as it leaves at the start. Read in the draw phase, so scrolling never recomposes. */
private fun Modifier.tiltAway(state: LazyListState, index: Int): Modifier = graphicsLayer {
    val offset = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.offset ?: 0
    val gone = (-offset / size.width).coerceIn(0f, 1f)
    rotationZ = -TILT_DEGREES * gone
    scaleX = 1f - TILT_SHRINK * gone
    scaleY = scaleX
}

private const val MAX_CARDS = 8
private val CARD_WIDTH = 256.dp
private const val MAX_CARD_GROWTH = 1.25f
private val CARD_GAP = 10.dp
private val CLOSED_ROW_HEIGHT = 64.dp
private const val TILT_DEGREES = 4f
private const val TILT_SHRINK = 0.08f
