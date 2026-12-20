package me.dthuy.jobflow.ui.welcome

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import me.dthuy.jobflow.R
import me.dthuy.jobflow.core.common.ErrorAction
import me.dthuy.jobflow.core.common.UiError
import me.dthuy.jobflow.domain.auth.AuthError
import me.dthuy.jobflow.ui.auth.AuthKind
import me.dthuy.jobflow.ui.auth.AuthState
import me.dthuy.jobflow.ui.auth.toUiError
import me.dthuy.jobflow.ui.theme.JobFlowTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Behavior of the stateless screen: what each state offers and what each tap calls. No ViewModel, no Hilt. */
@RunWith(RobolectricTestRunner::class)
class WelcomeContentTest {
    @get:Rule
    val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val newInstall = AuthState(kind = AuthKind.SIGNED_OUT, canSignIn = true, canContinueAsGuest = true)
    private var googleTaps = 0
    private var guestTaps = 0
    private var errorsShown = 0

    private fun text(id: Int) = context.getString(id)

    private fun show(state: AuthState) = compose.setContent {
        JobFlowTheme {
            WelcomeContent(
                state = state,
                onSignInWithGoogle = { googleTaps++ },
                onContinueAsGuest = { guestTaps++ },
                onErrorShown = { errorsShown++ },
                welcome = rememberWelcomeState(autoAdvance = false),
            )
        }
    }

    @Test
    fun `closed, it offers one button and hides the sign-in options`() {
        show(newInstall)

        compose.onNodeWithText(text(R.string.welcome_open)).assertExists()
        compose.onNodeWithText(text(R.string.welcome_sheet_title)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.welcome_google)).assertDoesNotExist()
    }

    @Test
    fun `opening shows Google and the guest action, and each calls back once`() {
        show(newInstall)

        compose.onNodeWithText(text(R.string.welcome_open)).performClick()
        compose.onNodeWithText(text(R.string.welcome_google)).performClick()
        compose.onNodeWithText(text(R.string.welcome_guest)).performClick()

        compose.onNodeWithText(text(R.string.welcome_sheet_title)).assertExists()
        assertEquals(1, googleTaps)
        assertEquals(1, guestTaps)
    }

    @Test
    fun `after this install's guest, only Google is offered`() {
        show(newInstall.copy(canContinueAsGuest = false))

        compose.onNodeWithText(text(R.string.welcome_open)).performClick()

        compose.onNodeWithText(text(R.string.welcome_google)).assertExists()
        compose.onNodeWithText(text(R.string.welcome_guest)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.welcome_open)).assertDoesNotExist()
    }

    @Test
    fun `a session that ended opens on the sheet and says why`() {
        val expired = newInstall.copy(error = UiError(R.string.auth_session_expired, ErrorAction.SignIn))
        compose.setContent {
            JobFlowTheme { WelcomeContent(state = expired, onSignInWithGoogle = {}, onContinueAsGuest = {}) }
        }

        compose.onNodeWithText(text(R.string.welcome_google)).assertExists()
        compose.onNodeWithText(text(R.string.auth_session_expired)).assertExists()
    }

    @Test
    fun `collapse closes the sheet without signing in`() {
        show(newInstall)

        compose.onNodeWithText(text(R.string.welcome_open)).performClick()
        compose.onNodeWithContentDescription(text(R.string.welcome_collapse)).performClick()

        compose.onNodeWithText(text(R.string.welcome_sheet_title)).assertDoesNotExist()
        assertEquals(0, googleTaps + guestTaps)
    }

    @Test
    fun `a failed sign-in shows its message and number in a snackbar`() {
        show(newInstall.copy(error = AuthError.Network.toUiError()))

        val shown = context.getString(R.string.error_with_code, text(R.string.error_auth_network), 10001)
        compose.onNodeWithText(shown).assertExists()
    }

    @Test
    fun `dismissing the snackbar tells the screen the error was shown`() {
        show(newInstall.copy(error = AuthError.Network.toUiError()))

        compose.onNodeWithContentDescription(text(R.string.snackbar_dismiss)).performClick()
        compose.waitForIdle()

        assertEquals(1, errorsShown)
    }
}
