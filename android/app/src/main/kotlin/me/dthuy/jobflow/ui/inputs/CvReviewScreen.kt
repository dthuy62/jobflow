package me.dthuy.jobflow.ui.inputs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.dthuy.jobflow.R
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.domain.model.CV_MARKDOWN_MAX_CHARS
import me.dthuy.jobflow.ui.components.JobFlowButton
import me.dthuy.jobflow.ui.components.JobFlowButtonSize
import me.dthuy.jobflow.ui.components.JobFlowStatusTag
import me.dthuy.jobflow.ui.components.JobFlowTonalButton
import me.dthuy.jobflow.ui.components.text
import me.dthuy.jobflow.ui.components.toUiError
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.Spacing
import me.dthuy.jobflow.ui.theme.screenBackground

@Composable
fun CvReviewScreen(onClose: () -> Unit, viewModel: CvReviewViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(state.status) {
        if (state.status == CvReviewStatus.Saved || state.status == CvReviewStatus.Discarded) onClose()
    }
    CvReviewContent(state, viewModel.text, viewModel::onSave, viewModel::onDiscard, viewModel::onRetry, onClose)
}

/**
 * The CV's text in one editable field, over a Save button. Leaving keeps the text as the draft; only Discard,
 * after a yes, drops it.
 */
@Composable
fun CvReviewContent(
    state: CvReviewUiState,
    text: TextFieldState,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        // safeDrawing includes the keyboard, so the Save button stays above it.
        modifier.fillMaxSize().screenBackground(JobFlowTheme.tokens).safeDrawingPadding()
            .padding(start = Spacing.md, end = Spacing.md, bottom = Spacing.md),
        verticalArrangement = Arrangement.spacedBy(Spacing.ms),
    ) {
        Header(state, onClose)
        when (val status = state.status) {
            CvReviewStatus.Loading, CvReviewStatus.Saved, CvReviewStatus.Discarded -> Unit
            is CvReviewStatus.LoadFailed -> {
                Text(status.error.toUiError().text(), style = MaterialTheme.typography.bodyMedium)
                JobFlowTonalButton(stringResource(R.string.cv_retry), onRetry)
            }
            is CvReviewStatus.Ready -> {
                Editor(status, text, onSave)
                if (state.unsaved) Discard(onDiscard, enabled = !status.saving)
            }
        }
    }
}

/** Dropping unsaved text cannot be undone, so it asks first. */
@Composable
private fun Discard(onDiscard: () -> Unit, enabled: Boolean) {
    var asking by rememberSaveable { mutableStateOf(false) }
    JobFlowTonalButton(
        text = stringResource(R.string.cv_discard),
        onClick = { asking = true },
        modifier = Modifier.fillMaxWidth(),
        enabled = enabled,
    )
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            title = { Text(stringResource(R.string.cv_discard_title)) },
            text = { Text(stringResource(R.string.cv_discard_message)) },
            confirmButton = {
                JobFlowButton(
                    text = stringResource(R.string.cv_discard_confirm),
                    onClick = {
                        asking = false
                        onDiscard()
                    },
                )
            },
            dismissButton = { JobFlowTonalButton(stringResource(R.string.cv_discard_cancel), { asking = false }) },
        )
    }
}

@Composable
private fun Header(state: CvReviewUiState, onClose: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cv_review_back))
        }
        Text(stringResource(R.string.cv_title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        if (state.status is CvReviewStatus.Ready) {
            if (state.unsaved) {
                JobFlowStatusTag(stringResource(R.string.cv_not_saved), JobFlowTheme.tokens.warning)
            } else {
                JobFlowStatusTag(stringResource(R.string.cv_saved), JobFlowTheme.tokens.interview)
            }
        }
    }
}

@Composable
private fun ColumnScope.Editor(status: CvReviewStatus.Ready, text: TextFieldState, onSave: () -> Unit) {
    Text(
        stringResource(R.string.cv_review_hint),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Surface(Modifier.weight(1f).fillMaxWidth(), shape = MaterialTheme.shapes.largeIncreased) {
        val label = stringResource(R.string.cv_review_field)
        BasicTextField(
            state = text,
            modifier = Modifier.fillMaxSize().padding(Spacing.md).semantics { contentDescription = label },
            // An edit made while a save is on its way would be dropped with the draft.
            readOnly = status.saving,
            // The server takes no more, and a row far past this cannot be read back from the draft table.
            inputTransformation = InputTransformation.maxLength(CV_MARKDOWN_MAX_CHARS),
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface),
        )
    }
    status.saveError?.let { SaveError(it) }
    JobFlowButton(
        text = stringResource(R.string.cv_save),
        onClick = onSave,
        modifier = Modifier.fillMaxWidth(),
        size = JobFlowButtonSize.Medium,
        enabled = text.text.isNotBlank(),
        loading = status.saving,
    )
}

@Composable
private fun SaveError(error: DataSourceError) {
    Text(
        stringResource(R.string.cv_save_failed, error.toUiError().text()),
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.error,
    )
}

/** Made-up text, for previews and screenshots. */
const val SAMPLE_CV_TEXT = "Sample Person\nStaff nurse\n\nSummary\nEight years on medical and surgical wards. " +
    "Leads a shift of six and trains new starters.\n\nExperience\nExample Hospital, 2019 to now\n" +
    "- Runs handover for a 28-bed ward\n- Cut medication errors by a fifth with a double-check round\n\n" +
    "Education\nBSc Nursing, Example University, 2017"

@Preview
@Composable
private fun CvReviewContentPreview() {
    JobFlowTheme {
        val state = CvReviewUiState(CvReviewStatus.Ready(), unsaved = true)
        CvReviewContent(state, TextFieldState(SAMPLE_CV_TEXT), {}, {}, {}, {})
    }
}
