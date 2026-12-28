package me.dthuy.jobflow.data.auth

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.common.ErrorCode
import me.dthuy.jobflow.domain.auth.AuthError
import me.dthuy.jobflow.domain.auth.IdToken
import me.dthuy.jobflow.domain.auth.Session
import me.dthuy.jobflow.domain.auth.SignInMethod
import me.dthuy.jobflow.domain.auth.UserDataStore
import me.dthuy.jobflow.domain.auth.UserId
import me.dthuy.jobflow.testing.FIXED_CLOCK
import me.dthuy.jobflow.testing.FakeAuthApi
import me.dthuy.jobflow.testing.FakeIdentityProvider
import me.dthuy.jobflow.testing.FakeSessionStore
import me.dthuy.jobflow.testing.GUEST_ID
import me.dthuy.jobflow.testing.MEMBER_ID
import me.dthuy.jobflow.testing.storedSession
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

@OptIn(ExperimentalCoroutinesApi::class)
class AuthenticationServiceImplTest {
    private val google = SignInMethod.Google(IdToken("google"))
    private val signedOutFresh = Session.SignedOut(canStartGuest = true)

    private val store = FakeSessionStore()
    private val identity = FakeIdentityProvider()
    private val api = FakeAuthApi()
    private val tokens = SessionTokens(store, { api }, FIXED_CLOCK)
    private var clears = 0
    private val moves = mutableListOf<Pair<UserId, UserId>>()

    /** A store with data only the device holds: it can hand it to a new owner. */
    private val movingStore = object : UserDataStore {
        override suspend fun clearUserData() {
            clears++
        }

        override suspend fun moveUserData(from: UserId, to: UserId) {
            moves += from to to
        }
    }
    private var installationId: String? = "install_1"

    // The session

    @Test
    fun `nothing stored is signed out, and nothing is cleared`() = test {
        val service = service()

        assertEquals(signedOutFresh, service.session.value)
        assertEquals(0, clears)
    }

    // Local data belongs to one user

    @Test
    fun `the owner's data is kept from one launch to the next`() = test {
        store.session = storedSession(MEMBER_ID, isGuest = false)
        store.dataOwner = MEMBER_ID

        service()

        assertEquals(0, clears)
    }

    @Test
    fun `data left by someone else is cleared before the session shows, and the new owner recorded`() = test {
        store.dataOwner = MEMBER_ID
        var sessionDuringClear: Session? = null
        lateinit var service: AuthenticationServiceImpl
        service = service(UserDataStore { sessionDuringClear = service.session.value })

        service.signIn(SignInMethod.Guest)

        assertEquals(signedOutFresh, sessionDuringClear)
        assertEquals(Session.Guest(GUEST_ID), service.session.value)
        assertEquals(GUEST_ID, store.dataOwner)
    }

    @Test
    fun `a failing store blocks neither the session nor the others, and the clean-up stays owed`() = test {
        store.session = storedSession(MEMBER_ID, isGuest = false)
        store.dataOwner = GUEST_ID
        val service = service(UserDataStore { error("broken") }, UserDataStore { clears++ })

        assertEquals(Session.Member(MEMBER_ID), service.session.value)
        assertEquals(1, clears)
        assertEquals(GUEST_ID, store.dataOwner)

        // The next launch clears again.
        service()

        assertEquals(2, clears)
        assertEquals(MEMBER_ID, store.dataOwner)
    }

    @Test
    fun `a stored guest or member is restored offline`() = test {
        store.session = storedSession(GUEST_ID, isGuest = true)
        assertEquals(Session.Guest(GUEST_ID), service().session.value)

        store.session = storedSession(MEMBER_ID, isGuest = false)
        assertEquals(Session.Member(MEMBER_ID), service().session.value)
    }

    @Test
    fun `a session that cannot be read at start shows as signed out, not loading forever`() = test {
        store.session = storedSession(GUEST_ID, isGuest = true)
        store.canRead = false

        assertTrue(service().session.value is Session.SignedOut)
    }

