package me.dthuy.jobflow.ui.inputs

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import me.dthuy.jobflow.R
import me.dthuy.jobflow.ui.components.JobFlowCard
import me.dthuy.jobflow.ui.components.JobFlowScaffold
import me.dthuy.jobflow.ui.components.JobFlowSectionHeader
import me.dthuy.jobflow.ui.theme.JobFlowTheme

private val PDF_ONLY = arrayOf("application/pdf")

@Composable
fun InputsScreen(
    contentPadding: PaddingValues,
    onReviewCv: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: CvViewModel = hiltViewModel(),
) {
    val cv by viewModel.uiState.collectAsStateWithLifecycle()
    // A PDF that was just read goes straight to its review, once.
    LaunchedEffect(cv.openReview) {
        if (cv.openReview) {
            viewModel.onReviewOpened()
            onReviewCv()
        }
    }
    // The system's picker: no storage permission, and the app can read only the one file the user picks.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.onPdfPicked(it.toString()) }
    }
    InputsContent(
        cv = cv,
        contentPadding = contentPadding,
        onChoosePdf = { picker.launch(PDF_ONLY) },
        onReviewCv = onReviewCv,
        onRetryPick = viewModel::onRetryPick,
        onRetryCv = viewModel::onRetry,
        modifier = modifier,
    )
}

/** The CV, then placeholders for the profile and portal editors (Story 3.3). */
@Composable
fun InputsContent(
    cv: CvUiState,
    contentPadding: PaddingValues,
    onChoosePdf: () -> Unit,
    onReviewCv: () -> Unit,
    onRetryPick: () -> Unit,
    onRetryCv: () -> Unit,
    modifier: Modifier = Modifier,
) {
    JobFlowScaffold(
        title = stringResource(R.string.inputs_title),
        contentPadding = contentPadding,
        modifier = modifier,
    ) {
        CvCard(cv, onChoosePdf, onReviewCv, onRetryPick, onRetryCv)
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

/** A saved CV, for previews and screenshots. */
val sampleCv = CvUiState(CvContent.Saved(words = 412, updatedAt = Instant.parse("2026-11-02T08:00:00Z")))

@Preview
@Composable
private fun InputsContentPreview() {
    JobFlowTheme { InputsContent(sampleCv, PaddingValues(), {}, {}, {}, {}) }
}
