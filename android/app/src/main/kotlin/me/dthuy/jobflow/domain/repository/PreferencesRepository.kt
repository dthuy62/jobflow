package me.dthuy.jobflow.domain.repository

import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.domain.model.Preferences

interface PreferencesRepository {
    /** The signed-in user's preferences; [Preferences.isEmpty] before the first save. */
    suspend fun get(): Either<DataSourceError, Preferences>

    /** Replaces them all and returns what the server stored, which may be trimmed. */
    suspend fun save(preferences: Preferences): Either<DataSourceError, Preferences>
}
