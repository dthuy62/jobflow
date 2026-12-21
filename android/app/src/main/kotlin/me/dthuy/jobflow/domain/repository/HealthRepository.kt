package me.dthuy.jobflow.domain.repository

import kotlinx.coroutines.flow.StateFlow
import me.dthuy.jobflow.domain.model.HealthSnapshot

interface HealthRepository {
    /** The last check's snapshot; `null` until someone asks for a check. */
    val latest: StateFlow<HealthSnapshot?>

    /** Asks the server now. Only a user's tap calls it: the app never checks on its own. */
    suspend fun refresh(): HealthSnapshot
}
