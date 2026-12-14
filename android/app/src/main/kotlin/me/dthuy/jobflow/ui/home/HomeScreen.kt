package me.dthuy.jobflow.ui.home

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.dthuy.jobflow.R
import me.dthuy.jobflow.ui.components.JobFlowButtonSize
import me.dthuy.jobflow.ui.components.JobFlowPage
import me.dthuy.jobflow.ui.components.JobFlowPanel
import me.dthuy.jobflow.ui.components.JobFlowPrimaryButton
import me.dthuy.jobflow.ui.components.JobFlowSectionTitle
import me.dthuy.jobflow.ui.health.HealthSummaryCard
import me.dthuy.jobflow.ui.health.HealthUiKind
import me.dthuy.jobflow.ui.health.HealthUiState
import me.dthuy.jobflow.ui.health.ReadinessCard
import me.dthuy.jobflow.ui.health.UnhealthyDialog
import me.dthuy.jobflow.ui.theme.JobFlowTheme

@Composable
fun HomeScreen(
    contentPadding: PaddingValues,
    onOpenSettings: () -> Unit,
    onOpenInputs: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    HomeContent(
        state = state,
        contentPadding = contentPadding,
        onIntent = viewModel::onIntent,
        onOpenSettings = onOpenSettings,
        onOpenInputs = onOpenInputs,
    )
}

@Composable
fun HomeContent(
    state: HomeState,
    contentPadding: PaddingValues,
    onIntent: (HomeIntent) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenInputs: () -> Unit,
    modifier: Modifier = Modifier,
) {
    JobFlowPage(title = stringResource(R.string.home_title), contentPadding = contentPadding, modifier = modifier) {
        HealthSummaryCard(state.health)
        JobFlowPanel {
            JobFlowSectionTitle(stringResource(R.string.home_next_action))
            Text(text = stringResource(R.string.home_next_action_title), style = MaterialTheme.typography.titleLarge)
            Text(text = stringResource(R.string.home_next_action_body), style = MaterialTheme.typography.bodyMedium)
            JobFlowPrimaryButton(
                text = stringResource(R.string.home_open_inputs),
                onClick = onOpenInputs,
                size = JobFlowButtonSize.Medium,
            )
        }
        ReadinessCard(state.health)
    }

    if (state.showUnhealthyDialog) {
        UnhealthyDialog(
            health = state.health,
            onDismiss = { onIntent(HomeIntent.DismissDialog) },
            onOpenDetails = {
                // Following the dialog also dismisses it for good.
                onIntent(HomeIntent.DismissDialog)
                onOpenSettings()
            },
        )
    }
}

@Preview
@Composable
private fun HomeContentPreview() {
    JobFlowTheme {
        HomeContent(
            state = HomeState(health = HealthUiState(kind = HealthUiKind.READY, databaseStatus = "ok")),
            contentPadding = PaddingValues(),
            onIntent = {},
            onOpenSettings = {},
            onOpenInputs = {},
        )
    }
}
