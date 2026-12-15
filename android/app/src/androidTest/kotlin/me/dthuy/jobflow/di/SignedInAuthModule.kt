package me.dthuy.jobflow.di

import dagger.Module
import dagger.Provides
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.domain.auth.AuthError
import me.dthuy.jobflow.domain.auth.AuthenticationService
import me.dthuy.jobflow.domain.auth.Session
import me.dthuy.jobflow.domain.auth.SignInMethod
import me.dthuy.jobflow.domain.auth.UserId

/** Starts every instrumented test signed in as a guest, so it opens on the tabs and never calls the API to sign in. */
@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [AuthServiceModule::class])
object SignedInAuthModule {
    @Provides
    @Singleton
    fun provideAuthenticationService(): AuthenticationService = object : AuthenticationService {
        override val session: StateFlow<Session> = MutableStateFlow(Session.Guest(UserId("test-guest")))
        override val isBusy: StateFlow<Boolean> = MutableStateFlow(false)

        override suspend fun signIn(method: SignInMethod): Either<AuthError, Unit> = Either.Right(Unit)

        override suspend fun signOut(): Either<AuthError, Unit> = Either.Right(Unit)
    }
}
