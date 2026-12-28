package me.dthuy.jobflow.ui.inputs

import android.text.format.DateUtils
import androidx.annotation.StringRes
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.Instant
import me.dthuy.jobflow.R
import me.dthuy.jobflow.core.common.ApiErrorCode
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.ErrorAction
import me.dthuy.jobflow.ui.components.JobFlowButton
import me.dthuy.jobflow.ui.components.JobFlowOrb
import me.dthuy.jobflow.ui.components.JobFlowStatusTag
import me.dthuy.jobflow.ui.components.JobFlowTonalButton
import me.dthuy.jobflow.ui.components.text
import me.dthuy.jobflow.ui.components.toUiError
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.Spacing
import me.dthuy.jobflow.ui.theme.bloomBackground

/** The CV in a gradient frame, like a Tracker job card: a header naming its state, around a white panel. */
@Composable
internal fun CvCard(
    state: CvUiState,
    onChoosePdf: () -> Unit,
    onReview: () -> Unit,
    onRetryPick: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val fill = JobFlowTheme.tokens.jobCards[CV_FILL]
    Surface(modifier = modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.bloomBackground(SolidColor(fill.base), fill.blooms).padding(Spacing.sm)) {
            CardHeader(state.content)
            Surface(shape = MaterialTheme.shapes.largeIncreased, color = MaterialTheme.colorScheme.surface) {
                Column(
                    // Polite: a screen reader says "Reading your CV" and the result without the user looking for them.
                    Modifier.fillMaxWidth().padding(Spacing.md).semantics { liveRegion = LiveRegionMode.Polite },
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    CardBody(state, onChoosePdf, onReview, onRetryPick, onRetry)
                }
            }
        }
    }
}

@Composable
private fun CardHeader(content: CvContent) {
    Row(
        Modifier.fillMaxWidth().padding(start = Spacing.ms, top = Spacing.xs, end = Spacing.ms, bottom = Spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.cv_title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        when (content) {
            CvContent.Empty -> Text(stringResource(R.string.cv_limits), style = MaterialTheme.typography.bodySmall)
            is CvContent.Draft -> JobFlowStatusTag(stringResource(R.string.cv_not_saved), JobFlowTheme.tokens.warning)
            is CvContent.Saved -> JobFlowStatusTag(stringResource(R.string.cv_saved), JobFlowTheme.tokens.interview)
            CvContent.Loading, CvContent.Reading, is CvContent.Unavailable -> Unit
        }
    }
}

@Composable
private fun CardBody(
    state: CvUiState,
    onChoosePdf: () -> Unit,
    onReview: () -> Unit,
    onRetryPick: () -> Unit,
    onRetry: () -> Unit,
) {
    val failed = state.importError != null
    when (val content = state.content) {
        CvContent.Loading -> SkeletonLines()
        is CvContent.Unavailable -> {
            Text(content.error.toUiError().text(), style = MaterialTheme.typography.bodyMedium)
            JobFlowTonalButton(stringResource(R.string.cv_retry), onRetry, Modifier.fillMaxWidth())
            // A stored CV that never opens again must not lock the user out: a new file, once saved, replaces it.
            state.importError?.let { ImportReason(it) }
            val choose = stringResource(R.string.cv_choose)
            JobFlowTonalButton(choose, onChoosePdf, Modifier.fillMaxWidth(), icon = Icons.Default.Add)
        }
        CvContent.Empty -> {
            Summary(R.string.cv_empty_title, stringResource(R.string.cv_empty_body), state.importError, onRetryPick)
            val label = if (failed) R.string.cv_choose_another else R.string.cv_choose
            JobFlowButton(stringResource(label), onChoosePdf, Modifier.fillMaxWidth(), icon = Icons.Default.Add)
        }
        CvContent.Reading -> Reading()
        is CvContent.Draft -> {
            val body = stringResource(R.string.cv_draft_body, words(content.words))
            Summary(R.string.cv_draft_title, body, state.importError, onRetryPick)
            // No "Replace" here: another file would overwrite text only this device has. Discard is in the review.
            JobFlowButton(stringResource(R.string.cv_review), onReview, Modifier.fillMaxWidth())
        }
        is CvContent.Saved -> {
            val body = stringResource(R.string.cv_saved_body, date(content.updatedAt), words(content.words))
            Summary(R.string.cv_saved_title, body, state.importError, onRetryPick)
            SavedActions(onReview, onChoosePdf)
        }
    }
}

/**
 * Opening the saved text, then picking another PDF in its place. Side by side; at a large font, where the labels no
 * longer fit, one under the other.
 */
@Composable
private fun SavedActions(onReview: () -> Unit, onChoosePdf: () -> Unit) {
    val view = stringResource(R.string.cv_view)
    val replace = stringResource(R.string.cv_replace)
    if (LocalDensity.current.fontScale > SIDE_BY_SIDE_FONT_SCALE) {
        JobFlowTonalButton(view, onReview, Modifier.fillMaxWidth())
        JobFlowTonalButton(replace, onChoosePdf, Modifier.fillMaxWidth())
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            JobFlowTonalButton(view, onReview, Modifier.weight(1f))
            JobFlowTonalButton(replace, onChoosePdf, Modifier.weight(1f))
        }
    }
}

