package me.dthuy.jobflow.data.local

import javax.inject.Inject
import me.dthuy.jobflow.domain.auth.UserDataStore

/** The whole database is one user's data, so a table added later is cleared with no extra code. */
class DatabaseUserData @Inject constructor(private val database: JobFlowDatabase) : UserDataStore {
    override suspend fun clearUserData() = database.clearAllTables()
}
