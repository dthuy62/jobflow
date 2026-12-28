package me.dthuy.jobflow.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import me.dthuy.jobflow.data.local.DatabaseUserData
import me.dthuy.jobflow.data.repository.impl.CvRepositoryImpl
import me.dthuy.jobflow.data.repository.impl.FeedRepositoryImpl
import me.dthuy.jobflow.data.repository.impl.HealthRepositoryImpl
import me.dthuy.jobflow.data.repository.impl.PreferencesRepositoryImpl
import me.dthuy.jobflow.data.repository.impl.TrackerRepositoryImpl
import me.dthuy.jobflow.data.sync.WorkManagerTrackerSyncScheduler
import me.dthuy.jobflow.domain.auth.UserDataStore
import me.dthuy.jobflow.domain.repository.CvRepository
import me.dthuy.jobflow.domain.repository.FeedRepository
import me.dthuy.jobflow.domain.repository.HealthRepository
import me.dthuy.jobflow.domain.repository.PreferencesRepository
import me.dthuy.jobflow.domain.repository.TrackerRepository
import me.dthuy.jobflow.domain.repository.TrackerSyncScheduler

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds
    abstract fun bindHealthRepository(impl: HealthRepositoryImpl): HealthRepository

    @Binds
    abstract fun bindPreferencesRepository(impl: PreferencesRepositoryImpl): PreferencesRepository

    @Binds
    abstract fun bindCvRepository(impl: CvRepositoryImpl): CvRepository

    @Binds
    abstract fun bindFeedRepository(impl: FeedRepositoryImpl): FeedRepository

    @Binds
    abstract fun bindTrackerRepository(impl: TrackerRepositoryImpl): TrackerRepository

    @Binds
    abstract fun bindTrackerSyncScheduler(impl: WorkManagerTrackerSyncScheduler): TrackerSyncScheduler

    @Binds
    @IntoSet
    abstract fun bindDatabaseUserData(impl: DatabaseUserData): UserDataStore
}
