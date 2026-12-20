package me.dthuy.jobflow.ui.auth

import android.content.Context
import androidx.credentials.Credential
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import kotlinx.coroutines.CancellationException
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.common.ErrorCode
import me.dthuy.jobflow.core.common.catch
import me.dthuy.jobflow.core.common.fold
import me.dthuy.jobflow.core.common.left
import me.dthuy.jobflow.core.common.right
import me.dthuy.jobflow.core.common.unexpected
import me.dthuy.jobflow.domain.auth.AuthError
import me.dthuy.jobflow.domain.auth.IdToken
import timber.log.Timber

/**
 * Shows Google's sign-in sheet, which needs an Activity [context], so this one data source lives in the UI layer.
 * A null token means the user closed the sheet, which is not a failure.
 */
suspend fun requestGoogleIdToken(context: Context, webClientId: String): Either<AuthError, IdToken?> =
    Either.catch(onError = { it }) { context.pickGoogleIdToken(webClientId) }
        .fold(onLeft = Throwable::toGoogleSignInResult, onRight = { it.right() })

/**
 * Credential Manager's error mapper: the only code that knows its exception types. Closing the sheet is not an error,
 * so it answers with no token.
 */
fun Throwable.toGoogleSignInResult(): Either<AuthError, IdToken?> = when (this) {
    is CancellationException -> throw this
    is GetCredentialCancellationException -> if (isClosedByUser) null.right() else googleFailed()
    is NoCredentialException -> AuthError.NoGoogleAccount.left()
    is GetCredentialProviderConfigurationException, is GetCredentialUnsupportedException -> {
        Timber.w(this, "Google sign-in is unavailable")
        AuthError.GoogleUnavailable.left()
    }
    is GetCredentialException, is GoogleIdTokenParsingException -> googleFailed()
    else -> {
        unexpected(this)
        AuthError.SignInFailed(ErrorCode.UNEXPECTED).left()
    }
}

private suspend fun Context.pickGoogleIdToken(webClientId: String): IdToken {
    val option = GetSignInWithGoogleOption.Builder(webClientId).build()
    val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
    return CredentialManager.create(this).getCredential(this, request).credential.googleIdToken()
}

private fun Credential.googleIdToken(): IdToken =
    if (this is CustomCredential && type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
        IdToken(GoogleIdTokenCredential.createFrom(data).idToken)
    } else {
        throw GetCredentialUnknownException("Google's sheet returned another type of credential")
    }

private fun Throwable.googleFailed(): Either<AuthError, Nothing> {
    Timber.w(this, "Google sign-in failed")
    return AuthError.SignInFailed(ErrorCode.GOOGLE_SIGN_IN_FAILED).left()
}

/**
 * Google reports the user closing the sheet ("[16] Cancelled by user.") and a sign-in that failed after an account was
 * picked ("[16] Account reauth failed.") with the same exception, type and status code; only the message differs.
 * Closing must never show an error, so a missing or unknown message counts as the user's.
 */
private val GetCredentialCancellationException.isClosedByUser: Boolean
    get() = message?.contains(FAILED_AFTER_PICK, ignoreCase = true) != true

private const val FAILED_AFTER_PICK = "reauth failed"
