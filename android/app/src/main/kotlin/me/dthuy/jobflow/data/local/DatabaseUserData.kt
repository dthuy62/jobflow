package me.dthuy.jobflow.data.local

import javax.inject.Inject
import me.dthuy.jobflow.domain.auth.UserDataStore
import me.dthuy.jobflow.domain.repository.TrackerSyncScheduler

/** The whole database is one user's data, so a table added later is cleared with no extra code. */
class DatabaseUserData @Inject constructor(
    private val database: JobFlowDatabase,
    private val trackerSync: TrackerSyncScheduler,
) : UserDataStore {
    override suspend fun clearUserData() {
        // The session still names the old user while this runs: a sync left running would write their rows back.
        trackerSync.cancel()
        database.clearAllTables()
    }
}
