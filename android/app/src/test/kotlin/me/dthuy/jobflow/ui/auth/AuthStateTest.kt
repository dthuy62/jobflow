package me.dthuy.jobflow.ui.auth

import me.dthuy.jobflow.R
import me.dthuy.jobflow.domain.auth.AuthError
import me.dthuy.jobflow.domain.auth.Session
import me.dthuy.jobflow.domain.auth.UserId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthStateTest {
    private val guest = Session.Guest(UserId("uid"))
    private val member = Session.Member(UserId("uid"))
    private val failure = AuthError.Network

    @Test
    fun `an unknown session offers nothing yet`() {
        assertEquals(AuthState(), authState(Session.Unknown, running = false, error = null))
    }

    @Test
    fun `running keeps the kind and the actions, and hides the last error`() {
        val state = authState(Session.SignedOut(canStartGuest = true), running = true, error = failure)

        assertEquals(AuthKind.SIGNED_OUT, state.kind)
        assertTrue(state.isBusy && state.canSignIn && state.canContinueAsGuest)
        assertNull(state.error)
    }

    @Test
    fun `signed out on a new install offers Google or a guest`() {
        val state = authState(Session.SignedOut(canStartGuest = true), running = false, error = null)

        assertEquals(AuthKind.SIGNED_OUT, state.kind)
        assertTrue(state.canSignIn && state.canContinueAsGuest)
        assertFalse(state.canSignOut)
    }

    @Test
    fun `signed out after this install's guest offers only Google`() {
        val state = authState(Session.SignedOut(canStartGuest = false), running = false, error = null)

        assertTrue(state.canSignIn)
        assertFalse(state.canContinueAsGuest)
    }

    @Test
    fun `a guest can sign in, and cannot sign out and lose their identity`() {
        val state = authState(guest, running = false, error = null)

        assertEquals(AuthKind.GUEST, state.kind)
        assertTrue(state.canSignIn)
        assertFalse(state.canSignOut)
    }

    @Test
    fun `a member can sign out`() {
        val state = authState(member, running = false, error = null)

        assertEquals(AuthKind.MEMBER, state.kind)
        assertFalse(state.canSignIn)
        assertTrue(state.canSignOut)
        assertNull(state.error)
    }

    @Test
    fun `a member's failed sign-in can be tried again`() {
        val state = authState(member, running = false, error = failure)

        assertEquals(failure.toUiError(), state.error)
        assertTrue(state.canSignIn)
    }

    @Test
    fun `a member whose sign-out failed sees why, and is not offered a sign-in`() {
        val state = authState(member, running = false, error = AuthError.SignOutFailed)

        assertEquals(AuthError.SignOutFailed.toUiError(), state.error)
        assertFalse(state.canSignIn)
        assertTrue(state.canSignOut)
    }

    @Test
    fun `a session the backend ended says why, until the next try fails for its own reason`() {
        val expired = Session.SignedOut(canStartGuest = false, expired = true)

        assertEquals(R.string.auth_session_expired, authState(expired, running = false, error = null).error?.message)
        assertEquals(failure.toUiError(), authState(expired, running = false, error = failure).error)
    }

    @Test
    fun `the signed-in user is named, so screens can tell users apart`() {
        assertEquals(UserId("uid"), authState(guest, running = false, error = null).userId)
        assertEquals(UserId("uid"), authState(member, running = false, error = null).userId)
        assertNull(authState(Session.SignedOut(canStartGuest = true), running = false, error = null).userId)
    }
}