    @Test
    fun `a session the backend ends is signed out as expired, and its data cleared`() = test {
        store.session = storedSession(MEMBER_ID, isGuest = false, expiresAt = 0)
        store.dataOwner = MEMBER_ID
        api.refreshAnswer = { Response.error(401, "".toResponseBody(null)) }
        val service = service()

        tokens.accessToken()

        assertEquals(Session.SignedOut(canStartGuest = true, expired = true), service.session.value)
        assertEquals(1, clears)
        assertNull(store.dataOwner)
    }

    // A guest

    @Test
    fun `a guest is kept, marked, and shown`() = test {
        val service = service()

        val result = service.signIn(SignInMethod.Guest)

        assertEquals(Either.Right(Unit), result)
        assertEquals(Session.Guest(GUEST_ID), service.session.value)
        assertEquals(GUEST_ID, store.session?.userId)
        assertTrue(store.isGuestUsed())
    }

    @Test
    fun `a guest the backend refuses changes nothing, and may try again`() = test {
        val service = service()
        api.failure = IOException("offline")

        val result = service.signIn(SignInMethod.Guest)

        assertEquals(Either.Left(AuthError.Network), result)
        assertEquals(signedOutFresh, service.session.value)
        assertFalse(store.isGuestUsed())
    }

    @Test
    fun `a guest that cannot be kept fails, and nothing shows`() = test {
        val service = service()
        store.canWrite = false

        val result = service.signIn(SignInMethod.Guest)

        assertEquals(Either.Left(AuthError.SignInFailed(ErrorCode.STORAGE_FAILED)), result)
        assertEquals(signedOutFresh, service.session.value)
    }

    @Test
    fun `once this install has had a guest, only Google is left`() = test {
        store.markGuestUsed()
        val service = service()

        val result = service.signIn(SignInMethod.Guest)

        assertEquals(Either.Left(AuthError.GuestAlreadyUsed), result)
        assertEquals(Session.SignedOut(canStartGuest = false), service.session.value)
        assertEquals(0, api.guestCalls)
    }

    @Test
    fun `a guest that cannot be read is not replaced by a new one`() = test {
        val guest = storedSession(GUEST_ID, isGuest = true)
        store.session = guest
        store.dataOwner = GUEST_ID
        val service = service()
        store.canRead = false

        val result = service.signIn(SignInMethod.Guest)

        assertEquals(Either.Left(AuthError.SignInFailed(ErrorCode.STORAGE_FAILED)), result)
        assertEquals(0, api.guestCalls)
        assertEquals(guest, store.session)
        assertEquals(Session.Guest(GUEST_ID), service.session.value)
        assertEquals(0, clears)
    }

    @Test
    fun `a guest that cannot be read is not signed in over without their data`() = test {
        val guest = storedSession(GUEST_ID, isGuest = true)
        store.session = guest
        store.dataOwner = GUEST_ID
        val service = service()
        store.canRead = false

        val result = service.signIn(google)

        assertEquals(Either.Left(AuthError.SignInFailed(ErrorCode.STORAGE_FAILED)), result)
        assertTrue(api.ssoRequests.isEmpty())
        assertEquals(guest, store.session)
        assertEquals(Session.Guest(GUEST_ID), service.session.value)
        assertEquals(0, clears)
    }

    @Test
    fun `starting a guest while signed in does nothing`() = test {
        store.session = storedSession(MEMBER_ID, isGuest = false)
        val service = service()

        assertEquals(Either.Right(Unit), service.signIn(SignInMethod.Guest))
        assertEquals(0, api.guestCalls)
    }

    @Test
    fun `a guest cannot sign out, because it would lose their data`() = test {
        store.session = storedSession(GUEST_ID, isGuest = true)
        val service = service()

        service.signOut()

        assertEquals(Session.Guest(GUEST_ID), service.session.value)
        assertTrue(api.logouts.isEmpty())
    }

    // Google

