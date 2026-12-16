package me.dthuy.jobflow.ui.getstarted

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.dthuy.jobflow.R
import me.dthuy.jobflow.core.common.ErrorAction
import me.dthuy.jobflow.core.common.UiError
import me.dthuy.jobflow.ui.components.JobFlowButton
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.Spacing
import me.dthuy.jobflow.ui.theme.screenBackground

/** Wires [EditPreferencesContent] to its ViewModel; [onClose] runs on the close button and after a save (ADR 18). */
@Composable
fun EditPreferencesScreen(onClose: () -> Unit, viewModel: EditPreferencesViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.status) {
        if (state.status == EditPreferencesStatus.Saved) onClose()
    }
    EditPreferencesContent(
        state = state,
        onSave = { viewModel.onIntent(EditPreferencesIntent.Save(it)) },
        onRetry = { viewModel.onIntent(EditPreferencesIntent.RetryLoad) },
        onClose = onClose,
    )
}

/** The Get Started composer, filled with the last sentence, under a close button. */
@Composable
fun EditPreferencesContent(
    state: EditPreferencesState,
    onSave: (String) -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize()) {
        when (val status = state.status) {
            EditPreferencesStatus.Loading, EditPreferencesStatus.Saved ->
                Box(Modifier.fillMaxSize().screenBackground(JobFlowTheme.tokens))
            is EditPreferencesStatus.LoadFailed -> LoadFailed(status.error, onRetry)
            // Keyed by the loaded sentence, so a reload starts the composer from what the server sent.
            is EditPreferencesStatus.Ready -> key(status.sentence) {
                GetStartedContent(
                    state = state.form,
                    onSend = onSave,
                    // shortcut: CV upload and voice input are not built yet; their buttons do nothing until they are.
                    onUploadCv = {},
                    onSpeak = {},
                    sentence = rememberSentenceState(status.sentence),
                )
            }
        }
        // Top end: the orb holds the top start.
        IconButton(
            onClick = onClose,
            modifier = Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(Spacing.xs),
        ) {
            Icon(Icons.Default.Close, contentDescription = stringResource(R.string.edit_preferences_close))
        }
    }
}

@Composable
private fun LoadFailed(error: UiError, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().screenBackground(JobFlowTheme.tokens).safeDrawingPadding()
            .padding(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.md, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(error.message),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        if (error.action == ErrorAction.Retry) {
            JobFlowButton(text = stringResource(R.string.onboarding_retry), onClick = onRetry)
        }
    }
}

@Preview
@Composable
private fun EditPreferencesContentPreview() = JobFlowTheme {
    EditPreferencesContent(
        state = EditPreferencesState(EditPreferencesStatus.Ready("Senior Android in Ho Chi Minh City, remote")),
        onSave = {},
        onRetry = {},
        onClose = {},
    )
}
