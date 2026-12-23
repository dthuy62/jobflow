package me.dthuy.jobflow.data.sync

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

/** Sends tracker marks left from an earlier run and reads the server's list, once per launch and per sign-in. */
@Singleton
class TrackerSyncSetup @Inject constructor(
    private val authentication: AuthenticationService,
    @param:ApplicationScope private val scope: CoroutineScope,
) {
    fun start(workManager: WorkManager) {
        scope.launch {
            authentication.session.map { it.userId }.distinctUntilChanged().filterNotNull().collect {
                TrackerSyncWorker.enqueue(workManager)
            }
        }
    }
}