/**
 * A title and a line under it. When the last picked file could not be used, the line says why instead, with a way
 * to send the same file again when the failure was not the file's.
 */
@Composable
private fun Summary(@StringRes title: Int, body: String, importError: DataSourceError?, onRetryPick: () -> Unit) {
    Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
    if (importError == null) {
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        ImportReason(importError)
        if (importError.toUiError().action == ErrorAction.Retry) {
            JobFlowTonalButton(stringResource(R.string.cv_retry), onRetryPick)
        }
    }
}

/** Why the last picked file could not be used. */
@Composable
private fun ImportReason(error: DataSourceError) {
    val reason = error.cvFileMessage()?.let { stringResource(it) } ?: error.toUiError().text()
    Text(reason, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
}

/**
 * What to do about the file, when the file itself is the problem; null when it is not, so the shared message shows.
 * Local storage failing during an import is the picked file not opening, which the shared message ("saved data")
 * would describe wrongly.
 */
@StringRes
internal fun DataSourceError.cvFileMessage(): Int? = when (this) {
    DataSourceError.StorageUnavailable -> R.string.cv_error_unreadable_file
    is DataSourceError.ApiRejected -> when (code) {
        ApiErrorCode.PAYLOAD_TOO_LARGE, ApiErrorCode.UNSUPPORTED_MEDIA_TYPE -> R.string.cv_error_not_pdf
        ApiErrorCode.CV_UNREADABLE -> R.string.cv_error_no_text
        else -> null
    }
    else -> null
}

/** The orb turning while the PDF is read. The angle is read in the draw phase, so it never recomposes the card. */
@Composable
private fun Reading() {
    val spin = rememberInfiniteTransition(label = "reading").animateFloat(
        0f,
        FULL_TURN,
        infiniteRepeatable(tween(SPIN_MILLIS, easing = LinearEasing), RepeatMode.Restart),
        label = "spin",
    )
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.ms), verticalAlignment = Alignment.CenterVertically) {
        JobFlowOrb(Modifier.size(ORB).graphicsLayer { rotationZ = spin.value })
        Column {
            Text(stringResource(R.string.cv_reading_title), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.cv_reading_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    SkeletonLines()
}

/** Three grey bars in the rhythm of text. Decorative. */
@Composable
private fun SkeletonLines() {
    Column(Modifier.padding(vertical = Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.ms)) {
        SKELETON_WIDTHS.forEach { width ->
            Box(Modifier.fillMaxWidth(width).height(Spacing.sm).background(JobFlowTheme.tokens.field, CircleShape))
        }
    }
}

@Composable
private fun words(count: Int): String = pluralStringResource(R.plurals.cv_words, count, count)

/** The day, always with its year, in the device's language and time zone. */
@Composable
private fun date(at: Instant): String = DateUtils.formatDateTime(
    LocalContext.current,
    at.toEpochMilli(),
    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH,
)

// The violet fill of the Tracker's job cards.
private const val CV_FILL = 2
private const val FULL_TURN = 360f

// Above this, "Review and save" no longer fits half the card on a small phone.
private const val SIDE_BY_SIDE_FONT_SCALE = 1.3f
private const val SPIN_MILLIS = 1_800
private val ORB = 40.dp
private val SKELETON_WIDTHS = listOf(1f, 0.86f, 0.58f)
