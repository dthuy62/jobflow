package me.dthuy.jobflow.ui.feed

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.dthuy.jobflow.R
import me.dthuy.jobflow.ui.components.JobFlowButton
import me.dthuy.jobflow.ui.components.JobFlowButtonSize
import me.dthuy.jobflow.ui.components.JobFlowCompactCard
import me.dthuy.jobflow.ui.components.JobFlowListItem
import me.dthuy.jobflow.ui.components.JobFlowListPosition
import me.dthuy.jobflow.ui.components.JobFlowLogoTile
import me.dthuy.jobflow.ui.components.JobFlowOrb
import me.dthuy.jobflow.ui.components.JobFlowScoreBadge
import me.dthuy.jobflow.ui.components.JobFlowTonalButton
import me.dthuy.jobflow.ui.components.LOGO_TILE
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.Spacing

/** The first feed item on a black card: company and place, the score when there is one, the title, the first reason. */
@Composable
internal fun HeroCard(job: FeedJob, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.largeIncreased,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
    ) {
        Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.ms),
            ) {
                Text(
                    text = companyAndPlace(job),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalContentColor.current.copy(alpha = HERO_META_ALPHA),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (job.score is JobScore.Scored) {
                    JobFlowScoreBadge(
                        text = stringResource(R.string.feed_score, job.score.outOfFive()),
                        description = stringResource(R.string.feed_score_description, job.score.outOfFive()),
                        highlighted = true,
                    )
                }
            }
            Text(
                text = job.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            job.reason?.let { reason ->
                Text(
                    text = reason,
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalContentColor.current.copy(alpha = HERO_REASON_ALPHA),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** One row of the job group, 64 tall: logo tile, title over company and place, and one trailing state. */
@Composable
internal fun JobRow(
    job: FeedJob,
    position: JobFlowListPosition,
    onClick: () -> Unit,
    onEvaluate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    JobFlowListItem(position = position, modifier = modifier, dividerInset = DIVIDER_INSET, onClick = onClick) {
        JobFlowLogoTile(job.company)
        Column(Modifier.weight(1f)) {
            Text(
                text = job.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val failure = (job.score as? JobScore.Failed)?.message
            Text(
                text = failure ?: companyAndPlace(job),
                style = MaterialTheme.typography.bodySmall,
                color = if (failure !=
                    null
                ) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when (val score = job.score) {
            is JobScore.Scored -> JobFlowScoreBadge(
                text = score.outOfFive(),
                description = stringResource(R.string.feed_score_description, score.outOfFive()),
            )
            JobScore.Evaluating -> Evaluating()
            JobScore.NotScored -> EvaluateButton(job.title, onEvaluate, retry = false)
            is JobScore.Failed -> EvaluateButton(job.title, onEvaluate, retry = true)
            JobScore.Unavailable -> Unit
        }
    }
}

/** "Score" (or "Try again" after a failure): the extra small AI-toned button that starts an evaluation. */
@Composable
private fun EvaluateButton(title: String, onClick: () -> Unit, retry: Boolean) {
    val description = stringResource(R.string.feed_evaluate_description, title)
    JobFlowTonalButton(
        text = stringResource(if (retry) R.string.feed_retry else R.string.feed_evaluate),
        onClick = onClick,
        modifier = Modifier.semantics { contentDescription = description },
        size = JobFlowButtonSize.ExtraSmall,
        icon = ImageVector.vectorResource(R.drawable.ic_sparkle),
        tone = JobFlowTheme.tokens.ai,
    )
}

/** The orb turning while the AI works. The angle is read in the draw phase, so it never recomposes the row. */
@Composable
private fun Evaluating() {
    val description = stringResource(R.string.feed_evaluating)
    val spin = rememberInfiniteTransition(label = "evaluating").animateFloat(
        0f,
        FULL_TURN,
        infiniteRepeatable(tween(SPIN_MILLIS, easing = LinearEasing), RepeatMode.Restart),
        label = "spin",
    )
    JobFlowOrb(
        Modifier
            .size(ORB)
            .semantics { contentDescription = description }
            .graphicsLayer { rotationZ = spin.value },
    )
}

/** A placeholder row while jobs load: the row's shape and rhythm, no text. Decorative; the list carries the label. */
@Composable
internal fun SkeletonRow(position: JobFlowListPosition, modifier: Modifier = Modifier) {
    val fill = JobFlowTheme.tokens.field
    JobFlowListItem(position = position, modifier = modifier, dividerInset = DIVIDER_INSET) {
        Box(Modifier.size(LOGO_TILE).background(fill, MaterialTheme.shapes.small))
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Box(Modifier.width(SKELETON_TITLE).height(Spacing.ms).background(fill, CircleShape))
            Box(Modifier.width(SKELETON_META).height(Spacing.sm).background(fill, CircleShape))
        }
    }
}

/** A centred orb, title, body and an optional action: the matching, empty and error states. */
@Composable
internal fun FeedMessage(
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    Column(
        modifier = modifier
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
        if (action != null) JobFlowButton(text = action, onClick = onAction)
    }
}

/** Cached jobs stay on screen; this row says why they may be old and offers the error's way out, if any. */
@Composable
internal fun RetryRow(message: String, action: String?, onAction: () -> Unit, modifier: Modifier = Modifier) {
    JobFlowCompactCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.ms)) {
            Text(text = message, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            if (action != null) JobFlowTonalButton(text = action, onClick = onAction)
        }
    }
}

/** Old jobs on screen while the new choices are matched: a quiet line over Material 3 Expressive's wavy progress. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun UpdatingCard(modifier: Modifier = Modifier) {
    JobFlowCompactCard(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.ms)) {
            Text(text = stringResource(R.string.feed_updating), style = MaterialTheme.typography.bodyMedium)
            LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Asks once for notification permission, saying what it is for, before Android's own dialog. */
@Composable
internal fun AlertsCard(onEnable: () -> Unit, onLater: () -> Unit, modifier: Modifier = Modifier) {
    JobFlowCompactCard(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            Text(text = stringResource(R.string.feed_alerts_title), style = MaterialTheme.typography.titleSmall)
            Text(
                text = stringResource(R.string.feed_alerts_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                JobFlowButton(text = stringResource(R.string.feed_alerts_enable), onClick = onEnable)
                JobFlowTonalButton(text = stringResource(R.string.feed_alerts_later), onClick = onLater)
            }
        }
    }
}

@Composable
private fun companyAndPlace(job: FeedJob): String {
    val place = when (val place = job.place) {
        is JobPlace.Named -> place.name
        JobPlace.Remote -> stringResource(R.string.feed_remote)
        JobPlace.Hybrid -> stringResource(R.string.feed_hybrid)
        JobPlace.OnSite -> stringResource(R.string.feed_onsite)
        null -> return job.company
    }
    return stringResource(R.string.feed_company_place, job.company, place)
}

// The hairline starts under the title, past the row's 16 padding, the 40 logo and the 12 gap.
private val DIVIDER_INSET = 68.dp
private val ORB = 24.dp
private val MESSAGE_ORB = 72.dp
private val SKELETON_TITLE = 160.dp
private val SKELETON_META = 96.dp
private const val HERO_META_ALPHA = 0.72f
private const val HERO_REASON_ALPHA = 0.86f
private const val FULL_TURN = 360f
private const val SPIN_MILLIS = 1600