    @Test
    fun `Google sends the provider's token, keeps the member and signs out of nothing else`() = test {
        val service = service()

        val result = service.signIn(google)

        assertEquals(Either.Right(Unit), result)
        assertEquals("firebase_google", api.ssoRequests.single().idToken)
        assertNull(api.ssoRequests.single().guestRefreshToken)
        assertEquals(Session.Member(MEMBER_ID), service.session.value)
        assertEquals(MEMBER_ID, store.session?.userId)
    }

    @Test
    fun `a guest signing in sends their refresh token, so the backend moves their data`() = test {
        store.session = storedSession(GUEST_ID, isGuest = true)
        store.dataOwner = GUEST_ID
        val service = service()

        service.signIn(google)

        assertEquals("refresh_${GUEST_ID.value}", api.ssoRequests.single().guestRefreshToken)
        assertEquals(Session.Member(MEMBER_ID), service.session.value)
        // This store holds nothing the backend lacks, so it clears: the data now lives in the account.
        assertEquals(1, clears)
        assertEquals(MEMBER_ID, store.dataOwner)
    }

    @Test
    fun `a guest the backend merged keeps their local data, which changes owner`() = test {
        store.session = storedSession(GUEST_ID, isGuest = true)
        store.dataOwner = GUEST_ID
        val service = service(movingStore)

        service.signIn(google)

        assertEquals(listOf(GUEST_ID to MEMBER_ID), moves)
        assertEquals(0, clears)
        assertEquals(MEMBER_ID, store.dataOwner)
        assertEquals(Session.Member(MEMBER_ID), service.session.value)
    }

    @Test
    fun `a guest the backend did not merge is someone else, and their local data is cleared`() = test {
        store.session = storedSession(GUEST_ID, isGuest = true)
        store.dataOwner = GUEST_ID
        api.mergesGuest = false
        val service = service(movingStore)

        service.signIn(google)

        assertEquals(emptyList<Pair<UserId, UserId>>(), moves)
        assertEquals(1, clears)
        assertEquals(MEMBER_ID, store.dataOwner)
    }

    @Test
    fun `a move cut short is finished at the next launch`() = test {
        // What a crash leaves between keeping the member's session and moving the data.
        store.session = storedSession(MEMBER_ID, isGuest = false, mergedFrom = GUEST_ID)
        store.dataOwner = GUEST_ID

        service(movingStore)

        assertEquals(listOf(GUEST_ID to MEMBER_ID), moves)
        assertEquals(0, clears)
        assertEquals(MEMBER_ID, store.dataOwner)
    }

    @Test
    fun `a move that fails stays owed, and is not turned into a clear`() = test {
        store.session = storedSession(MEMBER_ID, isGuest = false, mergedFrom = GUEST_ID)
        store.dataOwner = GUEST_ID
        val broken = object : UserDataStore {
            override suspend fun clearUserData() {
                clears++
            }

            override suspend fun moveUserData(from: UserId, to: UserId) = error("broken")
        }

        val service = service(broken)

        assertEquals(Session.Member(MEMBER_ID), service.session.value)
        assertEquals(0, clears)
        assertEquals(GUEST_ID, store.dataOwner)
    }

    @Test
    fun `only the merged guest's data moves, and anyone else's is cleared`() = test {
        store.session = storedSession(MEMBER_ID, isGuest = false, mergedFrom = GUEST_ID)
        store.dataOwner = UserId("user_other")

        service(movingStore)

        assertEquals(emptyList<Pair<UserId, UserId>>(), moves)
        assertEquals(1, clears)
        assertEquals(MEMBER_ID, store.dataOwner)
    }

    @Test
    fun `a guest ended after a sign-in named them keeps their data for the next one, also across a launch`() = test {
        store.session = storedSession(GUEST_ID, isGuest = true, expiresAt = 0)
        store.dataOwner = GUEST_ID
        val service = service(movingStore)
        api.failure = IOException("timeout")
        service.signIn(google)
        api.refreshAnswer = { Response.error(401, "".toResponseBody(null)) }

        tokens.accessToken()

        assertEquals(Session.SignedOut(canStartGuest = false, expired = true), service.session.value)
        // The next launch.
        service(movingStore)
        assertEquals(0, clears)
        assertEquals(GUEST_ID, store.dataOwner)
    }

