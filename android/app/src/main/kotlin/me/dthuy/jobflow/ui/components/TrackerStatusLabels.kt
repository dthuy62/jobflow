package me.dthuy.jobflow.ui.components

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import me.dthuy.jobflow.R
import me.dthuy.jobflow.domain.model.TrackerStatus
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.JobFlowTone

/** The statuses a user can pick, in the order every screen lists them. */
val TrackerStatusChoices = listOf(
    TrackerStatus.APPLIED,
    TrackerStatus.INTERVIEW,
    TrackerStatus.REJECTED,
    TrackerStatus.SKIPPED,
)

/** Null for [TrackerStatus.UNKNOWN], a status from a newer server that this app has no word for. */
@StringRes
fun TrackerStatus.label(): Int? = when (this) {
    TrackerStatus.APPLIED -> R.string.tracker_status_applied
    TrackerStatus.INTERVIEW -> R.string.tracker_status_interview
    TrackerStatus.REJECTED -> R.string.tracker_status_rejected
    TrackerStatus.SKIPPED -> R.string.tracker_status_skipped
    TrackerStatus.UNKNOWN -> null
}

@Composable
fun TrackerStatus.tone(): JobFlowTone {
    val tokens = JobFlowTheme.tokens
    return when (this) {
        TrackerStatus.APPLIED -> tokens.applied
        TrackerStatus.INTERVIEW -> tokens.interview
        TrackerStatus.REJECTED -> tokens.rejected
        TrackerStatus.SKIPPED, TrackerStatus.UNKNOWN -> tokens.skipped
    }
}

/** A mark's status as a coloured tag; nothing for a status this app does not know. */
@Composable
fun TrackerStatusTag(status: TrackerStatus, modifier: Modifier = Modifier) {
    val label = status.label() ?: return
    JobFlowStatusTag(text = stringResource(label), tone = status.tone(), modifier = modifier)
}
