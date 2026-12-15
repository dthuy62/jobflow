package me.dthuy.jobflow.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import me.dthuy.jobflow.R
import me.dthuy.jobflow.ui.auth.AuthKind
import me.dthuy.jobflow.ui.auth.AuthState
import me.dthuy.jobflow.ui.components.JobFlowButtonSize
import me.dthuy.jobflow.ui.components.JobFlowPanel
import me.dthuy.jobflow.ui.components.JobFlowPrimaryButton
import me.dthuy.jobflow.ui.components.JobFlowSecondaryButton
import me.dthuy.jobflow.ui.components.JobFlowSectionTitle

// shortcut: placeholder layout to exercise sign-in, replace it when the account design is ready.
@Composable
fun AccountCard(state: AuthState, onSignIn: () -> Unit, onContinueAsGuest: () -> Unit, onSignOut: () -> Unit) {
    JobFlowPanel {
        JobFlowSectionTitle(stringResource(R.string.account_section))
        Text(text = stringResource(state.kind.message()), style = MaterialTheme.typography.bodyMedium)
        state.error?.let { Text(text = stringResource(it.message), color = MaterialTheme.colorScheme.error) }
        if (state.canSignIn) {
            JobFlowPrimaryButton(
                stringResource(R.string.account_sign_in),
                onSignIn,
                Modifier.fillMaxWidth(),
                loading = state.isBusy,
            )
        }
        if (state.canContinueAsGuest) {
            JobFlowSecondaryButton(
                stringResource(R.string.account_continue_as_guest),
                onContinueAsGuest,
                Modifier.fillMaxWidth(),
                enabled = !state.isBusy,
            )
        }
        if (state.canSignOut) {
            JobFlowSecondaryButton(
                stringResource(R.string.account_sign_out),
                onSignOut,
                Modifier.fillMaxWidth(),
                enabled = !state.isBusy,
            )
        }
    }
}

private fun AuthKind.message(): Int = when (this) {
    AuthKind.LOADING -> R.string.account_loading
    AuthKind.SIGNED_OUT -> R.string.account_signed_out
    AuthKind.GUEST -> R.string.account_guest
    AuthKind.MEMBER -> R.string.account_google
}

@Composable
fun MergeNoticeDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.account_merge_title)) },
        text = { Text(stringResource(R.string.account_merge_message)) },
        confirmButton = {
            JobFlowPrimaryButton(
                text = stringResource(R.string.account_merge_confirm),
                onClick = onConfirm,
                size = JobFlowButtonSize.Medium,
            )
        },
        dismissButton = {
            JobFlowSecondaryButton(
                text = stringResource(R.string.account_merge_cancel),
                onClick = onDismiss,
                size = JobFlowButtonSize.Medium,
            )
        },
    )
}
