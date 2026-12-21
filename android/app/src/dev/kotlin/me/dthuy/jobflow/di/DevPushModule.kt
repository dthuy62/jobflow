package me.dthuy.jobflow.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import me.dthuy.jobflow.data.devpush.DevPushApi
import me.dthuy.jobflow.data.devpush.DevPushRepositoryImpl
import me.dthuy.jobflow.domain.devpush.DevPushRepository
import retrofit2.Retrofit

/** Dev flavor only: a prod build has no test push. */
@Module
@InstallIn(SingletonComponent::class)
object DevPushModule {
    @Provides
    fun provideDevPushApi(retrofit: Retrofit): DevPushApi = retrofit.create(DevPushApi::class.java)

    @Provides
    fun provideDevPushRepository(impl: DevPushRepositoryImpl): DevPushRepository = impl
}
