package me.dthuy.jobflow.ui.auth

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import me.dthuy.jobflow.R
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.domain.auth.AuthError
import me.dthuy.jobflow.domain.auth.IdToken
import me.dthuy.jobflow.domain.auth.Session
import me.dthuy.jobflow.domain.auth.SignInMethod
import me.dthuy.jobflow.testing.FakeAuthenticationService
import me.dthuy.jobflow.testing.FakeNetworkMonitor
import me.dthuy.jobflow.testing.MEMBER_ID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelTest {
    private val network = FakeNetworkMonitor()

    private val token = IdToken("token")
    private val member = Session.Member(MEMBER_ID)

    @Before
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun AuthViewModel.signIn(requestToken: suspend () -> Either<AuthError, IdToken?>) =
        onIntent(AuthIntent.SignInWithGoogle(requestToken))

    @Test
    fun `the session reaches the screen, also when it changes elsewhere`() = runTest {
        val service = FakeAuthenticationService()
        val vm = AuthViewModel(service, network)
        assertEquals(AuthKind.GUEST, vm.state.value.kind)

        service.publish(Session.SignedOut(canStartGuest = false))

        assertEquals(AuthKind.SIGNED_OUT, vm.state.value.kind)
    }

    @Test
    fun `continuing as a guest asks the service for a guest`() = runTest {
        val service = FakeAuthenticationService(Session.SignedOut(canStartGuest = true))
        val vm = AuthViewModel(service, network)

        vm.onIntent(AuthIntent.ContinueAsGuest)

        assertEquals(listOf<SignInMethod>(SignInMethod.Guest), service.methods)
        assertEquals(AuthKind.GUEST, vm.state.value.kind)
    }

    @Test
    fun `a failure to start a guest shows`() = runTest {
        val service = FakeAuthenticationService(
            Session.SignedOut(canStartGuest = false),
            result = Either.Left(AuthError.GuestAlreadyUsed),
        )
        val vm = AuthViewModel(service, network)

        vm.onIntent(AuthIntent.ContinueAsGuest)

        assertEquals(AuthError.GuestAlreadyUsed.toUiError(), vm.state.value.error)
    }

    @Test
    fun `signing in passes Google's token to the service`() = runTest {
        val service = FakeAuthenticationService()
        val vm = AuthViewModel(service, network)

        vm.signIn { Either.Right(token) }

        assertEquals(listOf<SignInMethod>(SignInMethod.Google(token)), service.methods)
        assertEquals(AuthKind.MEMBER, vm.state.value.kind)
    }

    @Test
    fun `closing the sheet changes nothing`() = runTest {
        val service = FakeAuthenticationService()
        val vm = AuthViewModel(service, network)

        vm.signIn { Either.Right(null) }

        assertTrue(service.methods.isEmpty())
        assertEquals(AuthKind.GUEST, vm.state.value.kind)
        assertNull(vm.state.value.error)
    }

    @Test
    fun `a sheet failure shows and reaches no service`() = runTest {
        val service = FakeAuthenticationService()
        val vm = AuthViewModel(service, network)

        vm.signIn { Either.Left(AuthError.NoGoogleAccount) }

        assertTrue(service.methods.isEmpty())
        assertEquals(AuthError.NoGoogleAccount.toUiError(), vm.state.value.error)
    }

    @Test
    fun `a failed sign-in shows, and a member can try again`() = runTest {
        val service = FakeAuthenticationService(member, result = Either.Left(AuthError.Network))
        val vm = AuthViewModel(service, network)

        vm.signIn { Either.Right(token) }

        assertEquals(AuthError.Network.toUiError(), vm.state.value.error)
        assertTrue(vm.state.value.canSignIn)
    }

    @Test
    fun `offline the sheet does not open and the failure says so`() = runTest {
        network.online = false
        val vm = AuthViewModel(FakeAuthenticationService(), network)
        var sheetOpened = false

        vm.signIn {
            sheetOpened = true
            Either.Right(null)
        }

        assertFalse(sheetOpened)
        assertEquals(AuthError.Network.toUiError(), vm.state.value.error)
        assertFalse(vm.state.value.isBusy)
    }

    @Test
    fun `a shown failure clears, so the same failure shows again`() = runTest {
        network.online = false
        val vm = AuthViewModel(FakeAuthenticationService(), network)
        vm.signIn { Either.Right(null) }

        vm.onIntent(AuthIntent.ErrorShown)
        assertNull(vm.state.value.error)
        vm.signIn { Either.Right(null) }

        assertEquals(AuthError.Network.toUiError(), vm.state.value.error)
    }

    @Test
    fun `why the session ended shows once, then not after a shown failure`() = runTest {
        val vm =
            AuthViewModel(FakeAuthenticationService(Session.SignedOut(canStartGuest = false, expired = true)), network)
        assertEquals(R.string.auth_session_expired, vm.state.value.error?.message)

        vm.onIntent(AuthIntent.ErrorShown)
        assertNull(vm.state.value.error)
        vm.signIn { Either.Left(AuthError.Network) }
        vm.onIntent(AuthIntent.ErrorShown)

        assertNull(vm.state.value.error)
    }

    @Test
    fun `a session that ends later still says why`() = runTest {
        val service = FakeAuthenticationService(Session.SignedOut(canStartGuest = true))
        val vm = AuthViewModel(service, network)
        vm.onIntent(AuthIntent.ContinueAsGuest)

        service.publish(Session.SignedOut(canStartGuest = false, expired = true))

        assertEquals(R.string.auth_session_expired, vm.state.value.error?.message)
    }

    @Test
    fun `a new try ends the session notice, so closing the sheet shows nothing`() = runTest {
        val vm =
            AuthViewModel(FakeAuthenticationService(Session.SignedOut(canStartGuest = false, expired = true)), network)

        vm.signIn { Either.Right(null) }

        assertNull(vm.state.value.error)
    }

    @Test
    fun `closing the sheet clears the earlier failure, so a snackbar does not repeat it`() = runTest {
        val vm = AuthViewModel(FakeAuthenticationService(), network)
        vm.signIn { Either.Left(AuthError.Network) }

        vm.signIn { Either.Right(null) }

        assertNull(vm.state.value.error)
    }

    @Test
    fun `a good sign-in clears the earlier failure`() = runTest {
        val service = FakeAuthenticationService(result = Either.Left(AuthError.Network))
        val vm = AuthViewModel(service, network)
        vm.signIn { Either.Right(token) }
        service.result = Either.Right(Unit)

        vm.signIn { Either.Right(token) }

        assertNull(vm.state.value.error)
    }

    @Test
    fun `a second tap while the sheet is open does nothing`() = runTest {
        val vm = AuthViewModel(FakeAuthenticationService(), network)
        val sheet = CompletableDeferred<Unit>()
        var sheetsOpened = 0
        val request: suspend () -> Either<AuthError, IdToken?> = {
            sheetsOpened++
            sheet.await()
            Either.Right(null)
        }

        vm.signIn(request)
        vm.signIn(request)
        val running = vm.state.value
        sheet.complete(Unit)

        assertEquals(1, sheetsOpened)
        assertTrue(running.isBusy)
        assertEquals(AuthKind.GUEST, vm.state.value.kind)
    }

    @Test
    fun `it stays busy from the sheet through the sign-in, with no gap`() = runTest {
        val service = FakeAuthenticationService()
        val gate = CompletableDeferred<Unit>()
        service.gate = gate
        val vm = AuthViewModel(service, network)
        val states = mutableListOf<Pair<AuthKind, Boolean>>()
        val collector = CoroutineScope(Dispatchers.Main).launchCollect(vm) { states += it.kind to it.isBusy }

        vm.signIn { Either.Right(token) }
        gate.complete(Unit)
        collector.cancel()

        val expected = listOf(AuthKind.GUEST to false, AuthKind.GUEST to true, AuthKind.MEMBER to false)
        assertEquals(expected, states.distinct())
    }

    @Test
    fun `a command running on another screen shows here and blocks here`() = runTest {
        val service = FakeAuthenticationService()
        val vm = AuthViewModel(service, network)
        var sheetsOpened = 0

        service.setBusy(true)
        vm.signIn {
            sheetsOpened++
            Either.Right(null)
        }
        vm.onIntent(AuthIntent.SignOut)

        assertTrue(vm.state.value.isBusy)
        assertEquals(0, sheetsOpened)
        assertEquals(0, service.signOuts)
    }

    @Test
    fun `a sheet cancelled from outside does not leave the screen loading`() = runTest {
        val vm = AuthViewModel(FakeAuthenticationService(), network)

        vm.signIn { throw CancellationException("Task was cancelled") }

        assertEquals(AuthKind.GUEST, vm.state.value.kind)
    }

    @Test
    fun `signing out asks the service and clears the failure`() = runTest {
        val service = FakeAuthenticationService(member, result = Either.Left(AuthError.Network))
        val vm = AuthViewModel(service, network)
        vm.signIn { Either.Right(token) }
        service.result = Either.Right(Unit)

        vm.onIntent(AuthIntent.SignOut)

        assertEquals(1, service.signOuts)
        assertEquals(AuthKind.SIGNED_OUT, vm.state.value.kind)
        assertNull(vm.state.value.error)
    }

    @Test
    fun `a sign-out that fails says so, and the member stays`() = runTest {
        val service = FakeAuthenticationService(member, result = Either.Left(AuthError.SignOutFailed))
        val vm = AuthViewModel(service, network)

        vm.onIntent(AuthIntent.SignOut)

        assertEquals(AuthKind.MEMBER, vm.state.value.kind)
        assertEquals(AuthError.SignOutFailed.toUiError(), vm.state.value.error)
    }

    private fun CoroutineScope.launchCollect(vm: AuthViewModel, onState: (AuthState) -> Unit) =
        launch { vm.state.collect(onState) }
}
