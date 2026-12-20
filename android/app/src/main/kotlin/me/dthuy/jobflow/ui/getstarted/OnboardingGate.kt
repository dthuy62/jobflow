package me.dthuy.jobflow.ui.getstarted

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import me.dthuy.jobflow.ui.components.JobFlowButton
import me.dthuy.jobflow.ui.components.text
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import me.dthuy.jobflow.ui.theme.Spacing
import me.dthuy.jobflow.ui.theme.screenBackground

/**
 * Shows Get Started to a signed-in user who has no preferences yet, otherwise [content]. Keyed by [userId], so a guest
 * who signs in with Google is checked again: the server may have moved their preferences to the member.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OnboardingGate(userId: String?, content: @Composable () -> Unit) {
    // shortcut: an old user's ViewModel stays in the Activity's store until the Activity ends; harmless, it is idle.
    val viewModel: OnboardingViewModel = hiltViewModel(key = "onboarding-$userId")
    val state by viewModel.state.collectAsStateWithLifecycle()
    Crossfade(state.status, animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(), label = "onboarding") {
        when (it) {
            // The check is one quick call; the plain background matches the one shown while the session loads.
            OnboardingStatus.Checking -> Box(Modifier.fillMaxSize().screenBackground(JobFlowTheme.tokens))
            is OnboardingStatus.CheckFailed -> LoadFailedContent(
                error = it.error,
                onRetry = { viewModel.onIntent(OnboardingIntent.RetryCheck) },
            )
            OnboardingStatus.Required -> GetStartedContent(
                state = state.form,
                onSend = { sentence -> viewModel.onIntent(OnboardingIntent.Send(sentence)) },
                // shortcut: CV upload and voice input are not built yet; their buttons do nothing until they are.
                onUploadCv = {},
                onSpeak = {},
            )
            OnboardingStatus.Completed -> content()
        }
    }
}

/** A failed load, full screen: the error and, when trying again can help, a retry button. */
@Composable
internal fun LoadFailedContent(error: UiError, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().screenBackground(JobFlowTheme.tokens).safeDrawingPadding()
            .padding(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.md, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = error.text(),
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        // A session that ended returns to Welcome on its own; only a retry is offered here.
        if (error.action == ErrorAction.Retry) {
            JobFlowButton(text = stringResource(R.string.onboarding_retry), onClick = onRetry)
        }
    }
}

@Preview
@Composable
private fun LoadFailedContentPreview() = JobFlowTheme {
    LoadFailedContent(UiError(R.string.error_unreachable, ErrorAction.Retry), onRetry = {})
}
