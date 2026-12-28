package me.dthuy.jobflow.domain.auth

import kotlinx.coroutines.flow.StateFlow
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.common.ErrorCode

/**
 * The one way in to authentication, and the one source of who is signed in. A session is the backend's, kept on the
 * device. A sign-in is all or nothing: on failure nothing changes, and a guest stays the guest they were. A session
 * that ends for any other reason is only a new [session] value, so screens need no code for it.
 */
interface AuthenticationService {
    val session: StateFlow<Session>

    /** A command is running, for every screen alike. */
    val isBusy: StateFlow<Boolean>

    /** Carries on if the caller goes away. A guest starts once per install, and not at all if someone is signed in. */
    suspend fun signIn(method: SignInMethod): Either<AuthError, Unit>

    /**
     * A member only, and on this device even offline. A guest has no sign-out: it would lose their data. Fails, and the
     * member stays signed in, only when the session cannot be removed: the next launch would sign them back in.
     */
    suspend fun signOut(): Either<AuthError, Unit>
}

/** Who is using the app, known offline. */
sealed interface Session {
    val isSignedIn: Boolean get() = false

    /** Whose data the app shows; null until someone is signed in. */
    val userId: UserId? get() = null

    /** Not read from the device yet. */
    data object Unknown : Session

    /**
     * A device install gets one guest, so after that only Google is left. [expired] is true when the backend ended the
     * session without the user asking, so the app can say why.
     */
    data class SignedOut(val canStartGuest: Boolean, val expired: Boolean = false) : Session

    data class Guest(override val userId: UserId) : Session {
        override val isSignedIn: Boolean get() = true
    }

    data class Member(override val userId: UserId) : Session {
        override val isSignedIn: Boolean get() = true
    }
}

/** How a user can sign in. A new method does not compile until the service handles it. */
sealed interface SignInMethod {
    data object Guest : SignInMethod

    data class Google(val idToken: IdToken) : SignInMethod
}

/**
 * Every way a sign-in command can fail. Each case changes what the user sees or can do; two that would not stay one.
 */
sealed interface AuthError {
    data object Network : AuthError

    /** The device has no Google account to offer. */
    data object NoGoogleAccount : AuthError

    /** Google sign-in cannot run on this device or build. */
    data object GoogleUnavailable : AuthError

    /** Refused, interrupted or unexpected (already logged), and the session did not change: trying again can work. */
    data class SignInFailed(val code: ErrorCode) : AuthError

    data object TooManyAttempts : AuthError

    data object AccountDisabled : AuthError

    /** This install already had its guest. */
    data object GuestAlreadyUsed : AuthError

    /** The session could not be removed from the device, so the member is still signed in. */
    data object SignOutFailed : AuthError
}

/** The backend's id for a user. Kept on the device with the session, so it is known offline. */
@JvmInline
value class UserId(val value: String)

/** Proof of who signed in: from Google for the identity service, or from the identity service for the backend. */
@JvmInline
value class IdToken(val value: String) {
    // So a token cannot reach a log by accident.
    override fun toString(): String = "IdToken(***)"
}

/**
 * Anything on the device that holds a user's data: the database, files, caches, ids given to SDKs. Local data
 * belongs to one user id; when the next session is someone else's, every store is cleared before anyone sees it.
 * A guest the backend merged into the account is not someone else: see [moveUserData].
 * Register one with `@Binds @IntoSet` (a Konsist test checks it). Tables in the database need nothing: the whole
 * database is one store.
 */
fun interface UserDataStore {
    /** Throws if it could not clear: the clean-up is then still owed, and tried again at the next change. */
    suspend fun clearUserData()

    /**
     * The backend moved the guest [from]'s data to the account [to]: they are one person, so what this store holds
     * may stay and change owner. Clearing is the default, and right for a store the server can fill again. Throws
     * like [clearUserData].
     */
    suspend fun moveUserData(from: UserId, to: UserId) = clearUserData()
}
