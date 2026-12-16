package me.dthuy.jobflow.ui.inputs

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import me.dthuy.jobflow.R
import me.dthuy.jobflow.ui.components.JobFlowCard
import me.dthuy.jobflow.ui.components.JobFlowScaffold
import me.dthuy.jobflow.ui.components.JobFlowSectionHeader
import me.dthuy.jobflow.ui.theme.JobFlowTheme

/** Placeholder for the CV, profile and portal editors (Stories 2.5 and 3.3); no state yet, so no ViewModel. */
@Composable
fun InputsScreen(contentPadding: PaddingValues, modifier: Modifier = Modifier) {
    JobFlowScaffold(
        title = stringResource(R.string.inputs_title),
        contentPadding = contentPadding,
        modifier = modifier,
    ) {
        PlaceholderCard(R.string.inputs_cv, R.string.inputs_cv_body)
        PlaceholderCard(R.string.inputs_profile, R.string.inputs_profile_body)
        PlaceholderCard(R.string.inputs_portals, R.string.inputs_portals_body)
    }
}

@Composable
private fun PlaceholderCard(@StringRes title: Int, @StringRes body: Int) {
    JobFlowCard {
        JobFlowSectionHeader(stringResource(title))
        Text(stringResource(body), style = MaterialTheme.typography.bodyMedium)
        Text(
            stringResource(R.string.inputs_coming_soon),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Preview
@Composable
private fun InputsScreenPreview() {
    JobFlowTheme { InputsScreen(contentPadding = PaddingValues()) }
}
