package me.dthuy.jobflow.testing

import kotlinx.coroutines.CompletableDeferred
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.common.right
import me.dthuy.jobflow.domain.model.Preferences
import me.dthuy.jobflow.domain.repository.PreferencesRepository

/** Answers [get] with [stored] and [save] with [saveAnswer], or what was saved; set [gate] to hold a save. */
class FakePreferencesRepository(var stored: Either<DataSourceError, Preferences> = Preferences().right()) :
    PreferencesRepository {
    val saved = mutableListOf<Preferences>()
    var saveAnswer: Either<DataSourceError, Preferences>? = null
    var gate: CompletableDeferred<Unit>? = null
    var getCalls = 0

    override suspend fun get(): Either<DataSourceError, Preferences> {
        getCalls++
        return stored
    }

    override suspend fun save(preferences: Preferences): Either<DataSourceError, Preferences> {
        saved += preferences
        gate?.await()
        return saveAnswer ?: preferences.right()
    }
}
