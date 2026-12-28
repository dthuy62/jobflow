package me.dthuy.jobflow.testing

import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.network.NetworkMonitor
import me.dthuy.jobflow.data.auth.AuthApi
import me.dthuy.jobflow.data.auth.GuestProof
import me.dthuy.jobflow.data.auth.GuestResponseDto
import me.dthuy.jobflow.data.auth.IdentityProvider
import me.dthuy.jobflow.data.auth.LogoutRequest
import me.dthuy.jobflow.data.auth.MeDto
import me.dthuy.jobflow.data.auth.RefreshRequest
import me.dthuy.jobflow.data.auth.SessionStore
import me.dthuy.jobflow.data.auth.SessionTokensDto
import me.dthuy.jobflow.data.auth.SsoRequest
import me.dthuy.jobflow.data.auth.SsoResponseDto
import me.dthuy.jobflow.data.auth.StoredSession
import me.dthuy.jobflow.domain.auth.AuthError
import me.dthuy.jobflow.domain.auth.AuthenticationService
import me.dthuy.jobflow.domain.auth.IdToken
import me.dthuy.jobflow.domain.auth.Session
import me.dthuy.jobflow.domain.auth.SignInMethod
import me.dthuy.jobflow.domain.auth.UserId
import okhttp3.Request
import okio.Timeout
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

val GUEST_ID = UserId("user_guest")
val MEMBER_ID = UserId("user_member")
val FIXED_CLOCK: Clock = Clock.fixed(Instant.parse("2026-11-06T00:00:00Z"), ZoneOffset.UTC)

fun storedSession(
    userId: UserId = GUEST_ID,
    isGuest: Boolean = true,
    expiresAt: Long = Long.MAX_VALUE,
    mergedFrom: UserId? = null,
) = StoredSession(
    userId = userId,
    isGuest = isGuest,
    accessToken = "access_${userId.value}",
    refreshToken = "refresh_${userId.value}",
    expiresAt = expiresAt,
    mergedFrom = mergedFrom,
)

class FakeSessionStore(var session: StoredSession? = null) : SessionStore {
    var canWrite = true
    var canRead = true
    var guestUsed = false
    var dataOwner: UserId? = null
    var endedGuest: GuestProof? = null
    private var guestNamed = false

    override suspend fun read() = session.takeIf { canRead }

    override suspend fun readOrThrow(): StoredSession? {
        if (!canRead) throw IOException("cannot read")
        return session
    }

    override suspend fun save(session: StoredSession) {
        if (!canWrite) throw IOException("disk full")
        this.session = session
        endedGuest = null
        guestNamed = false
    }

    override suspend fun updateAccessToken(refreshToken: String, accessToken: String, expiresAt: Long) {
        session =
            session?.takeIf { it.refreshToken == refreshToken }?.copy(accessToken = accessToken, expiresAt = expiresAt)
                ?: session
    }

    override suspend fun clear(onlyIf: String?): Boolean {
        if (!canWrite) return false
        if (onlyIf == null || session?.refreshToken == onlyIf) {
            session?.takeIf { guestNamed }?.let { endedGuest = GuestProof(it.userId, it.refreshToken) }
            session = null
            guestNamed = false
        }
        return true
    }

    override suspend fun markGuestNamed() {
        if (session?.isGuest == true) guestNamed = true
    }

    override suspend fun endedGuest() = endedGuest

    override suspend fun dataOwner() = dataOwner

    override suspend fun setDataOwner(userId: UserId?) {
        if (canWrite) dataOwner = userId
    }

    override suspend fun isGuestUsed() = guestUsed

    override suspend fun markGuestUsed() {
        guestUsed = true
    }
}

class FakeIdentityProvider : IdentityProvider {
    var failure: AuthError? = null
    val googleTokens = mutableListOf<IdToken>()
    var signOuts = 0

    override suspend fun signInWithGoogle(idToken: IdToken): Either<AuthError, IdToken> {
        googleTokens += idToken
        failure?.let { return Either.Left(it) }
        return Either.Right(IdToken("firebase_${idToken.value}"))
    }

