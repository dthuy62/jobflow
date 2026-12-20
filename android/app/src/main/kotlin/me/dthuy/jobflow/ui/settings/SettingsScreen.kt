package me.dthuy.jobflow.ui.settings

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.dthuy.jobflow.R
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.domain.auth.AuthError
import me.dthuy.jobflow.domain.auth.IdToken
import me.dthuy.jobflow.ui.auth.AuthIntent
import me.dthuy.jobflow.ui.auth.AuthKind
import me.dthuy.jobflow.ui.auth.AuthState
import me.dthuy.jobflow.ui.auth.AuthViewModel
import me.dthuy.jobflow.ui.auth.requestGoogleIdToken
import me.dthuy.jobflow.ui.components.JobFlowListItem
import me.dthuy.jobflow.ui.components.JobFlowListPosition
import me.dthuy.jobflow.ui.components.JobFlowScaffold
import me.dthuy.jobflow.ui.components.JobFlowSectionHeader
import me.dthuy.jobflow.ui.health.HealthGroup
import me.dthuy.jobflow.ui.theme.Spacing

@Composable
fun SettingsScreen(
    contentPadding: PaddingValues,
    onEditPreferences: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
    authViewModel: AuthViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val auth by authViewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val webClientId = stringResource(R.string.default_web_client_id)
    SettingsContent(
        state = state,
        auth = auth,
        contentPadding = contentPadding,
        onEditPreferences = onEditPreferences,
        onCheckAgain = viewModel::onCheckAgain,
        onAuthIntent = authViewModel::onIntent,
        requestGoogleToken = { requestGoogleIdToken(context, webClientId) },
        developer = { DeveloperGroup() },
    )
}

@Suppress("LongParameterList") // The screen's callbacks, passed through unchanged.
@Composable
fun SettingsContent(
    state: SettingsUiState,
    auth: AuthState,
    contentPadding: PaddingValues,
    onEditPreferences: () -> Unit,
    onCheckAgain: () -> Unit,
    onAuthIntent: (AuthIntent) -> Unit,
    requestGoogleToken: suspend () -> Either<AuthError, IdToken?>,
    modifier: Modifier = Modifier,
    // The dev flavor's test push; a slot, so previews and screenshots need no ViewModel.
    developer: @Composable () -> Unit = {},
) {
    var confirmingMerge by rememberSaveable { mutableStateOf(false) }
    val signIn = { onAuthIntent(AuthIntent.SignInWithGoogle(requestGoogleToken)) }
    if (confirmingMerge) {
        MergeNoticeDialog(
            onConfirm = {
                confirmingMerge = false
                signIn()
            },
            onDismiss = { confirmingMerge = false },
        )
    }
    JobFlowScaffold(
        title = stringResource(R.string.settings_title),
        contentPadding = contentPadding,
        modifier = modifier,
    ) {
        AccountCard(
            state = auth,
            // A guest is told first that their data moves to the account they pick.
            onSignIn = { if (auth.kind == AuthKind.GUEST) confirmingMerge = true else signIn() },
            onContinueAsGuest = { onAuthIntent(AuthIntent.ContinueAsGuest) },
            onSignOut = { onAuthIntent(AuthIntent.SignOut) },
        )
        JobFlowSectionHeader(
            text = stringResource(R.string.settings_preferences_section),
            modifier = Modifier.padding(start = Spacing.xs, top = Spacing.sm),
        )
        // One tappable row instead of a card holding a full-width button.
        JobFlowListItem(position = JobFlowListPosition.Only, onClick = onEditPreferences) {
            Text(
                text = stringResource(R.string.feed_edit_preferences),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HealthGroup(state.health, onCheckAgain = onCheckAgain)
        developer()
    }
}

@Preview
@Composable
private fun SettingsContentPreview() {
    SettingsContent(
        state = SettingsUiState(),
        auth = AuthState(),
        contentPadding = PaddingValues(),
        onEditPreferences = {},
        onCheckAgain = {},
        onAuthIntent = {},
        requestGoogleToken = { Either.Right(null) },
    )
}
