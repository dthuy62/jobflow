package me.dthuy.jobflow.testing

import kotlinx.coroutines.CompletableDeferred
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.common.right
import me.dthuy.jobflow.domain.model.Preferences
import me.dthuy.jobflow.domain.repository.PreferencesRepository

/** Answers [get] with [stored] and [save] with [saveResult], or what was saved; set [gate] to hold a save. */
class FakePreferencesRepository(var stored: Either<DataSourceError, Preferences> = Preferences().right()) :
    PreferencesRepository {
    val saved = mutableListOf<Preferences>()
    var saveResult: Either<DataSourceError, Preferences>? = null
    var gate: CompletableDeferred<Unit>? = null
    var gets = 0

    override suspend fun get(): Either<DataSourceError, Preferences> {
        gets++
        return stored
    }

    override suspend fun save(preferences: Preferences): Either<DataSourceError, Preferences> {
        saved += preferences
        gate?.await()
        return saveResult ?: preferences.right()
    }
}