    override suspend fun signOut() {
        signOuts++
    }
}

/** A backend that answers at once. Set [gate] to hold a call in flight. */
class FakeAuthApi : AuthApi {
    var failure: Exception? = null
    var gate: CompletableDeferred<Unit>? = null
    var guestCalls = 0
    val ssoRequests = mutableListOf<SsoRequest>()
    val logouts = mutableListOf<String?>()
    var onLogout: () -> Unit = {}
    val refreshes = mutableListOf<String>()
    var refreshAnswer: () -> Response<SessionTokensDto> = { Response.success(tokens(MEMBER_ID, "fresh")) }
    var memberId = MEMBER_ID

    /** False: the backend signs the member in but moves no guest's data, as for a guest it no longer knows. */
    var mergesGuest = true

    override suspend fun guest(): GuestResponseDto {
        guestCalls++
        gate?.await()
        failure?.let { throw it }
        return GuestResponseDto(tokens(GUEST_ID), me(GUEST_ID, isAnonymous = true))
    }

    override suspend fun sso(request: SsoRequest): SsoResponseDto {
        ssoRequests += request
        gate?.await()
        failure?.let { throw it }
        val guestMerged = mergesGuest && request.guestRefreshToken != null
        return SsoResponseDto(tokens(memberId), me(memberId, isAnonymous = false), guestMerged)
    }

    override fun refresh(request: RefreshRequest): Call<SessionTokensDto> {
        refreshes += request.refreshToken
        return AnsweredCall(refreshAnswer())
    }

    override suspend fun logout(request: LogoutRequest) {
        onLogout()
        logouts += request.installationId
        gate?.await()
        failure?.let { throw it }
    }

    private fun me(userId: UserId, isAnonymous: Boolean) = MeDto(userId.value, isAnonymous, "2026-11-06T00:00:00Z")
}

fun tokens(userId: UserId, access: String = "access_${userId.value}") =
    SessionTokensDto(accessToken = access, refreshToken = "refresh_${userId.value}", expiresIn = 900)

/** A Retrofit call that already has its answer. Only [execute] is used. */
private class AnsweredCall<T>(private val response: Response<T>) : Call<T> {
    override fun execute(): Response<T> = response

    override fun enqueue(callback: Callback<T>) = callback.onResponse(this, response)

    override fun isExecuted() = true

    override fun cancel() = Unit

    override fun isCanceled() = false

    override fun clone(): Call<T> = AnsweredCall(response)

    override fun request(): Request = Request.Builder().url("http://localhost/api/v1/auth/refresh").build()

    override fun timeout(): Timeout = Timeout.NONE
}

/** Answers with [result]; set [gate] to hold a command in flight, during which [isBusy] is true. */
class FakeAuthenticationService(
    session: Session = Session.Guest(GUEST_ID),
    var result: Either<AuthError, Unit> = Either.Right(Unit),
) : AuthenticationService {
    private val _session = MutableStateFlow(session)
    private val _isBusy = MutableStateFlow(false)
    override val session: StateFlow<Session> = _session
    override val isBusy: StateFlow<Boolean> = _isBusy

    val methods = mutableListOf<SignInMethod>()
    var signOuts = 0
    var gate: CompletableDeferred<Unit>? = null

    fun publish(session: Session) {
        _session.value = session
    }

    fun setBusy(busy: Boolean) {
        _isBusy.value = busy
    }

    override suspend fun signIn(method: SignInMethod): Either<AuthError, Unit> {
        methods += method
        _isBusy.value = true
        gate?.await()
        _isBusy.value = false
        if (result is Either.Right) {
            publish(if (method == SignInMethod.Guest) Session.Guest(GUEST_ID) else Session.Member(MEMBER_ID))
        }
        return result
    }

    override suspend fun signOut(): Either<AuthError, Unit> {
        signOuts++
        if (result is Either.Right) publish(Session.SignedOut(canStartGuest = false))
        return result
    }
}

/** A [NetworkMonitor] the test switches by hand. */
class FakeNetworkMonitor(var online: Boolean = true) : NetworkMonitor {
    override fun isOnline(): Boolean = online
}
