package me.dthuy.jobflow.ui.health

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import me.dthuy.jobflow.R
import me.dthuy.jobflow.ui.components.JobFlowButton
import me.dthuy.jobflow.ui.components.JobFlowCard
import me.dthuy.jobflow.ui.components.JobFlowDetailRow
import me.dthuy.jobflow.ui.components.JobFlowSectionHeader
import me.dthuy.jobflow.ui.components.JobFlowStatusTag
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.JobFlowTone
import me.dthuy.jobflow.ui.theme.Spacing

@Composable
fun HealthSummaryCard(health: HealthUiState) {
    JobFlowCard(containerColor = health.kind.tone().container) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            JobFlowSectionHeader(stringResource(R.string.health_section_system))
            JobFlowStatusTag(
                text = health.kind.title(),
                tone = JobFlowTone(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface),
            )
        }
        Text(text = health.kind.message(), style = MaterialTheme.typography.titleLarge)
    }
}

@Composable
fun HealthDetailsCard(health: HealthUiState, onCheckAgain: () -> Unit) {
    JobFlowCard {
        JobFlowSectionHeader(stringResource(R.string.health_section_details))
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
        JobFlowButton(
            text = stringResource(
                if (health.kind == HealthUiKind.NOT_CHECKED) R.string.health_check else R.string.health_check_again,
            ),
            onClick = onCheckAgain,
            loading = health.kind == HealthUiKind.LOADING,
        )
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
