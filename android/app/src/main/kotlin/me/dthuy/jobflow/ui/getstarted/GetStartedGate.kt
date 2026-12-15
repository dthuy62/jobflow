package me.dthuy.jobflow.ui.getstarted

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import me.dthuy.jobflow.ui.components.JobFlowPrimaryButton
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.Spacing
import me.dthuy.jobflow.ui.theme.screenBackground

/**
 * Shows Get Started to a signed-in user who has no preferences yet, otherwise [content]. Keyed by [userId], so a guest
 * who signs in with Google is checked again: the server may have moved their preferences to the member.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun GetStartedGate(userId: String?, content: @Composable () -> Unit) {
    // shortcut: an old user's ViewModel stays in the Activity's store until the Activity ends; harmless, it is idle.
    val viewModel: GetStartedViewModel = hiltViewModel(key = "get-started-$userId")
    val state by viewModel.state.collectAsStateWithLifecycle()
    Crossfade(state.step, animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(), label = "start") { step ->
        when (step) {
            // The check is one quick call; the plain background matches the one shown while the session loads.
            StartStep.CHECKING -> Column(Modifier.fillMaxSize().screenBackground(JobFlowTheme.tokens)) {}
            StartStep.CHECK_FAILED -> CheckFailed(
                error = state.checkError,
                onCheckAgain = { viewModel.onIntent(StartIntent.CheckAgain) },
            )
            StartStep.GET_STARTED -> GetStartedContent(
                state = state.screen,
                onSend = { viewModel.onIntent(StartIntent.Send(it)) },
                // shortcut: CV upload and voice input are not built yet; their buttons do nothing until they are.
                onUploadCv = {},
                onSpeak = {},
            )
            StartStep.DONE -> content()
        }
    }
}

@Composable
private fun CheckFailed(error: UiError?, onCheckAgain: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().screenBackground(JobFlowTheme.tokens).safeDrawingPadding()
            .padding(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.md, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(error?.message ?: R.string.error_unexpected),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        // A session that ended returns to Welcome on its own; only a retry is offered here.
        if (error?.action != ErrorAction.None) {
            JobFlowPrimaryButton(text = stringResource(R.string.health_check_again), onClick = onCheckAgain)
        }
    }
}

@Preview
@Composable
private fun CheckFailedPreview() = JobFlowTheme {
    CheckFailed(UiError(R.string.error_unreachable, ErrorAction.Retry), onCheckAgain = {})
}
