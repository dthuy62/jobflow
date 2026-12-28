package me.dthuy.jobflow.data.local

import androidx.room3.PooledConnection
import androidx.room3.withWriteTransaction
import androidx.sqlite.SQLiteStatement
import javax.inject.Inject
import me.dthuy.jobflow.domain.auth.UserDataStore
import me.dthuy.jobflow.domain.auth.UserId
import me.dthuy.jobflow.domain.repository.TrackerSyncScheduler

/**
 * The whole database is one user's data, so a table added later is cleared with no extra code. It is moved with none
 * too, if it names its owner in a column called `ownerUserId` like the others.
 */
class DatabaseUserData @Inject constructor(
    private val database: JobFlowDatabase,
    private val trackerSync: TrackerSyncScheduler,
) : UserDataStore {
    override suspend fun clearUserData() {
        // The session still names the old user while this runs: a sync left running would write their rows back.
        // A failed cancel still clears Room and still throws, so the clean-up is tried again at the next change.
        try {
            trackerSync.cancel()
        } finally {
            database.clearAllTables()
        }
    }

    /**
     * Every row stays and changes owner, as the guest's data did on the backend. The copies of the server's are still
     * this person's, and a tracker mark not sent yet or a CV draft exists nowhere else.
     */
    override suspend fun moveUserData(from: UserId, to: UserId) {
        // As in a clear: a sync still running for the guest would write rows under the old owner after the move.
        try {
            trackerSync.cancel()
        } finally {
            // One transaction, so a crash leaves the guest's rows or the account's, never some of each.
            database.withWriteTransaction {
                ownedTables().forEach { table ->
                    usePrepared("UPDATE OR REPLACE `$table` SET $OWNER = ? WHERE $OWNER = ?") {
                        it.bindText(1, to.value)
                        it.bindText(2, from.value)
                        it.step()
                    }
                }
            }
        }
    }

    private suspend fun PooledConnection.ownedTables(): List<String> =
        usePrepared("SELECT name FROM sqlite_master WHERE type = 'table'") { it.texts(column = 0) }
            .filter { table -> OWNER in usePrepared("PRAGMA table_info(`$table`)") { it.texts(column = 1) } }

    private fun SQLiteStatement.texts(column: Int): List<String> = buildList { while (step()) add(getText(column)) }

    private companion object {
        const val OWNER = "ownerUserId"
    }
}
