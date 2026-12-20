package me.dthuy.jobflow.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import me.dthuy.jobflow.data.push.DataStoreAlertsOffer
import me.dthuy.jobflow.data.push.PushStore
import me.dthuy.jobflow.data.push.PushTokenSource
import me.dthuy.jobflow.data.push.firebase.FirebasePushTokenSource
import me.dthuy.jobflow.domain.notifications.AlertsOffer

@Module
@InstallIn(SingletonComponent::class)
abstract class PushModule {
    @Binds
    abstract fun bindPushTokenSource(impl: FirebasePushTokenSource): PushTokenSource

    @Binds
    abstract fun bindAlertsOffer(impl: DataStoreAlertsOffer): AlertsOffer

    companion object {
        /** One instance per file, or DataStore throws. A corrupt file starts empty: the offer shows once more. */
        @Provides
        @Singleton
        @PushStore
        fun providePushStore(@ApplicationContext context: Context): DataStore<Preferences> =
            PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                produceFile = { context.preferencesDataStoreFile("push") },
            )
    }
}
