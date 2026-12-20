package me.dthuy.jobflow.ui.home

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import me.dthuy.jobflow.R
import me.dthuy.jobflow.ui.components.JobFlowButton
import me.dthuy.jobflow.ui.components.JobFlowCard
import me.dthuy.jobflow.ui.components.JobFlowScaffold
import me.dthuy.jobflow.ui.components.JobFlowSectionHeader
import me.dthuy.jobflow.ui.theme.JobFlowTheme

/** No state of its own, so no ViewModel: system health lives in Settings and is checked only on request. */
@Composable
fun HomeContent(contentPadding: PaddingValues, onOpenInputs: () -> Unit, modifier: Modifier = Modifier) {
    JobFlowScaffold(title = stringResource(R.string.home_title), contentPadding = contentPadding, modifier = modifier) {
        JobFlowCard {
            JobFlowSectionHeader(stringResource(R.string.home_next_action))
            Text(text = stringResource(R.string.home_next_action_title), style = MaterialTheme.typography.titleMedium)
            Text(text = stringResource(R.string.home_next_action_body), style = MaterialTheme.typography.bodyMedium)
            JobFlowButton(text = stringResource(R.string.home_open_inputs), onClick = onOpenInputs)
        }
    }
}

@Preview
@Composable
private fun HomeContentPreview() {
    JobFlowTheme { HomeContent(contentPadding = PaddingValues(), onOpenInputs = {}) }
}
