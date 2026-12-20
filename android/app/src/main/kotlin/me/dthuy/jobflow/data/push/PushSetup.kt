package me.dthuy.jobflow.data.push

import androidx.work.WorkManager
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import me.dthuy.jobflow.core.common.ApplicationScope
import me.dthuy.jobflow.domain.auth.AuthenticationService

/** What push needs at app start: the notification channels, and a registration for each signed-in user. */
@Singleton
class PushSetup @Inject constructor(
    private val authentication: AuthenticationService,
    private val notifications: PushNotifications,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    fun start(workManager: WorkManager) {
        notifications.createChannels()
        // Earlier versions synced every 3 hours; the server's pushes replace that. Cancelling nothing is a no-op.
        workManager.cancelUniqueWork(OLD_PERIODIC_SYNC)
        // Once per launch and per sign-in: the server learns where to push for whoever is signed in now.
        scope.launch {
            authentication.session.map { it.userId }.distinctUntilChanged().filterNotNull().collect {
                RegisterDeviceWorker.enqueue(workManager)
            }
        }
    }

    private companion object {
        const val OLD_PERIODIC_SYNC = "feed-sync"
    }
}
