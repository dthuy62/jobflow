package me.dthuy.jobflow.ui.health

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import me.dthuy.jobflow.R
import me.dthuy.jobflow.ui.components.JobFlowButtonSize
import me.dthuy.jobflow.ui.components.JobFlowDetailRow
import me.dthuy.jobflow.ui.components.JobFlowPanel
import me.dthuy.jobflow.ui.components.JobFlowPrimaryButton
import me.dthuy.jobflow.ui.components.JobFlowSecondaryButton
import me.dthuy.jobflow.ui.components.JobFlowSectionTitle
import me.dthuy.jobflow.ui.components.JobFlowStatusTag
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.JobFlowTone
import me.dthuy.jobflow.ui.theme.Spacing

@Composable
fun HealthSummaryCard(health: HealthUiState) {
    JobFlowPanel(containerColor = health.kind.tone().container) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            JobFlowSectionTitle(stringResource(R.string.health_section_system))
            JobFlowStatusTag(
                text = health.kind.title(),
                tone = JobFlowTone(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface),
            )
        }
        Text(text = health.kind.message(), style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
fun ReadinessCard(health: HealthUiState) {
    JobFlowPanel {
        JobFlowSectionTitle(stringResource(R.string.health_section_readiness))
        JobFlowDetailRow(stringResource(R.string.health_server), health.kind.serverLabel())
        JobFlowDetailRow(stringResource(R.string.health_database), health.databaseStatus.orUnknown())
    }
}

@Composable
fun HealthDetailsCard(health: HealthUiState, onCheckAgain: () -> Unit) {
    JobFlowPanel {
        JobFlowSectionTitle(stringResource(R.string.health_section_details))
        JobFlowDetailRow(stringResource(R.string.health_server), health.kind.serverLabel())
        JobFlowDetailRow(stringResource(R.string.health_database), health.databaseStatus.orUnknown())
        Text(
            text = stringResource(
                R.string.health_last_checked,
                health.checkedAtLabel ?: stringResource(R.string.health_not_checked_yet),
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        JobFlowPrimaryButton(
            text = stringResource(R.string.health_check_again),
            onClick = onCheckAgain,
            size = JobFlowButtonSize.Medium,
            loading = health.kind == HealthUiKind.LOADING,
        )
    }
}

@Composable
fun UnhealthyDialog(health: HealthUiState, onDismiss: () -> Unit, onOpenDetails: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.health_dialog_title)) },
        text = { Text(health.kind.message()) },
        confirmButton = {
            JobFlowPrimaryButton(
                text = stringResource(R.string.health_dialog_details),
                onClick = onOpenDetails,
                size = JobFlowButtonSize.Medium,
            )
        },
        dismissButton = {
            JobFlowSecondaryButton(
                text = stringResource(R.string.health_dialog_dismiss),
                onClick = onDismiss,
                size = JobFlowButtonSize.Medium,
            )
        },
    )
}

@Composable
fun HealthUiKind.title(): String = stringResource(
    when (this) {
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
        HealthUiKind.UNREACHABLE -> R.string.health_server_unreachable
        HealthUiKind.SIGN_IN_REQUIRED -> R.string.health_server_sign_in_required
        HealthUiKind.INVALID_RESPONSE -> R.string.health_server_invalid_response
        HealthUiKind.LOADING, HealthUiKind.READY, HealthUiKind.DEGRADED -> R.string.health_server_reachable
    },
)

@Composable
private fun String?.orUnknown(): String = this ?: stringResource(R.string.health_status_unknown)

@Composable
private fun HealthUiKind.tone(): JobFlowTone = when (this) {
    HealthUiKind.LOADING -> JobFlowTheme.tokens.role
    HealthUiKind.READY -> JobFlowTheme.tokens.interview
    HealthUiKind.DEGRADED -> JobFlowTheme.tokens.warning
    HealthUiKind.UNREACHABLE,
    HealthUiKind.SIGN_IN_REQUIRED,
    HealthUiKind.INVALID_RESPONSE,
    -> JobFlowTheme.tokens.rejected
}

@Preview
@Composable
private fun HealthCardsPreview() {
    val health = HealthUiState(
        kind = HealthUiKind.DEGRADED,
        checkedAtLabel = "09:05",
        databaseStatus = "failed",
    )
    JobFlowTheme {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            HealthSummaryCard(health)
            HealthDetailsCard(health, onCheckAgain = {})
        }
    }
}
