package me.dthuy.jobflow.ui.auth

import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialInterruptedException
import androidx.credentials.exceptions.GetCredentialProviderConfigurationException
import androidx.credentials.exceptions.GetCredentialUnknownException
import androidx.credentials.exceptions.GetCredentialUnsupportedException
import androidx.credentials.exceptions.NoCredentialException
import kotlinx.coroutines.CancellationException
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.common.ErrorCode
import me.dthuy.jobflow.domain.auth.AuthError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class GoogleSignInErrorsTest {

    @Test
    fun `closing the sheet is no token and no error, online or offline`() {
        // No message, the text Google sends when the user closes the sheet, and a wording this build does not know.
        listOf(
            GetCredentialCancellationException(),
            GetCredentialCancellationException("[16] Cancelled by user."),
            GetCredentialCancellationException("[16] Something new."),
        ).forEach { assertEquals(Either.Right(null), it.toGoogleSignInResult()) }
    }

    @Test
    fun `a failure Google reports as cancelled is a sign-in to try again`() {
        // What Google sends when the sign-in fails after the user picked an account, for example offline.
        val failed = GetCredentialCancellationException("[16] Account reauth failed.")

        assertEquals(
            Either.Left(AuthError.SignInFailed(ErrorCode.GOOGLE_SIGN_IN_FAILED)),
            failed.toGoogleSignInResult(),
        )
    }

    @Test
    fun `no Google account on the device says so`() {
        assertEquals(
            Either.Left(AuthError.NoGoogleAccount),
            NoCredentialException().toGoogleSignInResult(),
        )
    }

    @Test
    fun `a device or build that cannot run Google sign-in says so`() {
        val unavailable = Either.Left(AuthError.GoogleUnavailable)

        assertEquals(unavailable, GetCredentialProviderConfigurationException().toGoogleSignInResult())
        assertEquals(unavailable, GetCredentialUnsupportedException().toGoogleSignInResult())
    }

    @Test
    fun `other credential failures can be retried`() {
        val failed = Either.Left(AuthError.SignInFailed(ErrorCode.GOOGLE_SIGN_IN_FAILED))

        assertEquals(failed, GetCredentialInterruptedException().toGoogleSignInResult())
        assertEquals(failed, GetCredentialUnknownException().toGoogleSignInResult())
    }

    @Test
    fun `an unexpected exception is rethrown in debug`() {
        assertThrows(IllegalStateException::class.java) { IllegalStateException().toGoogleSignInResult() }
    }

    @Test
    fun `cancellation is rethrown`() {
        assertThrows(CancellationException::class.java) { CancellationException().toGoogleSignInResult() }
    }
}
