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
import me.dthuy.jobflow.ui.components.JobFlowButton
import me.dthuy.jobflow.ui.components.JobFlowCard
import me.dthuy.jobflow.ui.components.JobFlowSectionHeader
import me.dthuy.jobflow.ui.components.JobFlowTonalButton
import me.dthuy.jobflow.ui.components.text

// shortcut: placeholder layout to exercise sign-in, replace it when the account design is ready.
@Composable
fun AccountCard(state: AuthState, onSignIn: () -> Unit, onContinueAsGuest: () -> Unit, onSignOut: () -> Unit) {
    JobFlowCard {
        JobFlowSectionHeader(stringResource(R.string.account_section))
        Text(text = stringResource(state.kind.message()), style = MaterialTheme.typography.bodyMedium)
        state.error?.let { Text(text = it.text(), color = MaterialTheme.colorScheme.error) }
        if (state.canSignIn) {
            JobFlowButton(
                stringResource(R.string.account_sign_in),
                onSignIn,
                Modifier.fillMaxWidth(),
                loading = state.isBusy,
            )
        }
        if (state.canContinueAsGuest) {
            JobFlowTonalButton(
                stringResource(R.string.account_continue_as_guest),
                onContinueAsGuest,
                Modifier.fillMaxWidth(),
                enabled = !state.isBusy,
            )
        }
        if (state.canSignOut) {
            JobFlowTonalButton(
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
            JobFlowButton(
                text = stringResource(R.string.account_merge_confirm),
                onClick = onConfirm,
            )
        },
        dismissButton = {
            JobFlowTonalButton(
                text = stringResource(R.string.account_merge_cancel),
                onClick = onDismiss,
            )
        },
    )
}
