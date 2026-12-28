package me.dthuy.jobflow.testing

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import me.dthuy.jobflow.core.common.DataSourceError
import me.dthuy.jobflow.core.common.Either
import me.dthuy.jobflow.core.common.map
import me.dthuy.jobflow.core.common.right
import me.dthuy.jobflow.domain.model.Cv
import me.dthuy.jobflow.domain.repository.CvRepository

/**
 * Answers [get] with [stored]. A successful [importPdf] makes [imported] the [draft]; a successful [save] drops the
 * draft and answers [saveAnswer], or the text as saved at [FIXED_CLOCK]. Set [gate] to hold an import or a save.
 */
class FakeCvRepository(var stored: Either<DataSourceError, Cv?> = null.right()) : CvRepository {
    override val draft = MutableStateFlow<String?>(null)
    var imported: Either<DataSourceError, String> = "One two three".right()
    var saveAnswer: Either<DataSourceError, Cv>? = null
    var draftAnswer: Either<DataSourceError, Unit> = Unit.right()
    var gate: CompletableDeferred<Unit>? = null
    var getCalls = 0
    val picked = mutableListOf<String>()
    val saved = mutableListOf<String>()

    override suspend fun get(): Either<DataSourceError, Cv?> {
        getCalls++
        return stored
    }

    override suspend fun importPdf(uri: String): Either<DataSourceError, Unit> {
        picked += uri
        gate?.await()
        return imported.map { draft.value = it }
    }

    override suspend fun saveDraft(markdown: String): Either<DataSourceError, Unit> =
        draftAnswer.map { draft.value = markdown.takeIf { it.isNotBlank() } }

    override suspend fun discardDraft(): Either<DataSourceError, Unit> = draftAnswer.map { draft.value = null }

    override suspend fun save(markdown: String): Either<DataSourceError, Cv> {
        saved += markdown
        draft.value = markdown
        gate?.await()
        return (saveAnswer ?: Cv(markdown, FIXED_CLOCK.instant()).right()).map { cv ->
            stored = cv.right()
            draft.value = null
            cv
        }
    }
}
