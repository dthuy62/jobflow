package me.dthuy.jobflow.data.push

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import javax.inject.Inject
import javax.inject.Qualifier
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import me.dthuy.jobflow.domain.notifications.AlertsOffer
import timber.log.Timber

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class PushStore

/** Per install, not per user: Android grants the permission to the app. */
class DataStoreAlertsOffer @Inject constructor(@param:PushStore private val store: DataStore<Preferences>) :
    AlertsOffer {
    // An unreadable file offers again, which costs one card; it never blocks the feed.
    override val isOpen: Flow<Boolean> = store.data
        .map { it[ANSWERED] != true }
        .catch { error ->
            Timber.w(error, "Could not read the alerts offer")
            emit(true)
        }

    override suspend fun close() {
        try {
            store.edit { it[ANSWERED] = true }
        } catch (error: java.io.IOException) {
            Timber.w(error, "Could not save the alerts answer")
        }
    }

    private companion object {
        val ANSWERED = booleanPreferencesKey("alerts_answered")
    }
}
