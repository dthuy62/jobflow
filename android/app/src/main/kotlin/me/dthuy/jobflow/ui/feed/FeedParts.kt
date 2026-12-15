package me.dthuy.jobflow.ui.feed

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.dthuy.jobflow.R
import me.dthuy.jobflow.domain.model.JobRemotePolicy
import me.dthuy.jobflow.ui.components.JobFlowOrb
import me.dthuy.jobflow.ui.components.JobFlowPrimaryButton
import me.dthuy.jobflow.ui.components.JobFlowRowCard
import me.dthuy.jobflow.ui.components.JobFlowSecondaryButton
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.JobFlowTone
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
        Column(Modifier.padding(Spacing.md), verticalArrangement = Arrangement.spacedBy(Spacing.ms)) {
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
                if (job.score is JobScore.Scored) HeroScore(job.score)
            }
            Text(text = job.title, style = MaterialTheme.typography.titleLarge)
            if (job.reason.isNotBlank()) {
                Text(
                    text = job.reason,
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalContentColor.current.copy(alpha = HERO_REASON_ALPHA),
                )
            }
        }
    }
}

@Composable
private fun HeroScore(score: JobScore.Scored) {
    val value = score.outOfFive()
    val description = stringResource(R.string.feed_score_description, value)
    Text(
        text = stringResource(R.string.feed_score, value),
        modifier = Modifier
            .semantics { contentDescription = description }
            .background(JobFlowTheme.tokens.score, CircleShape)
            .padding(horizontal = Spacing.ms, vertical = Spacing.xs),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

/** A compact row, 56 tall: logo tile, title over company and place, and one trailing state. */
@Composable
internal fun JobRow(job: FeedJob, onClick: () -> Unit, onEvaluate: () -> Unit, modifier: Modifier = Modifier) {
    JobFlowRowCard(modifier = modifier, contentPadding = ROW_PADDING, onClick = onClick) {
        Row(
            // At least the design's 56; a large system font grows the row instead of clipping its text.
            modifier = Modifier.heightIn(min = ROW_CONTENT),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.ms),
        ) {
            LogoTile(job.company)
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
                is JobScore.Scored -> RowScore(score)
                JobScore.Evaluating -> Evaluating()
                JobScore.NotScored -> EvaluateButton(job.title, onEvaluate)
                is JobScore.Failed -> EvaluateButton(job.title, onEvaluate, retry = true)
            }
        }
    }
}

/** The company's first letter on a tone picked from its name, so a company keeps its color across rows and runs. */
@Composable
private fun LogoTile(company: String) {
    val tokens = JobFlowTheme.tokens
    val tones = listOf(tokens.place, tokens.level, tokens.salary, tokens.mode, tokens.role)
    val tone: JobFlowTone = tones[Math.floorMod(company.hashCode(), tones.size)]
    Box(
        modifier = Modifier
            .size(LOGO)
            .clip(MaterialTheme.shapes.small)
            .background(tone.container),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = company.take(1).uppercase(),
            style = MaterialTheme.typography.titleMedium,
            color = tone.content,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

@Composable
private fun RowScore(score: JobScore.Scored) {
    val value = score.outOfFive()
    val description = stringResource(R.string.feed_score_description, value)
    Text(
        text = value,
        modifier = Modifier
            .semantics { contentDescription = description }
            .background(JobFlowTheme.tokens.field, CircleShape)
            .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
        style = MaterialTheme.typography.labelMedium,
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

/** "Score" (or "Try again" after a failure): a 32 tall ink pill that starts an evaluation, 48 dp to touch. */
@Composable
private fun EvaluateButton(title: String, onClick: () -> Unit, retry: Boolean = false) {
    val description = stringResource(R.string.feed_evaluate_description, title)
    Row(
        modifier = Modifier
            // No minimumInteractiveComponentSize: it would make this row 64 tall. Compose still expands the touch
            // bounds of a clickable smaller than 48 dp, so the target stays 48.
            .height(EVALUATE_HEIGHT)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(horizontal = Spacing.ms),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Icon(
            painterResource(R.drawable.ic_sparkle),
            contentDescription = null,
            modifier = Modifier.size(EVALUATE_ICON),
            tint = MaterialTheme.colorScheme.onPrimary,
        )
        Text(
            text = stringResource(if (retry) R.string.feed_retry else R.string.feed_evaluate),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onPrimary,
        )
    }
}

/** A placeholder row while jobs load: the row's shape and rhythm, no text. Decorative; the list carries the label. */
@Composable
internal fun SkeletonRow(modifier: Modifier = Modifier) {
    val fill = JobFlowTheme.tokens.field
    JobFlowRowCard(modifier = modifier, contentPadding = ROW_PADDING) {
        Row(
            modifier = Modifier.height(ROW_CONTENT),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.ms),
        ) {
            Box(Modifier.size(LOGO).background(fill, MaterialTheme.shapes.small))
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Box(Modifier.width(SKELETON_TITLE).height(Spacing.ms).background(fill, CircleShape))
                Box(Modifier.width(SKELETON_META).height(Spacing.sm).background(fill, CircleShape))
            }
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
        if (action != null) JobFlowPrimaryButton(text = action, onClick = onAction)
    }
}

/** Cached jobs stay on screen; this row says why they may be old and offers the error's way out, if any. */
@Composable
internal fun RetryRow(message: String, action: String?, onAction: () -> Unit, modifier: Modifier = Modifier) {
    JobFlowRowCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.ms)) {
            Text(text = message, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            if (action != null) JobFlowSecondaryButton(text = action, onClick = onAction)
        }
    }
}

@Composable
private fun companyAndPlace(job: FeedJob): String {
    val place = job.location ?: when (job.remotePolicy) {
        JobRemotePolicy.REMOTE -> stringResource(R.string.feed_remote)
        JobRemotePolicy.HYBRID -> stringResource(R.string.feed_hybrid)
        JobRemotePolicy.ONSITE -> stringResource(R.string.feed_onsite)
        JobRemotePolicy.UNKNOWN -> null
    }
    return if (place == null) job.company else stringResource(R.string.feed_company_place, job.company, place)
}

// The design's row: 56 tall, 8 above and below the 40 logo, 8 before it and 12 at the end.
private val ROW_PADDING = PaddingValues(start = Spacing.sm, top = Spacing.sm, end = Spacing.ms, bottom = Spacing.sm)
private val ROW_CONTENT = 40.dp
private val LOGO = 40.dp
private val ORB = 24.dp
private val MESSAGE_ORB = 72.dp
private val EVALUATE_HEIGHT = 32.dp
private val EVALUATE_ICON = 12.dp
private val SKELETON_TITLE = 160.dp
private val SKELETON_META = 96.dp
private const val HERO_META_ALPHA = 0.72f
private const val HERO_REASON_ALPHA = 0.86f
private const val FULL_TURN = 360f
private const val SPIN_MILLIS = 1600
