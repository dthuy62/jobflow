package me.dthuy.jobflow.ui.auth

import androidx.compose.runtime.Immutable
import me.dthuy.jobflow.R
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.common.ErrorAction
import me.dthuy.jobflow.core.common.ErrorCode
import me.dthuy.jobflow.core.common.UiError
import me.dthuy.jobflow.core.mvi.UiIntent
import me.dthuy.jobflow.core.mvi.UiState
import me.dthuy.jobflow.domain.auth.AuthError
import me.dthuy.jobflow.domain.auth.IdToken
import me.dthuy.jobflow.domain.auth.Session
import me.dthuy.jobflow.domain.auth.UserId

enum class AuthKind { LOADING, SIGNED_OUT, GUEST, MEMBER }

@Immutable
data class AuthState(
    val kind: AuthKind = AuthKind.LOADING,
    val error: UiError? = null,
    val canSignIn: Boolean = false,
    val canContinueAsGuest: Boolean = false,
    val canSignOut: Boolean = false,
    /**
     * A command runs, here or on another screen. Actions stay offered, so a screen keeps
     * its layout and shows progress.
     */
    val isBusy: Boolean = false,
    /** Who is signed in, so screens of one user are never kept for the next. */
    val userId: UserId? = null,
) : UiState

sealed interface AuthIntent : UiIntent {
    /** [requestToken] shows Google's sheet. A null token means the user closed it. */
    data class SignInWithGoogle(val requestToken: suspend () -> Either<AuthError, IdToken?>) : AuthIntent

    data object ContinueAsGuest : AuthIntent

    /** The screen has shown [AuthState.error], so the next failure, even the same one, shows again. */
    data object ErrorShown : AuthIntent

    data object SignOut : AuthIntent
}

/**
 * [AuthState.kind] always follows the session, so a screen that switches on it does not flicker while a command runs.
 * While one runs the error from the last try is hidden; the service and the ViewModel ignore a second command.
 */
fun authState(session: Session, running: Boolean, error: AuthError?, sessionNotice: Boolean = true): AuthState {
    val failed = error.takeUnless { running }
    val shown = failed?.toUiError()
    return when (session) {
        Session.Unknown -> AuthState(isBusy = running)
        is Session.SignedOut -> AuthState(
            kind = AuthKind.SIGNED_OUT,
            // Say once why they were signed out: until the screen has shown it or the user tries again.
            error = shown ?: SESSION_EXPIRED.takeIf { session.expired && sessionNotice },
            canSignIn = true,
            canContinueAsGuest = session.canStartGuest,
            isBusy = running,
        )
        is Session.Guest -> AuthState(
            AuthKind.GUEST,
            shown,
            canSignIn = true,
            isBusy = running,
            userId = session.userId,
        )
        // After a failed sign-in the button stays while its error shows, to try it again.
        is Session.Member -> AuthState(
            kind = AuthKind.MEMBER,
            error = shown,
            canSignIn = failed != null && failed != AuthError.SignOutFailed,
            canSignOut = true,
            isBusy = running,
            userId = session.userId,
        )
    }
}

private val SESSION_EXPIRED = UiError(R.string.auth_session_expired, ErrorAction.SignIn)

/** Exhaustive on purpose: a new [AuthError] does not compile until it has a message. */
fun AuthError.toUiError(): UiError = when (this) {
    AuthError.Network -> UiError(R.string.error_auth_network, ErrorAction.Retry, ErrorCode.NO_CONNECTION)
    AuthError.NoGoogleAccount -> UiError(R.string.error_auth_no_google_account, ErrorAction.None)
    AuthError.GoogleUnavailable ->
        UiError(R.string.error_auth_google_unavailable, ErrorAction.None, ErrorCode.GOOGLE_UNAVAILABLE)
    is AuthError.SignInFailed -> UiError(R.string.error_auth_sign_in_failed, ErrorAction.Retry, code)
    AuthError.TooManyAttempts -> UiError(R.string.error_auth_too_many_attempts, ErrorAction.Retry)
    AuthError.AccountDisabled -> UiError(R.string.error_auth_account_disabled, ErrorAction.None)
    AuthError.GuestAlreadyUsed -> UiError(R.string.error_auth_guest_already_used, ErrorAction.SignIn)
    AuthError.SignOutFailed ->
        UiError(R.string.error_auth_sign_out_failed, ErrorAction.Retry, ErrorCode.STORAGE_FAILED)
}