    @Test
    fun `a guest ended with no sign-in sent cannot have been merged, and their data is cleared`() = test {
        store.session = storedSession(GUEST_ID, isGuest = true, expiresAt = 0)
        store.dataOwner = GUEST_ID
        api.refreshAnswer = { Response.error(401, "".toResponseBody(null)) }
        val service = service(movingStore)

        tokens.accessToken()

        assertEquals(Session.SignedOut(canStartGuest = false, expired = true), service.session.value)
        assertEquals(1, clears)
        assertNull(store.dataOwner)
        assertNull(store.endedGuest)
    }

    @Test
    fun `a sign-in repeated after its answer was lost still moves the guest's data`() = test {
        store.session = storedSession(GUEST_ID, isGuest = true, expiresAt = 0)
        store.dataOwner = GUEST_ID
        val service = service(movingStore)
        // The backend merged the guest and ended their session, but its answer never arrived.
        api.failure = IOException("timeout")
        service.signIn(google)
        api.failure = null
        // The guest's next request is refused, and so is the refresh.
        api.refreshAnswer = { Response.error(401, "".toResponseBody(null)) }
        tokens.accessToken()

        service.signIn(google)

        assertEquals("refresh_${GUEST_ID.value}", api.ssoRequests.last().guestRefreshToken)
        assertEquals(listOf(GUEST_ID to MEMBER_ID), moves)
        assertEquals(0, clears)
        assertEquals(MEMBER_ID, store.dataOwner)
        assertNull(store.endedGuest)
    }

    @Test
    fun `an ended guest the backend did not merge is cleared by the next sign-in`() = test {
        store.session = storedSession(GUEST_ID, isGuest = true, expiresAt = 0)
        store.dataOwner = GUEST_ID
        val service = service(movingStore)
        // A sign-in that never reached the backend, then a guest the backend ended for its own reasons.
        api.failure = IOException("offline")
        service.signIn(google)
        api.failure = null
        api.refreshAnswer = { Response.error(401, "".toResponseBody(null)) }
        api.mergesGuest = false
        tokens.accessToken()

        service.signIn(google)

        assertEquals(emptyList<Pair<UserId, UserId>>(), moves)
        assertEquals(1, clears)
        assertEquals(MEMBER_ID, store.dataOwner)
    }

    @Test
    fun `a member signing in again sends no guest token`() = test {
        store.session = storedSession(MEMBER_ID, isGuest = false)
        val service = service()

        service.signIn(google)

        assertNull(api.ssoRequests.single().guestRefreshToken)
    }

    @Test
    fun `a backend failure keeps the guest as they were, and a retry sends the same token`() = test {
        val guest = storedSession(GUEST_ID, isGuest = true)
        store.session = guest
        val service = service()
        api.failure = IOException("offline")

        val result = service.signIn(google)

        assertEquals(Either.Left(AuthError.Network), result)
        assertEquals(guest, store.session)
        assertEquals(Session.Guest(GUEST_ID), service.session.value)

        api.failure = null
        service.signIn(google)
        assertEquals(guest.refreshToken, api.ssoRequests.last().guestRefreshToken)
        assertEquals(Session.Member(MEMBER_ID), service.session.value)
    }

    @Test
    fun `a provider failure never reaches the backend`() = test {
        store.session = storedSession(GUEST_ID, isGuest = true)
        val service = service()
        identity.failure = AuthError.AccountDisabled

        val result = service.signIn(google)

        assertEquals(Either.Left(AuthError.AccountDisabled), result)
        assertTrue(api.ssoRequests.isEmpty())
        assertEquals(Session.Guest(GUEST_ID), service.session.value)
    }

