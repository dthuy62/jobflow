package me.dthuy.jobflow.ui.health

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import me.dthuy.jobflow.R
import me.dthuy.jobflow.ui.components.JobFlowButtonSize
import me.dthuy.jobflow.ui.components.JobFlowDetailRow
import me.dthuy.jobflow.ui.components.JobFlowListItem
import me.dthuy.jobflow.ui.components.JobFlowListPosition
import me.dthuy.jobflow.ui.components.JobFlowStatusTag
import me.dthuy.jobflow.ui.components.JobFlowTonalButton
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.JobFlowTone

/**
 * System health as one grouped list: a status row, the server and database once a check has run, and a row with the
 * last check and its button. A debugging aid, so it stays as quiet as the rest of Settings.
 */
@Composable
fun HealthGroup(health: HealthUiState, onCheckAgain: () -> Unit, modifier: Modifier = Modifier) {
    // A finished check, not one in flight: details and "Check again" appear only once there is a result.
    val checked = health.checkedAtLabel != null
    Column(modifier) {
        JobFlowListItem(position = JobFlowListPosition.First) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.health_section_system),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = health.kind.message(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            JobFlowStatusTag(text = health.kind.title(), tone = health.kind.tone())
        }
        if (checked) {
            JobFlowListItem(position = JobFlowListPosition.Middle) {
                JobFlowDetailRow(stringResource(R.string.health_server), health.kind.serverLabel())
            }
            JobFlowListItem(position = JobFlowListPosition.Middle) {
                JobFlowDetailRow(stringResource(R.string.health_database), health.databaseStatus.orUnknown())
            }
        }
        JobFlowListItem(position = JobFlowListPosition.Last) {
            Text(
                text = stringResource(
                    R.string.health_last_checked,
                    health.checkedAtLabel ?: stringResource(R.string.health_not_checked_yet),
                ),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            JobFlowTonalButton(
                text = stringResource(if (checked) R.string.health_check_again else R.string.health_check),
                onClick = onCheckAgain,
                size = JobFlowButtonSize.ExtraSmall,
                loading = health.kind == HealthUiKind.LOADING,
            )
        }
    }
}

@Composable
fun HealthUiKind.title(): String = stringResource(
    when (this) {
        HealthUiKind.NOT_CHECKED -> R.string.health_title_not_checked
        HealthUiKind.LOADING -> R.string.health_title_loading
        HealthUiKind.READY -> R.string.health_title_ready
        HealthUiKind.DEGRADED -> R.string.health_title_degraded
        HealthUiKind.UNREACHABLE -> R.string.health_title_unreachable
        HealthUiKind.SIGN_IN_REQUIRED -> R.string.health_title_sign_in_required
        HealthUiKind.INVALID_RESPONSE -> R.string.health_title_invalid_response
    },
)

@Composable
fun HealthUiKind.message(): String = stringResource(
    when (this) {
        HealthUiKind.NOT_CHECKED -> R.string.health_message_not_checked
        HealthUiKind.LOADING -> R.string.health_message_loading
        HealthUiKind.READY -> R.string.health_message_ready
        HealthUiKind.DEGRADED -> R.string.health_message_degraded
        HealthUiKind.UNREACHABLE -> R.string.error_unreachable
        HealthUiKind.SIGN_IN_REQUIRED -> R.string.error_sign_in_required
        HealthUiKind.INVALID_RESPONSE -> R.string.error_incompatible
    },
)

@Composable
private fun HealthUiKind.serverLabel(): String = stringResource(
    when (this) {
        HealthUiKind.NOT_CHECKED, HealthUiKind.LOADING -> R.string.health_status_unknown
        HealthUiKind.UNREACHABLE -> R.string.health_server_unreachable
        HealthUiKind.SIGN_IN_REQUIRED -> R.string.health_server_sign_in_required
        HealthUiKind.INVALID_RESPONSE -> R.string.health_server_invalid_response
        HealthUiKind.READY, HealthUiKind.DEGRADED -> R.string.health_server_reachable
    },
)

@Composable
private fun String?.orUnknown(): String = this ?: stringResource(R.string.health_status_unknown)

@Composable
private fun HealthUiKind.tone(): JobFlowTone = when (this) {
    HealthUiKind.NOT_CHECKED, HealthUiKind.LOADING -> JobFlowTheme.tokens.role
    HealthUiKind.READY -> JobFlowTheme.tokens.interview
    HealthUiKind.DEGRADED -> JobFlowTheme.tokens.warning
    HealthUiKind.UNREACHABLE,
    HealthUiKind.SIGN_IN_REQUIRED,
    HealthUiKind.INVALID_RESPONSE,
    -> JobFlowTheme.tokens.rejected
}

@Preview
@Composable
private fun HealthGroupPreview() {
    val health = HealthUiState(
        kind = HealthUiKind.DEGRADED,
        checkedAtLabel = "09:05",
        databaseStatus = "failed",
    )
    JobFlowTheme { HealthGroup(health, onCheckAgain = {}) }
}