    @Test
    fun `a member that cannot be kept fails, and the guest stays`() = test {
        store.session = storedSession(GUEST_ID, isGuest = true)
        val service = service()
        store.canWrite = false

        val result = service.signIn(google)

        assertEquals(Either.Left(AuthError.SignInFailed(ErrorCode.STORAGE_FAILED)), result)
        assertEquals(Session.Guest(GUEST_ID), service.session.value)
    }

    // Running commands

    @Test
    fun `busy shows while a command runs, and ends even when it fails`() = test {
        val service = service()
        api.gate = CompletableDeferred()
        api.failure = IOException("offline")

        launch { service.signIn(google) }
        val whileRunning = service.isBusy.value
        api.gate?.complete(Unit)

        assertTrue(whileRunning)
        assertFalse(service.isBusy.value)
    }

    @Test
    fun `a caller going away does not cut the sign-in`() = test {
        val service = service()
        api.gate = CompletableDeferred()

        val caller = launch { service.signIn(google) }
        caller.cancel()
        api.gate?.complete(Unit)

        assertEquals(Session.Member(MEMBER_ID), service.session.value)
    }

    @Test
    fun `commands run one at a time`() = test {
        store.session = storedSession(MEMBER_ID, isGuest = false)
        val service = service()
        api.gate = CompletableDeferred()

        launch { service.signIn(google) }
        launch { service.signOut() }
        val logoutsWhileSigningIn = api.logouts.size
        api.gate?.complete(Unit)

        assertEquals(0, logoutsWhileSigningIn)
        assertEquals(1, api.logouts.size)
    }

    // Signing out

    @Test
    fun `signing out tells the backend first, then forgets the session, and starts no guest`() = test {
        store.session = storedSession(MEMBER_ID, isGuest = false)
        store.dataOwner = MEMBER_ID
        val service = service()
        var storedAtLogout: StoredSession? = null
        api.onLogout = { storedAtLogout = store.session }

        service.signOut()

        // The call needs the access token, so it must go first.
        assertEquals(MEMBER_ID, storedAtLogout?.userId)
        assertEquals(listOf("install_1"), api.logouts)
        assertNull(store.session)
        assertEquals(1, identity.signOuts)
        assertEquals(signedOutFresh, service.session.value)
        assertEquals(0, api.guestCalls)
        assertEquals(1, clears)
        assertNull(store.dataOwner)
    }

    @Test
    fun `a sign-out that cannot remove the session fails, and the member stays as they were`() = test {
        store.session = storedSession(MEMBER_ID, isGuest = false)
        store.dataOwner = MEMBER_ID
        val service = service()
        store.canWrite = false

        val result = service.signOut()

        assertEquals(Either.Left(AuthError.SignOutFailed), result)
        assertEquals(Session.Member(MEMBER_ID), service.session.value)
        assertEquals(0, identity.signOuts)
        assertEquals(0, clears)
    }

    @Test
    fun `signing out works when the backend fails`() = test {
        store.session = storedSession(MEMBER_ID, isGuest = false)
        val service = service()
        api.failure = IOException("offline")

        service.signOut()

        assertEquals(signedOutFresh, service.session.value)
    }

    @Test
    fun `signing out without an installation id still ends the backend session`() = test {
        installationId = null
        store.session = storedSession(MEMBER_ID, isGuest = false)
        val service = service()

        service.signOut()

        assertEquals(listOf<String?>(null), api.logouts)
        assertEquals(signedOutFresh, service.session.value)
    }

    private fun test(block: suspend TestScope.() -> Unit) = runTest(UnconfinedTestDispatcher(), testBody = block)

    private fun TestScope.service(vararg stores: UserDataStore): AuthenticationServiceImpl = AuthenticationServiceImpl(
        store,
        tokens,
        api,
        identity,
        { installationId },
        FIXED_CLOCK,
        if (stores.isEmpty()) setOf(UserDataStore { clears++ }) else stores.toSet(),
        CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
    )
}
